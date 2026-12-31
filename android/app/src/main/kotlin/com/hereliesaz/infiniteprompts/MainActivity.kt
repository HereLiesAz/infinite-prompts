package com.hereliesaz.infiniteprompts

import com.hereliesaz.aznavrail.updates.AzUpdateChecker

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.webkit.WebView
import java.io.File
import java.util.UUID

/**
 * Full-screen live provider page with the prompt panel floating over it (Compose). The invariants of AGENTS.md
 * hold: the panel stays locked until the user confirms sign-in and a read-only composer probe passes; every send
 * is one explicit user action with no retry; closing or leaving the provider's site locks it again.
 */
class MainActivity : ComponentActivity() {
    private lateinit var host: PageHost
    private lateinit var controller: PromptController
    private lateinit var model: LocalModelHost
    private lateinit var study: StudyController
    private var started = false

    companion object {
        /**
         * Builds the page host: Firefox's engine (GeckoView) first, for passkeys, Google sign-in and ordinary browser
         * behavior; the system WebView if the engine cannot start. Tests replace it with the WebView host, since the
         * engine's native libraries do not load under Robolectric.
         */
        var hostFactory: (MainActivity, String, (WorkspaceEvent) -> Unit) -> PageHost = { activity, composer, events ->
            try { GeckoProviderHost(activity, events) }
            catch (e: Throwable) {
                android.util.Log.e("MainActivity", "GeckoView unavailable; using the system WebView", e)
                ProviderHost(activity, composer, events)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Something is on screen before any other work: a hang or failure below must show itself, never a black window.
        setContentView(notice("Infinite Prompts\nStarting…"))
        // After the first frame, so a slow WebView or model start cannot hold the window blank.
        // The update check goes to GitHub; it never runs ahead of the app's own screen.
        window.decorView.post {
            start()
            runCatching { AzUpdateChecker.check(this, "HereLiesAz/infinite-prompts") }
        }
    }

    private fun start() {
        try {
            WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)
            val composer = assets.open("web/composer.js").use { String(it.readBytes(), Charsets.UTF_8) }
            host = hostFactory(this, composer) { controller.workspace.onEvent(it) }
            controller = PromptController(lifecycleScope, host, { UUID.randomUUID().toString() }, PreferencesStore(this)) { kotlin.random.Random.nextDouble() }
            model = LocalModelHost(lifecycleScope, ModelStore(File(filesDir, "models")), controller)
            study = StudyController(controller) { UUID.randomUUID().toString() }
            model.loadIfInstalled()
            loadGraph()
            host.start()
            onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() { if (host.popup.value != null) host.closePopup() else if (!host.goBack()) { isEnabled = false; onBackPressedDispatcher.onBackPressed() } }
            })
            setContent {
                InfinitePromptsTheme {
                    PromptScreen(controller, model, study, host, ::share)
                }
            }
            // Launch shows the live provider site at once; the user signs in there. Loading a page sends nothing.
            // The panel stays locked until sign-in is confirmed (Workspace), whatever happens here.
            runCatching { controller.workspace.open(controller.state.value.provider) }
                .onFailure { controller.report("Could not open the provider: ${it.message ?: it.javaClass.simpleName}. Choose one and select Open provider.") }
        } catch (t: Throwable) {
            started = false
            setContentView(notice("Infinite Prompts could not start.\n\n" + android.util.Log.getStackTraceString(t)))
            return
        }
        started = true
    }

    /** The structural modes need the concept catalog; it is validated off the main thread and a failure is reported, never ignored. */
    private fun loadGraph() {
        lifecycleScope.launch {
            try {
                val engine = withContext(Dispatchers.Default) {
                    fun asset(name: String) = assets.open("graph/$name").use { String(it.readBytes(), Charsets.UTF_8) }
                    GraphEngine(GraphCatalog(asset("concept-rows.tsv"), asset("definitions.tsv"), asset("embeddings.tsv"), asset("embeddings.json")))
                }
                controller.graph = engine
            } catch (e: Exception) {
                controller.report("The concept graph could not load: ${e.message ?: e.javaClass.simpleName}. Pattern mode still works.")
            }
        }
    }

    /** A plain View screen (no Compose, no WebView) so that it can always draw. */
    private fun notice(text: String): View = ScrollView(this).apply {
        setBackgroundColor(0xFF191919.toInt())
        addView(TextView(context).apply {
            this.text = text
            setTextColor(0xFFE8E8E8.toInt())
            textSize = 15f
            setPadding(48, 160, 48, 48)
            setTextIsSelectable(true)
        })
    }

    private fun hostOrNull(): PageHost? = if (::host.isInitialized) host else null

    override fun onStop() {
        (hostOrNull() as? DownloadAutomationHost)?.cancelDownloadLearning()
        super.onStop()
    }

    override fun onDestroy() {
        if (started) { model.close(); host.destroy() }
        super.onDestroy()
    }

    /** Exports (favorites) go to the system share sheet; nothing is uploaded by the app itself. Returns a failure message, or null. */
    private fun share(name: String, text: String): String? {
        if (!Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,99}$").matches(name)) return "Export failed: invalid file name."
        if (text.length > 5_000_000) return "Export failed: the list is too large to share."
        // A fresh directory per export, so a share still being read is never overwritten; exports older than an hour are pruned.
        val root = File(cacheDir, "exports").apply { mkdirs() }
        val cutoff = System.currentTimeMillis() - 3_600_000
        root.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.deleteRecursively() }
        val file = File(File(root, UUID.randomUUID().toString()).apply { mkdirs() }, name)
        try { file.writeText(text) } catch (e: java.io.IOException) { return "Export failed: ${e.message ?: "could not write the file"}." }
        val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(send, name))
        return null
    }
}
