package com.hereliesaz.infiniteprompts.desktop

import com.hereliesaz.infiniteprompts.ComposerScript
import com.hereliesaz.infiniteprompts.DownloadRecord
import com.hereliesaz.infiniteprompts.Providers
import com.hereliesaz.infiniteprompts.ProviderPage
import com.hereliesaz.infiniteprompts.ProviderSession
import com.hereliesaz.infiniteprompts.WorkspaceEvent
import dev.datlag.kcef.KCEFBrowser
import dev.datlag.kcef.KCEFClient
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.cef.browser.CefBrowser
import org.cef.browser.CefFrame
import org.cef.callback.CefBeforeDownloadCallback
import org.cef.callback.CefDownloadItem
import org.cef.callback.CefDownloadItemCallback
import org.cef.callback.CefQueryCallback
import org.cef.handler.CefDownloadHandler
import org.cef.handler.CefLoadHandler
import org.cef.handler.CefRequestHandler
import org.cef.handler.CefLifeSpanHandlerAdapter
import org.cef.handler.CefLoadHandlerAdapter
import org.cef.handler.CefMessageRouterHandlerAdapter
import org.cef.handler.CefRequestHandlerAdapter
import org.cef.misc.BoolRef
import org.cef.network.CefRequest
import org.cef.browser.CefMessageRouter

/**
 * The live provider website in a real embedded Chromium, with a normal sign-in. Native code owns this page: it runs the
 * fixed composer adapters from extension/composer.mjs and is the shared workspace's transport through [session]
 * ([ProviderSession] holds every rule and is tested without a browser). The only channel the provider page has back to
 * native code is one message-only query, accepted from the main frame of a recognized provider origin, that carries
 * composer results; it has no capabilities, and results are self-reported by the page. There is no relay and no second
 * page: the prompt panel is Compose, in a window floating above this one.
 *
 * Browser callbacks arrive on Chromium threads; each is forwarded to [scope], which must run on the UI thread.
 */
class BrowserHost(
    client: KCEFClient,
    composer: String,
    private val scope: CoroutineScope,
    private val downloadsDir: File,
    private val events: (WorkspaceEvent) -> Unit,
) {
    val browser: KCEFBrowser = client.createBrowser("about:blank", org.cef.browser.CefRendering.DEFAULT)

    private val page = object : ProviderPage {
        override val url: String? get() = browser.url
        override fun load(url: String) { browser.loadURL(url) }
        override fun run(script: String) { browser.executeJavaScript(HOST_SHIM + script, browser.url ?: "", 0) }
    }

    /** The transport for [com.hereliesaz.infiniteprompts.Workspace]; one per browser. */
    val session = ProviderSession(scope, composer, page) { events(it) }

    private val saving = ConcurrentHashMap<Int, File>()
    /** The current main-frame load failed; Chromium still reports it as ended, which must not count as ready. */
    @Volatile private var failed = false

    /** Sign-in pop-ups share these handlers; only the provider page itself drives the workspace. */
    private fun isPage(other: CefBrowser) = other.identifier == browser.identifier

    init {
        val router = CefMessageRouter.create(CefMessageRouter.CefMessageRouterConfig("cefQuery", "cefQueryCancel"))
        router.addHandler(object : CefMessageRouterHandlerAdapter() {
            override fun onQuery(browser: CefBrowser, frame: CefFrame, queryId: Long, request: String, persistent: Boolean, callback: CefQueryCallback): Boolean {
                val origin = originOf(frame.url)
                val main = frame.isMain
                if (isPage(browser) && origin != null && origin in Providers.allOrigins && request.length <= MAX_MESSAGE) scope.launch { session.onComposerMessage(request, origin, main) }
                callback.success("")
                return true
            }
        }, true)
        client.addMessageRouter(router)
        client.addLoadHandler(object : CefLoadHandlerAdapter() {
            override fun onLoadStart(browser: CefBrowser, frame: CefFrame, transitionType: CefRequest.TransitionType?) {
                if (isPage(browser) && frame.isMain) failed = false
            }

            override fun onLoadEnd(browser: CefBrowser, frame: CefFrame, httpStatusCode: Int) {
                if (isPage(browser) && frame.isMain && !failed) { val url = frame.url; scope.launch { session.onPageFinished(url) } }
            }

            override fun onLoadError(browser: CefBrowser, frame: CefFrame, errorCode: CefLoadHandler.ErrorCode, errorText: String, failedUrl: String) {
                // ERR_ABORTED is a navigation replaced by another, not a broken page.
                if (!isPage(browser) || !frame.isMain || errorCode == CefLoadHandler.ErrorCode.ERR_ABORTED) return
                failed = true
                scope.launch { session.onPageFailed() }
            }
        })
        client.addRequestHandler(object : CefRequestHandlerAdapter() {
            override fun onBeforeBrowse(browser: CefBrowser, frame: CefFrame, request: CefRequest, userGesture: Boolean, isRedirect: Boolean): Boolean =
                !NavigationPolicy.allows(request.url, frame.isMain)

            override fun onRenderProcessTerminated(browser: CefBrowser, status: CefRequestHandler.TerminationStatus) {
                if (isPage(browser)) { failed = true; scope.launch { session.onPageFailed() } }
            }
        })
        client.addLifeSpanHandler(object : CefLifeSpanHandlerAdapter() {
            /** A sign-in pop-up opens as its own window (it needs its opener); returning true refuses any other address. */
            override fun onBeforePopup(browser: CefBrowser, frame: CefFrame, targetUrl: String, targetFrameName: String?): Boolean =
                !NavigationPolicy.allowsPopup(targetUrl)
        })
        client.addDownloadHandler(object : CefDownloadHandler {
            override fun onBeforeDownload(browser: CefBrowser, item: CefDownloadItem, suggestedName: String, callback: CefBeforeDownloadCallback) {
                if (!DownloadPolicy.accept(session.isAuthorized, item.url ?: "", item.mimeType, suggestedName)) {
                    scope.launch { events(WorkspaceEvent.DownloadUnavailable) }
                    return // not continued: Chromium cancels it
                }
                val target = try { downloadsDir.mkdirs(); DownloadPolicy.uniqueFile(downloadsDir, suggestedName, saving.values.toSet()) } catch (_: Exception) { null }
                if (target == null) { scope.launch { events(WorkspaceEvent.DownloadUnavailable) }; return }
                saving[item.id] = target
                callback.Continue(target.absolutePath, false)
            }

            override fun onDownloadUpdated(browser: CefBrowser, item: CefDownloadItem, callback: CefDownloadItemCallback) {
                if (item.isCanceled) { saving.remove(item.id); return }
                if (!item.isComplete) return
                val file = saving.remove(item.id) ?: return
                val record = DownloadRecord(DownloadPolicy.newRecordId(), file.name, file.length())
                scope.launch { events(WorkspaceEvent.Download(record)) }
            }
        })
    }

    fun dispose() { browser.close(true) }

    companion object {
        const val MAX_MESSAGE = 4_000

        /** The composer script posts to `window.__infiniteHost`; here that is the one message-only query. Always replaced, never trusted from the page. */
        val HOST_SHIM = "window.${ComposerScript.HOST_OBJECT}={postMessage:function(m){window.cefQuery({request:String(m),onSuccess:function(){},onFailure:function(){}});}};"
    }
}
