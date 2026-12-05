package com.hereliesaz.infiniteprompts

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.OnBackPressedCallback
import androidx.activity.ComponentActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/**
 * The live provider website in a real WebView above, the prompt overlay (the bundled PWA) in a second
 * WebView below. Android cannot pass touches through a WebView, so the overlay is a collapsible bottom
 * sheet rather than a layer over the page. The invariants of AGENTS.md hold: the overlay stays locked
 * until the user confirms sign-in and a read-only composer probe passes; every send is one explicit
 * user action with no retry; closing or leaving the provider's site locks it again.
 */
class MainActivity : ComponentActivity(), OverlayBridge.Host {
    private lateinit var provider: WebView
    private lateinit var overlayView: WebView
    private lateinit var content: LocalContent
    private lateinit var models: ModelStore
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()

    // Touched on the main thread only, except `installing`, which is atomic.
    private var current: Providers.Provider? = null
    private var readySent = false
    private var authorized = false
    private var pendingId: String? = null
    private var expanded = true
    private val installing = java.util.concurrent.atomic.AtomicBoolean(false)
    /** Bumped on every open, close and lock; delayed work from an older session is dropped. */
    private var epoch = 0
    private val downloads = HashSet<Long>()
    private lateinit var composer: String

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        content = LocalContent(assets, File(filesDir, "models"))
        models = ModelStore(File(filesDir, "models"))
        composer = assets.open("web/composer.js").use { String(it.readBytes(), Charsets.UTF_8) }
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)

        provider = WebView(this).also(::configureProvider)
        overlayView = WebView(this).also(::configureOverlay)
        val column = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setBackgroundColor(0xFF191919.toInt())
            addView(provider, android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(overlayView, android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0))
        }
        setContentView(column)
        ViewCompat.setOnApplyWindowInsetsListener(column) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            column.post(::layoutSheet)
            insets
        }
        column.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> layoutSheet() }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (current != null && provider.canGoBack()) provider.goBack() else { isEnabled = false; onBackPressedDispatcher.onBackPressed() }
            }
        })
        ContextCompat.registerReceiver(this, downloadDone, IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE), ContextCompat.RECEIVER_EXPORTED)
        overlayView.loadUrl(LocalContent.START)
    }

    override fun onDestroy() {
        unregisterReceiver(downloadDone)
        provider.destroy(); overlayView.destroy(); worker.shutdownNow()
        super.onDestroy()
    }

    // ---- views ----

    private fun baseSettings(view: WebView) = view.settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        allowFileAccess = false
        allowContentAccess = false
        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        setSupportMultipleWindows(false)
        javaScriptCanOpenWindowsAutomatically = false
    }

    /** Provider site: persistent sign-in, HTTPS only, and no native object of any kind in the page. */
    @SuppressLint("RequiresFeature")
    private fun configureProvider(view: WebView) {
        baseSettings(view)
        CookieManager.getInstance().setAcceptCookie(true)
        // Third-party cookies are required by the identity providers' sign-in redirects (OAuth, SSO).
        CookieManager.getInstance().setAcceptThirdPartyCookies(view, true)
        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest) = !Providers.navigable(request.url.toString())
            override fun onPageFinished(v: WebView, url: String?) {
                val p = current ?: return
                if (!Providers.navigable(url)) return
                if (!readySent) {
                    readySent = true
                    emit(JSONObject().put("type", "ready").put("ok", true).put("provider", p.id))
                } else if (authorized && !Providers.onProviderHost(p, url)) {
                    authorized = false
                    emit(JSONObject().put("type", "left"))
                }
            }
        }
        view.setDownloadListener { url, agent, disposition, mime, _ ->
            val name = URLUtil.guessFileName(url, disposition, mime)
            val image = mime?.startsWith("image/") == true || Regex("\\.(png|jpe?g|webp|avif|gif|bmp|tiff?)$", RegexOption.IGNORE_CASE).containsMatchIn(name)
            if (!authorized || !url.startsWith("https://") || !image) { emit(JSONObject().put("type", "download-unavailable")); return@setDownloadListener }
            val request = DownloadManager.Request(Uri.parse(url))
                .addRequestHeader("Cookie", CookieManager.getInstance().getCookie(url) ?: "")
                .addRequestHeader("User-Agent", agent)
                .setTitle(name)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
            downloads += (getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            WebViewCompat.addWebMessageListener(view, ComposerScript.HOST_OBJECT, Providers.allOrigins) { _, message, sourceOrigin, isMainFrame, _ ->
                main.post { composerResult(message, sourceOrigin.toString(), isMainFrame) }
            }
        }
    }

    /** Overlay: only the bundled origin may load; the native bridge exists only here. */
    @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
    private fun configureOverlay(view: WebView) {
        baseSettings(view)
        view.setBackgroundColor(0xFF191919.toInt())
        view.addJavascriptInterface(OverlayBridge(this), "InfiniteAndroid")
        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest) = request.url.host != LocalContent.HOST
            override fun shouldInterceptRequest(v: WebView, request: WebResourceRequest): WebResourceResponse? {
                val url = request.url
                if (url.scheme != "https" || url.host != LocalContent.HOST) return null
                return content.open(url.path ?: "/") ?: WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap(), "".byteInputStream())
            }
        }
    }

    private fun layoutSheet() {
        val total = (provider.parent as ViewGroup).height - (provider.parent as ViewGroup).paddingTop - (provider.parent as ViewGroup).paddingBottom
        val density = resources.displayMetrics.density
        val height = if (expanded) (total * 0.55f).toInt() else (148 * density).toInt()
        val lp = overlayView.layoutParams
        if (lp.height != height) { lp.height = height; overlayView.layoutParams = lp }
    }

    private fun emit(json: JSONObject) {
        val script = "InfiniteAndroidEvents.emit(${JSONObject.quote(json.toString())})"
        main.post { overlayView.evaluateJavascript(script, null) }
    }

    // ---- OverlayBridge.Host (binder thread: hop to main) ----

    override fun openProvider(id: String) {
        main.post {
            val p = Providers.get(id) ?: return@post
            current = p; readySent = false; authorized = false; pendingId = null; epoch++
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
                emit(JSONObject().put("type", "ready").put("ok", false).put("provider", id)); return@post
            }
            provider.loadUrl(p.url)
        }
    }

    override fun closeProvider() { main.post { current = null; authorized = false; pendingId = null; readySent = false; epoch++; provider.loadUrl("about:blank") } }

    /** The overlay locked itself (timeout, rejected send, page left): drop native authorization and any request in flight. */
    override fun lock() { main.post { authorized = false; pendingId = null; epoch++ } }

    override fun reject(requestId: String, message: String) { main.post { result(requestId, false, "stop", message) } }

    override fun check(requestId: String, provider: String) { main.post { probe(requestId, provider, attempt = 0) } }

    /** The composer may still be rendering; poll the read-only probe for a few seconds, never longer. */
    private fun probe(requestId: String, id: String, attempt: Int) {
        val p = current
        if (p == null || p.id != id || !Providers.onProviderHost(p, provider.url)) {
            return result(requestId, false, "stop", "The page is not on the selected provider's site.")
        }
        if (pendingId != null && pendingId != requestId) return result(requestId, false, "stop", "A request is already running.")
        pendingId = requestId
        probeAttempt = attempt
        val session = epoch
        main.postDelayed({ if (epoch == session && pendingId == requestId) { pendingId = null; result(requestId, false, "stop", "The page did not answer the composer check.") } }, 15_000)
        provider.evaluateJavascript(ComposerScript.build(composer, id, "", submit = false, probe = true, id = requestId), null)
    }
    private var probeAttempt = 0

    override fun send(requestId: String, provider: String, prompt: String) {
        main.post {
            val p = current
            if (p == null || p.id != provider || !authorized) return@post result(requestId, false, "stop", "Open the provider, sign in and confirm before sending.")
            if (!Providers.onProviderHost(p, this.provider.url)) return@post result(requestId, false, "stop", "The page is not on the selected provider's site.")
            if (pendingId != null) return@post result(requestId, false, "stop", "A request is already running.")
            pendingId = requestId
            probeAttempt = -1
            val session = epoch
            main.postDelayed({ if (epoch == session && pendingId == requestId) { pendingId = null; result(requestId, false, "stop", "The page did not answer; submission outcome unknown. Do not retry automatically.") } }, 30_000)
            this.provider.evaluateJavascript(ComposerScript.build(composer, provider, prompt, submit = true, probe = false, id = requestId), null)
        }
    }

    /** One message per script run, from the main frame of a recognized provider origin, for the request in flight. */
    private fun composerResult(message: WebMessageCompat, origin: String, isMainFrame: Boolean) {
        val p = current ?: return
        val pending = pendingId ?: return
        if (!isMainFrame || origin !in Providers.allOrigins || origin.removePrefix("https://") !in p.hosts) return
        val data = try { JSONObject(message.data ?: return) } catch (_: Exception) { return }
        if (data.optString("id") != pending) return
        val state = data.optString("state")
        if (state == "waiting" && probeAttempt in 0 until 20) {
            val next = probeAttempt + 1
            val session = epoch
            pendingId = null
            main.postDelayed({ if (epoch == session && current === p) probe(pending, p.id, next) }, 500)
            return
        }
        pendingId = null
        val reason = data.optString("reason").take(300)
        when (state) {
            "ready" -> { authorized = true; result(pending, true, state, "Composer verified.") }
            "clicked" -> result(pending, true, state, "Submission click attempted; verify generation in the provider. Not retried.")
            "filled" -> result(pending, false, state, reason.ifEmpty { "Prompt entered but not submitted; submit manually." })
            "waiting" -> result(pending, false, state, "No unique, empty, visible composer found on the page.")
            else -> result(pending, false, state, reason.ifEmpty { "Provider composer is unavailable." })
        }
    }

    private fun result(id: String, ok: Boolean, state: String, message: String) {
        emit(JSONObject().put("type", "result").put("id", id).put("ok", ok).put("state", state).put("message", message))
    }

    override fun setExpanded(expanded: Boolean) { main.post { this.expanded = expanded; layoutSheet() } }

    override fun modelState(): String = if (models.installed()) "ready" else if (installing.get()) "installing" else "missing"

    override fun installModel() {
        if (models.installed() || !installing.compareAndSet(false, true)) return
        worker.execute {
            try {
                models.install { message -> emit(JSONObject().put("type", "model").put("message", message)) }
                installing.set(false)
                emit(JSONObject().put("type", "model").put("message", "Local model verified and ready."))
            } catch (e: Exception) {
                installing.set(false)
                emit(JSONObject().put("type", "model").put("message", "Model install failed: ${e.message}. Select Install again to resume."))
            }
        }
    }

    override fun saveText(name: String, text: String) {
        main.post {
            val file = File(File(cacheDir, "exports").apply { mkdirs() }, name)
            try { file.writeText(text) } catch (e: java.io.IOException) { return@post }
            val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(Intent.createChooser(send, name))
        }
    }

    private val downloadDone = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1)
            if (!downloads.remove(id)) return
            val manager = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            manager.query(DownloadManager.Query().setFilterById(id))?.use { cursor ->
                if (!cursor.moveToFirst()) return
                if (cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)) != DownloadManager.STATUS_SUCCESSFUL) return
                val bytes = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                val title = cursor.getString(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE)) ?: return
                emit(JSONObject().put("type", "download").put("record", JSONObject().put("id", "dm-$id").put("filename", title).put("bytes", bytes)))
            }
        }
    }
}
