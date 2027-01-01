package com.hereliesaz.infiniteprompts

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.graphics.Bitmap
import android.os.Message
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject
import kotlin.concurrent.thread

/**
 * The live provider website in a real WebView, with a normal sign-in. Native code owns this page: it checks the
 * HTTPS host, runs the fixed composer adapters from extension/composer.mjs, and is the shared [Workspace]'s
 * transport. The only object the provider page can reach is the message-only `__infiniteHost` listener
 * (provider origins, main frame) that carries composer results back; it has no capabilities, and results are
 * self-reported by the page. There is no relay and no second page: the prompt panel is Compose, above this view.
 * Main thread only.
 */
class ProviderHost(
    private val context: Context,
    private val composer: String,
    private val events: (WorkspaceEvent) -> Unit,
) : PageHost {
    private val main = Handler(Looper.getMainLooper())
    private var current: Providers.Provider? = null
    private var readySent = false
    /** The page left the provider's site while unlocked; only a load back on that site makes it ready again. */
    private var leftSite = false
    private var authorized = false
    private var pendingId: String? = null
    private var imageRequest: String? = null
    private var imageReply: ((String?) -> Unit)? = null
    /** One slot per question, so the icon's polling can never swallow a drop's answer. */
    private val hoverReplies = HashMap<String, (HoverKind) -> Unit>()
    private var retargetRequest: String? = null
    private var retargetReply: ((String) -> Unit)? = null
    private fun finishImage(digest: String?) {
        val reply = imageReply
        imageRequest = null; imageReply = null
        reply?.invoke(digest)
    }
    private var probeAttempt = 0
    private var composerTarget: ComposerTarget? = null
    /** Bumped on every open, close and lock; delayed work from an older session is dropped. */
    private var epoch = 0
    /** The page's pending file-chooser request; it must always be answered, or the page's picker never returns. */
    private var chooser: ValueCallback<Array<Uri>>? = null

    /** False (never a crash) when the installed WebView lacks, or cannot report, the message-listener feature. */
    private val listenerSupported: Boolean = try { WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) } catch (_: RuntimeException) { false }

    private val _views = MutableStateFlow(WebView(context).also(::configure))
    /** The current provider WebView. It is replaced (never reused) after Close, a blank page or a renderer crash. */
    override val views: StateFlow<WebView> = _views
    val view: WebView get() = _views.value

    private val _popup = MutableStateFlow<WebView?>(null)
    /** The sign-in pop-up window the page opened (window.open), shown by the UI above the page; null when none. */
    override val popup: StateFlow<WebView?> = _popup

    private val _iconLoads = MutableStateFlow<PageIconLoad?>(null)
    override val iconLoads: StateFlow<PageIconLoad?> = _iconLoads
    private var iconLoadSequence = 0L

    /** Replace the WebView with a fresh one. Cookies are process-wide, so sign-in survives; page state does not. */
    private fun rebuild() {
        closePopup()
        val old = _views.value
        _views.value = WebView(context).also(::configure)
        old.stopLoading(); main.post { old.destroy() }
    }

    override fun closePopup() { _popup.value?.let { it.stopLoading(); main.post { it.destroy() } }; _popup.value = null }

    /** Chrome-like mobile agent: remove WebView embedded-app markers. */
    private fun browserAgent(raw: String) = PageHealth.browserAgent(raw)
    private val preferences by lazy { PreferencesStore(context) }
    private fun desktopKey(provider: String) = "android.desktopMode.$provider"
    override fun isDesktopMode(): Boolean = current?.id?.let { preferences.get(desktopKey(it)) == "true" } == true

    private fun desktopAgent(raw: String): String {
        val chrome = Regex("Chrome/([0-9.]+)").find(raw)?.groupValues?.get(1) ?: return browserAgent(raw)
        return "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/" + chrome + " Safari/537.36"
    }

    private fun applyBrowserMode(target: WebView) {
        val desktop = isDesktopMode()
        val raw = WebSettings.getDefaultUserAgent(context)
        target.settings.userAgentString = if (desktop) desktopAgent(raw) else browserAgent(raw)
        target.settings.useWideViewPort = desktop
        target.settings.loadWithOverviewMode = desktop
    }

    private fun emit(event: WorkspaceEvent) { main.post { events(event) } }

    @SuppressLint("SetJavaScriptEnabled", "RequiresFeature")
    private fun configure(view: WebView) {
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = true
            userAgentString = browserAgent(userAgentString)
        }
        applyBrowserMode(view)
        hideRequestedWith(view.settings)
        CookieManager.getInstance().setAcceptCookie(true)
        // Third-party cookies are required by the identity providers' sign-in redirects (OAuth, SSO).
        CookieManager.getInstance().setAcceptThirdPartyCookies(view, true)
        view.webChromeClient = object : WebChromeClient() {
            override fun onCreateWindow(v: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
                val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
                closePopup()
                val child = WebView(context).also(::configurePopup)
                transport.webView = child
                resultMsg.sendToTarget()
                _popup.value = child
                return true
            }
            override fun onCloseWindow(window: WebView) { if (window === _popup.value) closePopup() }
            override fun onShowFileChooser(v: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean = chooseFiles(callback, params)
        }
        view.webViewClient = object : WebViewClient() {
            override fun onPageStarted(v: WebView, url: String?, favicon: Bitmap?) { if (v === _views.value) { finishImage(null); scheduleBlankCheck() } }
            override fun onReceivedError(v: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame && v === _views.value && Providers.navigable(request.url.toString())) blank()
            }
            override fun onRenderProcessGone(v: WebView, detail: RenderProcessGoneDetail): Boolean {
                // Returning false would crash the app; true means we replace the dead view. The WebView needs a fresh view either way.
                if (v === _views.value) blank()
                else if (v === _popup.value) closePopup()
                return true
            }
            override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest) = overrideLoading(v, request)
            override fun onPageFinished(v: WebView, url: String?) {
                CookieManager.getInstance().flush()
                if (v !== _views.value) return
                val p = current ?: return
                if (!Providers.navigable(url)) return
                if (url != null && url == v.url) _iconLoads.value = PageIconLoad(url, ++iconLoadSequence, v.favicon)
                if (!readySent) {
                    if (leftSite && !Providers.onProviderHost(p, url)) return
                    readySent = true; leftSite = false
                    emit(WorkspaceEvent.Ready(p.id, true))
                } else if (authorized && !Providers.onProviderHost(p, url)) {
                    authorized = false; readySent = false; leftSite = true
                    emit(WorkspaceEvent.Left)
                }
            }
        }
        view.setDownloadListener { url, agent, disposition, mime, _ ->
            val name = URLUtil.guessFileName(url, disposition, mime)
            if (!authorized || !url.startsWith("https://") || !DownloadRules.isImage(mime, name)) { emit(WorkspaceEvent.DownloadUnavailable); return@setDownloadListener }
            thread(name = "provider-download") {
                // Fetched here rather than by DownloadManager, which replays a fixed Cookie header to every redirect target.
                val bytes = runCatching {
                    val connection = ImageSaver.open(url, agent) { CookieManager.getInstance().getCookie(it) }
                    try { connection.inputStream.use { ImageSaver.save(context, name, mime, it, preferences.get("android.downloadFolderUri")?.let(Uri::parse)) } } finally { connection.disconnect() }
                }.getOrNull()
                emit(if (bytes == null) WorkspaceEvent.DownloadUnavailable else WorkspaceEvent.Download(DownloadRecord("wv-${System.nanoTime()}", name, bytes)))
            }
        }
        if (listenerSupported) {
            WebViewCompat.addWebMessageListener(view, ComposerScript.HOST_OBJECT, Providers.allOrigins) { _, message, sourceOrigin, isMainFrame, _ ->
                main.post { composerResult(message, sourceOrigin.toString(), isMainFrame) }
            }
        }
    }

    /**
     * A stock WebView adds `X-Requested-With: <package>` to every request, which Google sign-in and bot checks read as
     * "embedded app" and refuse. An empty allow-list stops WebView sending it to any origin.
     */
    @SuppressLint("RequiresFeature")
    private fun hideRequestedWith(settings: WebSettings) {
        try {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
                WebSettingsCompat.setRequestedWithHeaderOriginAllowList(settings, emptySet())
            }
        } catch (_: RuntimeException) {
            // An old or unusual WebView: sign-in may be refused, but the page still loads.
        }
    }

    /** https only. A plain-http link (common in redirect chains) is reloaded as https instead of silently dropped; anything else is refused. */
    private fun overrideLoading(v: WebView, request: WebResourceRequest): Boolean {
        val url = request.url.toString()
        if (Providers.navigable(url)) return false
        Providers.httpsUpgrade(url)?.let { if (request.isForMainFrame) v.loadUrl(it) }
        return true
    }

    /** The page's file picker (reference images, uploads) through the system chooser. Answers the callback exactly once. */
    private fun chooseFiles(callback: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams): Boolean {
        val registry = (context as? ComponentActivity)?.activityResultRegistry ?: return false
        chooser?.onReceiveValue(null)
        chooser = callback
        lateinit var launcher: ActivityResultLauncher<Intent>
        launcher = registry.register("provider-file-${System.nanoTime()}", ActivityResultContracts.StartActivityForResult()) { result ->
            chooser?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data))
            chooser = null
            launcher.unregister()
        }
        try {
            launcher.launch(params.createIntent())
        } catch (_: ActivityNotFoundException) {
            chooser?.onReceiveValue(null); chooser = null; launcher.unregister()
        }
        return true
    }

    /** A sign-in pop-up: same JavaScript and cookies as the page, https only, and no native listener (it can message nothing). */
    @SuppressLint("SetJavaScriptEnabled")
    private fun configurePopup(popup: WebView) {
        popup.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            setSupportMultipleWindows(false)
            javaScriptCanOpenWindowsAutomatically = true
            userAgentString = browserAgent(userAgentString)
        }
        applyBrowserMode(popup)
        hideRequestedWith(popup.settings)
        CookieManager.getInstance().setAcceptThirdPartyCookies(popup, true)
        popup.webChromeClient = object : WebChromeClient() { override fun onCloseWindow(window: WebView) { closePopup() } }
        popup.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest) = overrideLoading(v, request)
            override fun onRenderProcessGone(v: WebView, detail: RenderProcessGoneDetail): Boolean { closePopup(); return true }
        }
    }

    private var rebuildOnNextOpen = false

    private fun blank() { val p = current ?: return; rebuildOnNextOpen = true; emit(WorkspaceEvent.Blank(p.id)) }

    /**
     * A page that never finishes, or finishes with nothing drawn, is reported blank. Checked after load starts (never
     * finishes) and again after it should have rendered. Read-only: one measuring script, no changes to the page.
     */
    private fun scheduleBlankCheck() {
        val session = epoch
        for (delayMs in listOf(12_000L, 30_000L)) main.postDelayed({
            val p = current ?: return@postDelayed
            if (epoch != session || !Providers.onProviderHost(p, view.url)) return@postDelayed
            view.evaluateJavascript(PageHealth.SCRIPT) { json -> if (epoch == session && PageHealth.isBlank(json)) blank() }
        }, delayMs)
    }

    override fun start() {}

    override fun destroy() {
        closePopup()
        view.destroy()
    }

    /** Back navigates inside the provider page; false when there is nowhere to go. */
    override fun canGoBack(): Boolean = current != null && view.canGoBack()

    override fun goBack(): Boolean = if (current != null && view.canGoBack()) { view.goBack(); true } else false

    override fun reload() { view.reload() }
    override fun setDesktopMode(enabled: Boolean): Boolean {
        val provider = current ?: return false
        if (!Providers.onProviderHost(provider, view.url)) return false
        if (isDesktopMode() == enabled) return true
        preferences.put(desktopKey(provider.id), enabled.toString())
        authorized = false
        pendingId = null
        composerTarget = null
        epoch++
        emit(WorkspaceEvent.Left)
        readySent = false
        leftSite = false
        applyBrowserMode(view)
        view.reload()
        return true
    }
    override fun currentUrl(): String? = view.url
    override fun loadUrl(url: String) { if (url.startsWith("https://")) view.loadUrl(url) }

    // ---- WorkspaceTransport ----

    override fun open(provider: String) {
        val p = Providers.get(provider) ?: return
        current = p; readySent = false; leftSite = false; authorized = false; pendingId = null; composerTarget = null; epoch++
        if (rebuildOnNextOpen) { rebuildOnNextOpen = false; rebuild() }
        applyBrowserMode(view)
        // Never a white page: without the listener the site still loads, but the overlay stays locked.
        if (!listenerSupported) { readySent = true; emit(WorkspaceEvent.Ready(provider, false)) }
        view.loadUrl(p.url)
    }

    /** A fresh WebView on every close: reusing one after about:blank is a suspect for the blank page on reopen. */
    override fun close() { current = null; authorized = false; pendingId = null; composerTarget = null; readySent = false; epoch++; rebuild() }

    /** The overlay locked itself (timeout, rejected send, page left): drop native authorization and any request in flight. */
    override fun lock() { authorized = false; pendingId = null; composerTarget = null; epoch++; finishImage(null) }

    override fun setExpanded(expanded: Boolean) {}

    /** A new selection cannot replace an authorized target or a request in flight. */
    override fun inspectImage(target: ComposerTarget, onResult: (String?) -> Unit) {
        finishImage(null)
        val p = current ?: return onResult(null)
        if (!authorized || pendingId != null || !Providers.onProviderHost(p, view.url)) return onResult(null)
        val sourceView = view
        val id = java.util.UUID.randomUUID().toString()
        val originalEpoch = epoch
        val originalUrl = view.url
        imageRequest = id
        imageReply = { digest -> onResult(digest.takeIf { authorized && epoch == originalEpoch && view === sourceView && view.url == originalUrl }) }
        runCatching { view.evaluateJavascript(ComposerScript.imageProbe(composer, p.id, id, target), null) }.onFailure { finishImage(null) }
        main.postDelayed({ if (imageRequest == id) finishImage(null) }, 3000)
    }

    override fun selectComposerTarget(target: ComposerTarget) {
        if (!authorized && pendingId == null) composerTarget = target.copy(key = null)
    }

    override fun hover(target: ComposerTarget, onResult: (HoverKind) -> Unit) {
        val p = current ?: return onResult(HoverKind.NONE)
        if (!listenerSupported || !Providers.onProviderHost(p, view.url)) return onResult(HoverKind.NONE)
        val id = java.util.UUID.randomUUID().toString()
        hoverReplies[id] = onResult
        main.postDelayed({ hoverReplies.remove(id) }, 3000)
        runCatching { view.evaluateJavascript(ComposerScript.hoverProbe(composer, p.id, id, target), null) }
    }

    override fun retargetComposer(target: ComposerTarget, onResult: (Boolean) -> Unit) {
        val p = current ?: return onResult(false)
        if (!authorized || pendingId != null || !Providers.onProviderHost(p, view.url)) return onResult(false)
        val id = java.util.UUID.randomUUID().toString()
        val originalEpoch = epoch
        retargetRequest = id
        retargetReply = { key ->
            val ok = key.length in 1..4096 && authorized && pendingId == null && epoch == originalEpoch
            if (ok) composerTarget = target.copy(key = key)
            onResult(ok)
        }
        view.evaluateJavascript(ComposerScript.build(composer, p.id, "", submit = false, probe = true, id = id, target = target.copy(key = null)), null)
        main.postDelayed({ if (retargetRequest == id) finishRetarget("") }, 3000)
    }

    private fun finishRetarget(key: String) {
        val reply = retargetReply
        retargetRequest = null; retargetReply = null
        reply?.invoke(key)
    }

    override fun check(requestId: String, provider: String) = probe(requestId, provider, attempt = 0)

    private fun result(id: String, ok: Boolean, state: String, message: String) { emit(WorkspaceEvent.Result(id, ok, state, message)) }

    /** The composer may still be rendering; poll the read-only probe for a few seconds, never longer. */
    private fun probe(requestId: String, id: String, attempt: Int) {
        val selection = composerTarget ?: return result(requestId, false, "stop", "Place the orb inside the empty prompt box and confirm.")
        val p = current
        if (p == null || p.id != id || !Providers.onProviderHost(p, view.url)) {
            return result(requestId, false, "stop", "The page is not on the selected provider's site.")
        }
        if (pendingId != null && pendingId != requestId) return result(requestId, false, "stop", "A request is already running.")
        pendingId = requestId
        probeAttempt = attempt
        val session = epoch
        main.postDelayed({ if (epoch == session && pendingId == requestId) { pendingId = null; result(requestId, false, "stop", "The page did not answer the composer check.") } }, 15_000)
        view.evaluateJavascript(ComposerScript.build(composer, id, "", submit = false, probe = true, id = requestId, target = selection), null)
    }

    override fun send(requestId: String, provider: String, prompt: String) {
        val selection = composerTarget?.takeIf { it.key != null } ?: return result(requestId, false, "stop", "Place the orb inside the empty prompt box and confirm.")
        val p = current
        if (p == null || p.id != provider || !authorized) return result(requestId, false, "stop", "Open the provider, sign in and confirm before sending.")
        if (!Providers.onProviderHost(p, view.url)) return result(requestId, false, "stop", "The page is not on the selected provider's site.")
        if (pendingId != null) return result(requestId, false, "stop", "A request is already running.")
        if (prompt.length > ComposerScript.MAX_PROMPT) return result(requestId, false, "stop", "Prompt is too long for the provider (limit ${ComposerScript.MAX_PROMPT} characters).")
        pendingId = requestId
        probeAttempt = -1
        val session = epoch
        main.postDelayed({ if (epoch == session && pendingId == requestId) { pendingId = null; result(requestId, false, "stop", "The page did not answer; submission outcome unknown. Do not retry automatically.") } }, 30_000)
        view.evaluateJavascript(ComposerScript.build(composer, provider, prompt, submit = true, probe = false, id = requestId, target = selection), null)
    }

    /** One message per script run, from the main frame of a recognized provider origin, for the request in flight. */
    private fun composerResult(message: WebMessageCompat, origin: String, isMainFrame: Boolean) {
        val p = current ?: return
        if (!isMainFrame || origin !in Providers.allOrigins || origin.removePrefix("https://") !in p.hosts) return
        val data = try { JSONObject(message.data ?: return) } catch (_: Exception) { return }
        if (data.optString("id") == imageRequest) {
            val digest = data.optString("digest").takeIf { data.optString("state") == "image-hit" && it.matches(Regex("^[0-9a-f]{64}$")) }
            finishImage(digest); return
        }
        hoverReplies.remove(data.optString("id"))?.let { it(HoverKind.of(data.optString("kind"))); return }
        if (data.optString("id") == retargetRequest) {
            finishRetarget(data.optString("targetKey").takeIf { data.optString("state") == "ready" }.orEmpty()); return
        }
        val pending = pendingId ?: return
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
            "ready" -> {
                val selection = composerTarget
                val key = data.optString("targetKey")
                if (probeAttempt < 0 || selection == null || key.length !in 1..4096) {
                    result(pending, false, "stop", "The selected prompt box could not be verified.")
                } else {
                    composerTarget = selection.copy(key = key)
                    authorized = true
                    result(pending, true, state, "Selected composer verified.")
                }
            }
            "clicked" -> result(pending, true, state, "Submission click attempted; verify generation in the provider. Not retried.")
            "filled" -> result(pending, false, state, reason.ifEmpty { "Prompt entered but not submitted; submit manually." })
            "waiting" -> result(pending, false, state, reason.ifEmpty { "No empty composer under the orb. Move it inside the prompt box and confirm." })
            else -> result(pending, false, state, reason.ifEmpty { "Provider composer is unavailable." })
        }
    }
}
