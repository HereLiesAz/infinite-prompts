package com.hereliesaz.infiniteprompts

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.webkit.URLUtil
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebRequestError
import org.mozilla.geckoview.WebResponse
import kotlin.concurrent.thread

/** One GeckoRuntime per process: creating a second one throws. */
object GeckoRuntimes {
    private var runtime: GeckoRuntime? = null

    fun get(context: Context): GeckoRuntime = runtime ?: GeckoRuntime.create(
        context.applicationContext,
        GeckoRuntimeSettings.Builder()
            .remoteDebuggingEnabled(BuildConfig.DEBUG)
            .javaScriptEnabled(true)
            .aboutConfigEnabled(false)
            .webManifest(true)
            .build(),
    ).also { runtime = it }
}

/**
 * The live provider website in Firefox's engine (GeckoView), with the same contract as the WebView host: the page
 * loads at once, the user signs in there, and the composer probe and sends run only after the user confirms. Passkeys,
 * Google sign-in and ordinary browser behavior work here as they do in Firefox. The composer adapters run in a built-in
 * extension's content script (assets/gecko-ext, built from extension/composer.mjs), which the page cannot see and which
 * talks to this class over a native-messaging port. Main thread only.
 */
class GeckoProviderHost(
    private val context: Context,
    private val events: (WorkspaceEvent) -> Unit,
) : PageHost, DownloadAutomationHost {
    companion object {
        /** The native-app name the content script connects to (gecko-ext/content.js). */
        const val NATIVE_APP = "infiniteHost"
        const val AUTOMATION_APP = "infiniteAutomation"
        private const val EXTENSION_URI = "resource://android/assets/gecko-ext/"
        private const val EXTENSION_ID = "composer@infiniteprompts.hereliesaz.com"
        private const val TAG = "GeckoProviderHost"
    }

    private val main = Handler(Looper.getMainLooper())
    private val runtime: GeckoRuntime = GeckoRuntimes.get(context)
    private var current: Providers.Provider? = null
    private var readySent = false
    /** The page left the provider's site while unlocked; only a load back on that site makes it ready again. */
    private var leftSite = false
    private var authorized = false
    private var pendingId: String? = null
    private var imageRequest: String? = null
    private var imageReply: ((String?) -> Unit)? = null
    private fun finishImage(digest: String?) {
        val reply = imageReply
        imageRequest = null; imageReply = null
        reply?.invoke(digest)
    }
    /** One slot per question, so the icon's polling can never swallow a drop's answer. */
    private val hoverReplies = HashMap<String, (HoverKind) -> Unit>()
    private var retargetRequest: String? = null
    private var retargetReply: ((String) -> Unit)? = null
    private var probeAttempt = 0
    private var composerTarget: ComposerTarget? = null
    /** Bumped on every open, close and lock; delayed work from an older session is dropped. */
    private var epoch = 0L
    private var requestSeq = 0

    private var extension: WebExtension? = null
    private var extensionFailed = false
    private var pendingUrl: String? = null
    /** The content script's port in the main page; null until the page's script connects, and after it leaves. */
    private var port: WebExtension.Port? = null
    private var automationPort: WebExtension.Port? = null
    private var automationSession: GeckoSession? = null
    private var automationOrigin: String? = null
    private var automationProviderId: String? = null
    private var automationEpoch = -1L
    private var targetRequestId: String? = null
    private var targetReply: ((SemanticTarget?) -> Unit)? = null
    private var url: String? = null
    private var canBack = false
    private var rebuildOnNextOpen = false
    private val healthWaiters = HashMap<String, (String) -> Unit>()

    private val _downloadLearning = MutableStateFlow(DownloadLearningStatus())
    override val downloadLearning: StateFlow<DownloadLearningStatus> = _downloadLearning
    private var learningCaptureId: String? = null
    private var learningSequence = 0
    private var learningAwaitingReturn = false
    private var learningReturnRequested = false
    private var learningReturnCandidate: SemanticTarget? = null
    private var learningDownloadCandidate: SemanticTarget? = null
    private var learningDownloadCandidateAtNanos: Long? = null
    private val learningSamples = mutableListOf<DownloadSample>()
    private val learningObservations = mutableListOf<WorkflowObservation>()
    private var learningTimeout: Runnable? = null

    private data class AutomationRun(
        val id: String,
        val epoch: Long,
        val targets: List<SemanticTarget>,
        val plan: DownloadExecutionPlan,
        val calibration: Boolean,
        var index: Int = 0,
        var completedBefore: Int = 0,
        var expectedState: PageState? = null,
        var resumeAfterState: (() -> Unit)? = null,
        var stateRequestId: String? = null,
        var stateTimeout: Runnable? = null,
        var commandRequestId: String? = null,
        var commandName: String? = null,
        var commandReply: ((Boolean) -> Unit)? = null,
        var commandTimeout: Runnable? = null,
        var awaitingDownload: Boolean = false,
        var downloadCommandSent: Boolean = false,
        var downloadCommandSentAtNanos: Long? = null,
        var downloadReceived: Boolean = false,
        var downloadTimeout: Runnable? = null,
    )
    private var automationRun: AutomationRun? = null

    private var session: GeckoSession = newSession()
    private val _views = MutableStateFlow<View>(GeckoView(context).also { it.setSession(session) })
    override val views: StateFlow<View> = _views

    private val _popup = MutableStateFlow<View?>(null)
    override val popup: StateFlow<View?> = _popup
    private var popupSession: GeckoSession? = null

    private val _iconLoads = MutableStateFlow<PageIconLoad?>(null)
    override val iconLoads: StateFlow<PageIconLoad?> = _iconLoads
    private var iconLoadSequence = 0L

    private fun emit(event: WorkspaceEvent) { main.post { events(event) } }

    private val preferences by lazy { PreferencesStore(context) }
    private fun desktopKey(provider: String) = "android.desktopMode.$provider"
    override fun isDesktopMode(): Boolean = current?.id?.let { preferences.get(desktopKey(it)) == "true" } == true

    private fun settings() = GeckoSessionSettings.Builder()
        .usePrivateMode(false)
        .allowJavascript(true)
        .useTrackingProtection(false)
        .userAgentMode(if (isDesktopMode()) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP else GeckoSessionSettings.USER_AGENT_MODE_MOBILE)
        .viewportMode(if (isDesktopMode()) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP else GeckoSessionSettings.VIEWPORT_MODE_MOBILE)
        .build()

    private fun newSession(): GeckoSession = GeckoSession(settings()).also { s ->
        s.setNavigationDelegate(navigation(true))
        s.setProgressDelegate(progress())
        s.setContentDelegate(content(true))
        s.setPromptDelegate(prompts())
        s.open(runtime)
        attachMessaging(s)
    }

    init { installExtension() }

    private fun installExtension() {
        extensionFailed = false
        runtime.webExtensionController.ensureBuiltIn(EXTENSION_URI, EXTENSION_ID).accept(
            { ext ->
                main.post {
                    extension = ext
                    attachMessaging(session)
                    pendingUrl?.let { session.loadUri(it); pendingUrl = null }
                }
            },
            { error ->
                Log.e(TAG, "composer extension failed to install", error)
                main.post {
                    extensionFailed = true
                    // Never a white page: the site still loads, locked, and Retry installs again.
                    pendingUrl?.let { session.loadUri(it); pendingUrl = null }
                    blank()
                }
            },
        )
    }

    /** Routes the content script's port for [s] to this class. Needs the extension; a no-op until it is installed. */
    private fun attachMessaging(s: GeckoSession) {
        val ext = extension ?: return
        s.webExtensionController.setMessageDelegate(ext, object : WebExtension.MessageDelegate {
            override fun onConnect(port: WebExtension.Port) { main.post { connected(s, port) } }
        }, NATIVE_APP)
        // A separate native-messaging app name and delegate keeps automation isolated from composer results.
        s.webExtensionController.setMessageDelegate(ext, object : WebExtension.MessageDelegate {
            override fun onConnect(port: WebExtension.Port) { main.post { connectedAutomation(s, port) } }
        }, AUTOMATION_APP)
    }

    private fun originOf(url: String?): String? {
        val uri = try { Uri.parse(url ?: return null) } catch (_: Exception) { return null }
        if (uri.scheme != "https" || uri.host == null || uri.port != -1 || uri.userInfo != null) return null
        return "https://${uri.host}"
    }

    private fun connected(s: GeckoSession, p: WebExtension.Port) {
        val origin = originOf(p.sender.url)
        val provider = current
        // Same rule as the WebView host: the main frame of a recognized provider origin, for the selected provider.
        if (s !== session || !p.sender.isTopLevel || provider == null || origin == null ||
            origin !in Providers.allOrigins || origin.removePrefix("https://") !in provider.hosts) { p.disconnect(); return }
        port = p
        p.setDelegate(object : WebExtension.PortDelegate {
            override fun onPortMessage(message: Any, port: WebExtension.Port) { main.post { fromPage(message, port) } }
            override fun onDisconnect(port: WebExtension.Port) { main.post { if (this@GeckoProviderHost.port === port) this@GeckoProviderHost.port = null } }
        })
    }

    private fun connectedAutomation(s: GeckoSession, p: WebExtension.Port) {
        val origin = originOf(p.sender.url)
        val provider = current
        if (provider == null || !DownloadAutomationPolicy.connectionAllowed(
                sessionMatches = s === session,
                topLevel = p.sender.isTopLevel,
                providerSelected = true,
                httpsOriginAllowed = origin != null && origin.startsWith("https://") && origin in Providers.allOrigins,
                providerHostAllowed = origin != null && origin.removePrefix("https://") in provider.hosts,
            )
        ) { p.disconnect(); return }
        automationPort?.let { previous ->
            targetReply?.invoke(null)
            targetReply = null
            targetRequestId = null
            automationRun?.let { run ->
                run.stateTimeout?.let(main::removeCallbacks)
                run.stateTimeout = null
                run.stateRequestId = null
                run.commandTimeout?.let(main::removeCallbacks)
                run.commandTimeout = null
                run.commandRequestId = null
                run.commandName = null
                run.commandReply = null
            }
            previous.disconnect()
        }
        automationPort = p
        automationSession = s
        automationOrigin = origin
        automationProviderId = provider.id
        automationEpoch = epoch
        p.setDelegate(object : WebExtension.PortDelegate {
            override fun onPortMessage(message: Any, port: WebExtension.Port) {
                main.post { onAutomationMessage(message, port) }
            }
            override fun onDisconnect(port: WebExtension.Port) {
                main.post {
                    if (automationPort === port) {
                        automationPort = null
                        // Keep the last provider origin while the document is being replaced. The port is null,
                        // so no message is accepted; retaining the origin lets the navigation guard distinguish
                        // same-origin image-page transitions from leaving the provider.
                        targetReply?.invoke(null)
                        targetReply = null
                        targetRequestId = null
                        val captureAtDisconnect = learningCaptureId
                        val runAtDisconnect = automationRun
                        runAtDisconnect?.stateTimeout?.let(main::removeCallbacks)
                        runAtDisconnect?.stateTimeout = null
                        runAtDisconnect?.stateRequestId = null
                        runAtDisconnect?.commandTimeout?.let(main::removeCallbacks)
                        runAtDisconnect?.commandTimeout = null
                        runAtDisconnect?.commandRequestId = null
                        runAtDisconnect?.commandName = null
                        runAtDisconnect?.commandReply = null
                        // Full-page image/return navigation replaces the content script. Reconnect only
                        // on the same selected provider and verify the expected semantic page state.
                        main.postDelayed({
                            if (automationPort == null) {
                                if (captureAtDisconnect != null && learningCaptureId == captureAtDisconnect) {
                                    cancelDownloadLearning("The automation channel did not reconnect on the provider page.")
                                }
                                if (runAtDisconnect != null && automationRun === runAtDisconnect) {
                                    failAutomationRun(runAtDisconnect, "The provider automation channel did not reconnect.")
                                }
                            }
                        }, 10_000)
                    }
                }
            }
        })
        learningCaptureId?.let { id ->
            learningSequence = 0
            automationPort?.postMessage(JSONObject().put("command", "capture-start").put("captureId", id))
        }
        automationRun?.let { run ->
            if (run.epoch == epoch && origin == automationOrigin) {
                automationPort?.postMessage(JSONObject().put("command", "replay-start").put("replayId", run.id))
                run.expectedState?.let { expected -> requestExpectedState(run, expected) }
            }
        }
        automationRun?.let { run ->
            if (run.epoch == epoch && origin == automationOrigin) {
                automationPort?.postMessage(JSONObject().put("command", "replay-start").put("replayId", run.id))
                run.expectedState?.let { expected -> requestExpectedState(run, expected) }
            }
        }
    }

    private fun hasOnlyKeys(value: JSONObject, allowed: Set<String>): Boolean =
        value.keys().asSequence().all { it in allowed }

    private fun onAutomationMessage(message: Any, from: WebExtension.Port) {
        if (from !== automationPort) return
        val provider = current ?: return
        if (!DownloadAutomationPolicy.messageAllowed(
                currentPort = from === automationPort,
                sessionMatches = automationSession === session,
                epochMatches = automationEpoch == epoch,
                providerMatches = automationProviderId == provider.id,
                originMatches = originOf(url) == automationOrigin,
                providerHostAllowed = Providers.onProviderHost(provider, url),
            )
        ) {
            cancelDownloadLearning("The automation session or provider origin changed.")
            targetReply?.invoke(null)
            targetReply = null
            targetRequestId = null
            return
        }
        val data = message as? JSONObject ?: return cancelDownloadLearning("The automation channel returned an invalid message.")
        when (data.opt("type")) {
            "observation" -> {
                if (!hasOnlyKeys(data, setOf("type", "captureId", "sequence", "kind", "target", "pageState")) ||
                    data.opt("captureId") != learningCaptureId
                ) return
                val rawSequence = data.opt("sequence") as? Number
                    ?: return cancelDownloadLearning("The automation sequence was invalid.")
                val sequenceLong = rawSequence.toLong()
                if (rawSequence.toDouble() != sequenceLong.toDouble() ||
                    !DownloadAutomationPolicy.validSequence(
                        learningSequence,
                        sequenceLong,
                        DownloadWorkflowInference.MAX_OBSERVATIONS,
                    )
                ) return cancelDownloadLearning("The automation sequence was invalid.")
                val sequence = sequenceLong.toInt()
                if (learningObservations.size >= DownloadWorkflowInference.MAX_OBSERVATIONS) {
                    cancelDownloadLearning("The observed interaction sequence was invalid or too long.")
                    return
                }
                learningSequence = sequence
                when (data.opt("kind")) {
                    "activate", "back" -> {
                        val target = parseSemanticTarget(data.optJSONObject("target"))
                            ?: return cancelDownloadLearning("The browser reported an invalid semantic target.")
                        learningObservations += WorkflowObservation(ObservationKind.ACTIVATE, target)
                        if (learningAwaitingReturn) {
                            learningReturnRequested = true
                            learningReturnCandidate = target
                        } else if (target.isImageChoice() || target.isBackControl()) {
                            learningDownloadCandidate = null
                            learningDownloadCandidateAtNanos = null
                        } else if (learningObservations.any { it.kind == ObservationKind.ACTIVATE && it.target?.isImageChoice() == true } &&
                            target.isInteractiveControl()
                        ) {
                            learningDownloadCandidate = target
                            learningDownloadCandidateAtNanos = System.nanoTime()
                        }
                    }
                    "page-state" -> {
                        val state = data.optJSONObject("pageState")
                            ?: return cancelDownloadLearning("The browser reported invalid page state.")
                        if (!hasOnlyKeys(state, setOf("ready", "dialogPresent", "historyAvailable", "singleImageView", "menuPresent"))) {
                            return cancelDownloadLearning("The browser reported unexpected page-state fields.")
                        }
                        val ready = state.opt("ready") as? Boolean ?: return cancelDownloadLearning("Invalid page readiness state.")
                        val dialog = state.opt("dialogPresent") as? Boolean ?: return cancelDownloadLearning("Invalid dialog state.")
                        val history = state.opt("historyAvailable") as? Boolean ?: return cancelDownloadLearning("Invalid history state.")
                        val singleImage = state.opt("singleImageView") as? Boolean ?: return cancelDownloadLearning("Invalid image-view state.")
                        val menu = state.opt("menuPresent") as? Boolean ?: return cancelDownloadLearning("Invalid menu state.")
                        val pageState = PageState(ready, dialog, history, singleImage, menu)
                        if (learningAwaitingReturn) {
                            val initialState = learningObservations.firstOrNull { it.kind == ObservationKind.PAGE_STATE }?.pageState
                            if (learningReturnRequested && initialState != null && pageState.matchesListing(initialState)) {
                                recordLearningBack(learningReturnCandidate)
                            }
                            return
                        }
                        learningObservations += WorkflowObservation(
                            ObservationKind.PAGE_STATE,
                            pageState = pageState,
                        )
                    }
                    else -> cancelDownloadLearning("The browser reported an unsupported observation.")
                }
            }
            "target-result" -> {
                if (!hasOnlyKeys(data, setOf("type", "targetingId", "requestId", "ok", "target", "targetType", "ambiguous")) ||
                    !DownloadAutomationPolicy.requestMatches(targetRequestId, data.opt("targetingId") as? String) ||
                    !DownloadAutomationPolicy.requestMatches(targetRequestId, data.opt("requestId") as? String)
                ) return
                val ok = data.opt("ok") as? Boolean ?: false
                val targetType = data.opt("targetType") as? String
                val target = if (ok) parseSemanticTarget(data.optJSONObject("target")) else null
                val accepted = target?.takeIf {
                    (targetType == "image" && it.isImageChoice()) ||
                        (targetType == "control" && !it.isImageChoice() && it.isInteractiveControl())
                }
                val label = accepted?.let { it.accessibleName ?: it.imageAlt ?: it.testId ?: it.tag }
                val currentStatus = _downloadLearning.value
                _downloadLearning.value = when {
                    accepted == null -> currentStatus.copy(
                        targetedElement = null,
                        message = "The Orb could not identify one unique semantic page element.",
                    )
                    currentStatus.phase == DownloadLearningStatus.Phase.CALIBRATING && accepted.isImageChoice() -> {
                        val sampleTargets = currentStatus.workflow?.sampleImageTargets.orEmpty()
                        if (accepted in sampleTargets) currentStatus.copy(
                            targetedElement = accepted,
                            calibrationTarget = null,
                            message = "Select a different third image from the two learning samples.",
                        ) else currentStatus.copy(
                            targetedElement = accepted,
                            calibrationTarget = accepted,
                            message = "Calibration image targeted: $label",
                        )
                    }
                    currentStatus.phase == DownloadLearningStatus.Phase.SELECTING_BATCH && accepted.isImageChoice() -> {
                        val sampleTargets = currentStatus.workflow?.sampleImageTargets.orEmpty()
                        when {
                            accepted in sampleTargets -> currentStatus.copy(
                                targetedElement = accepted,
                                message = "That image was used in a learning sample. Select a different image.",
                            )
                            accepted in currentStatus.selectedImages -> currentStatus.copy(
                                targetedElement = accepted,
                                selectedImages = currentStatus.selectedImages - accepted,
                                message = "Image removed. " + (currentStatus.selectedImages.size - 1) + " remain selected.",
                            )
                            currentStatus.selectedImages.size >= DownloadLearningStatus.MAX_BATCH_ITEMS -> currentStatus.copy(
                                targetedElement = accepted,
                                message = "Batch limit reached (" + DownloadLearningStatus.MAX_BATCH_ITEMS + " images). Remove one before adding another.",
                            )
                            else -> currentStatus.copy(
                                targetedElement = accepted,
                                selectedImages = currentStatus.selectedImages + accepted,
                                message = "Selected " + (currentStatus.selectedImages.size + 1) + " images.",
                            )
                        }
                    }
                    else -> currentStatus.copy(
                        targetedElement = accepted,
                        message = if (label != null) "Orb targeted: $label" else "Orb targeted a page element.",
                    )
                }
                val callback = targetReply
                targetReply = null
                targetRequestId = null
                runCatching {
                    automationPort?.postMessage(JSONObject().put("command", "targeting-stop").put("targetingId", data.optString("targetingId")))
                }
                callback?.invoke(accepted)
            }
            "user-interference" -> {
                if (!hasOnlyKeys(data, setOf("type", "replayId"))) return
                val run = automationRun ?: return
                if (run.epoch == epoch && data.opt("replayId") == run.id) {
                    failAutomationRun(run, "Replay paused because you interacted with the page.")
                }
            }
            "page-state-result" -> {
                if (!hasOnlyKeys(data, setOf("type", "replayId", "requestId", "ok", "pageState"))) return
                val run = automationRun ?: return
                if (run.epoch != epoch || data.opt("replayId") != run.id || !DownloadAutomationPolicy.requestMatches(run.stateRequestId, data.opt("requestId") as? String)) return
                val ok = data.opt("ok") as? Boolean ?: return failAutomationRun(run, "The page-state result was malformed.")
                val stateJson = data.optJSONObject("pageState")
                    ?: return failAutomationRun(run, "The page-state result was missing.")
                if (!hasOnlyKeys(stateJson, setOf("ready", "dialogPresent", "historyAvailable", "singleImageView", "menuPresent"))) {
                    return failAutomationRun(run, "The page-state result contained unexpected fields.")
                }
                val state = PageState(
                    stateJson.opt("ready") as? Boolean ?: return failAutomationRun(run, "The page readiness state was invalid."),
                    stateJson.opt("dialogPresent") as? Boolean ?: return failAutomationRun(run, "The dialog state was invalid."),
                    stateJson.opt("historyAvailable") as? Boolean ?: return failAutomationRun(run, "The history state was invalid."),
                    stateJson.opt("singleImageView") as? Boolean ?: return failAutomationRun(run, "The image-view state was invalid."),
                    stateJson.opt("menuPresent") as? Boolean ?: return failAutomationRun(run, "The menu state was invalid."),
                )
                run.stateTimeout?.let(main::removeCallbacks)
                run.stateTimeout = null
                run.stateRequestId = null
                if (!ok || state != run.expectedState) {
                    failAutomationRun(run, "The provider did not reach the expected page state.")
                } else {
                    val resume = run.resumeAfterState
                    run.expectedState = null
                    run.resumeAfterState = null
                    resume?.invoke()
                }
            }
            "command-result" -> {
                if (!hasOnlyKeys(data, setOf("type", "captureId", "targetingId", "replayId", "requestId", "command", "ok", "reason")) ||
                    data.opt("command") !is String || data.opt("ok") !is Boolean
                ) {
                    cancelDownloadLearning("The automation channel returned an unexpected command result.")
                    return
                }
                val run = automationRun ?: return
                val requestId = data.opt("requestId") as? String ?: return
                if (run.epoch != epoch || data.opt("replayId") != run.id || !DownloadAutomationPolicy.requestMatches(run.commandRequestId, requestId) ||
                    data.opt("command") != run.commandName
                ) return
                run.commandTimeout?.let(main::removeCallbacks)
                run.commandTimeout = null
                run.commandRequestId = null
                run.commandName = null
                val callback = run.commandReply
                run.commandReply = null
                callback?.invoke(data.opt("ok") as Boolean)
            }
            else -> cancelDownloadLearning("The automation channel returned an unsupported message type.")
        }
    }

    private fun parseSemanticAnchor(value: JSONObject?): SemanticAnchor? {
        value ?: return null
        if (!hasOnlyKeys(value, setOf("tag", "role", "accessibleName", "testId"))) return null
        val tag = value.opt("tag") as? String ?: return null
        val role = value.opt("role") as? String ?: return null
        val tags = setOf("a", "button", "img", "div", "span", "main", "section", "li", "ul", "article", "figure", "nav")
        val roles = tags + setOf("group", "list", "listitem", "region", "dialog", "navigation", "presentation", "generic", "menuitem", "gridcell", "option", "tab", "checkbox", "radio", "switch", "heading", "none")
        if (tag !in tags || role !in roles) return null
        fun safe(key: String, max: Int): String? {
            val raw = value.opt(key) as? String ?: return null
            if (raw.isEmpty()) return null
            return raw.takeIf { it.length <= max && it.none(Char::isISOControl) }
        }
        return SemanticAnchor(tag, role, safe("accessibleName", 100), safe("testId", 80))
    }

    private fun parseSemanticTarget(value: JSONObject?): SemanticTarget? {
        value ?: return null
        if (!hasOnlyKeys(value, setOf("tag", "role", "accessibleName", "testId", "imageAlt", "containsImage", "ancestors"))) return null
        val tag = value.opt("tag") as? String ?: return null
        val role = value.opt("role") as? String ?: return null
        val tags = setOf("a", "button", "img", "div", "span", "main", "section", "li", "ul", "article", "figure", "nav")
        val roles = tags + setOf("group", "list", "listitem", "region", "dialog", "navigation", "presentation", "generic", "menuitem", "gridcell", "option", "tab", "checkbox", "radio", "switch", "heading", "none")
        if (tag !in tags || role !in roles) return null
        fun safe(key: String, max: Int): String? {
            val raw = value.opt(key) as? String ?: return null
            if (raw.isEmpty()) return null
            return raw.takeIf { it.length <= max && it.none(Char::isISOControl) }
        }
        val containsImage = value.opt("containsImage") as? Boolean ?: return null
        val ancestorsJson = value.opt("ancestors") as? JSONArray ?: return null
        if (ancestorsJson.length() > 4) return null
        val ancestors = mutableListOf<SemanticAnchor>()
        for (index in 0 until ancestorsJson.length()) {
            ancestors += parseSemanticAnchor(ancestorsJson.optJSONObject(index)) ?: return null
        }
        return SemanticTarget(
            tag, role, safe("accessibleName", 100), safe("testId", 80),
            safe("imageAlt", 100), containsImage, ancestors,
        )
    }

    override fun inspectPageElementAt(point: ComposerTarget, onResult: (SemanticTarget?) -> Unit) {
        val provider = current
        val channel = automationPort
        if (!authorized || provider == null || channel == null ||
            !Providers.onProviderHost(provider, url) || automationSession !== session ||
            automationEpoch != epoch || automationProviderId != provider.id ||
            originOf(url) != automationOrigin || targetRequestId != null || point.key != null
        ) {
            onResult(null)
            return
        }
        val requestId = java.util.UUID.randomUUID().toString()
        val requestEpoch = epoch
        targetRequestId = requestId
        targetReply = { target ->
            onResult(target.takeIf {
                epoch == requestEpoch && authorized && current === provider &&
                    automationPort === channel && originOf(url) == automationOrigin
            })
        }
        val sent = runCatching {
            channel.postMessage(JSONObject().put("command", "targeting-start").put("targetingId", requestId))
            channel.postMessage(
                JSONObject().put("command", "inspect-at-point")
                    .put("targetingId", requestId).put("requestId", requestId)
                    .put("x", point.x).put("y", point.y),
            )
        }.isSuccess
        if (!sent) {
            targetRequestId = null
            targetReply = null
            onResult(null)
            return
        }
        main.postDelayed({
            if (targetRequestId == requestId) {
                targetRequestId = null
                val callback = targetReply
                targetReply = null
                runCatching { channel.postMessage(JSONObject().put("command", "targeting-stop").put("targetingId", requestId)) }
                callback?.invoke(null)
            }
        }, 2_500)
    }

    override fun validateDownloadWorkflow(): Boolean {
        val status = _downloadLearning.value
        val target = status.calibrationTarget ?: return false
        val sampleTargets = status.workflow?.sampleImageTargets.orEmpty()
        if (status.phase != DownloadLearningStatus.Phase.CALIBRATING || target in sampleTargets) return false
        return startAutomationRun(listOf(target), calibration = true)
    }

    override fun beginBatchSelection(): Boolean {
        val status = _downloadLearning.value
        if (status.phase !in setOf(DownloadLearningStatus.Phase.READY, DownloadLearningStatus.Phase.COMPLETE)) return false
        _downloadLearning.value = status.copy(
            phase = DownloadLearningStatus.Phase.SELECTING_BATCH,
            selectedImages = emptyList(),
            targetedElement = null,
            completedItems = 0,
            totalItems = 0,
            failedIndex = null,
            message = "Drop the Orb onto each image to add it to the batch.",
        )
        return true
    }

    override fun clearBatchSelection() {
        val status = _downloadLearning.value
        if (status.phase == DownloadLearningStatus.Phase.SELECTING_BATCH) {
            _downloadLearning.value = status.copy(
                selectedImages = emptyList(),
                targetedElement = null,
                message = "Batch selection cleared. Drop the Orb onto images to select them.",
            )
        }
    }

    override fun cancelBatchSelection() {
        val status = _downloadLearning.value
        if (status.phase != DownloadLearningStatus.Phase.SELECTING_BATCH) return
        _downloadLearning.value = status.copy(
            phase = DownloadLearningStatus.Phase.READY,
            selectedImages = emptyList(),
            targetedElement = null,
            message = "Batch selection cancelled. The validated workflow is still available.",
        )
    }

    override fun runBatch(): Boolean {
        val status = _downloadLearning.value
        if (status.phase != DownloadLearningStatus.Phase.SELECTING_BATCH || status.selectedImages.isEmpty()) return false
        return startAutomationRun(status.selectedImages, calibration = false)
    }

    override fun cancelBatchRun() {
        val run = automationRun
        val status = _downloadLearning.value
        if (run != null) clearAutomationRun(run)
        _downloadLearning.value = when {
            run?.calibration == true -> status.copy(
                phase = DownloadLearningStatus.Phase.CALIBRATING,
                message = "Calibration cancelled. A download already in flight may still finish; the learned workflow is still available.",
            )
            status.phase == DownloadLearningStatus.Phase.FAILED || status.phase == DownloadLearningStatus.Phase.RUNNING_BATCH ->
                status.copy(
                    phase = DownloadLearningStatus.Phase.READY,
                    selectedImages = emptyList(),
                    completedItems = 0,
                    totalItems = 0,
                    failedIndex = null,
                    targetedElement = null,
                    message = "Batch cancelled. A download already in flight may still finish; the validated workflow is still available.",
                )
            else -> status
        }
    }

    override fun retryFailedBatchItem(): Boolean {
        val status = _downloadLearning.value
        val failed = status.failedIndex ?: return false
        if (status.phase != DownloadLearningStatus.Phase.FAILED || status.selectedImages.isEmpty()) return false
        return startAutomationRun(status.selectedImages, calibration = false, startIndex = failed, completedBefore = status.completedItems)
    }

    override fun skipFailedBatchItem(): Boolean {
        val status = _downloadLearning.value
        val failed = status.failedIndex ?: return false
        if (status.phase != DownloadLearningStatus.Phase.FAILED) return false
        val next = failed + 1
        val completed = status.completedItems
        if (next >= status.selectedImages.size) {
            _downloadLearning.value = status.copy(
                phase = DownloadLearningStatus.Phase.COMPLETE,
                completedItems = completed,
                message = "Batch finished with the failed item skipped. " + completed + " of " + status.selectedImages.size + " images downloaded.",
                failedIndex = null,
            )
            return true
        }
        return startAutomationRun(status.selectedImages, calibration = false, startIndex = next, completedBefore = completed)
    }

    private fun startAutomationRun(
        targets: List<SemanticTarget>,
        calibration: Boolean,
        startIndex: Int = 0,
        completedBefore: Int = 0,
    ): Boolean {
        val provider = current ?: return false
        val status = _downloadLearning.value
        val workflow = status.workflow ?: return false
        val channel = automationPort ?: return false
        if (!authorized || !Providers.onProviderHost(provider, url) || originOf(url) != workflow.providerOrigin ||
            automationSession !== session || automationEpoch != epoch || automationProviderId != provider.id ||
            targets.isEmpty() ||
            (!calibration && !DownloadAutomationPolicy.validBatchSize(targets.size, DownloadLearningStatus.MAX_BATCH_ITEMS)) ||
            targets.any { !it.isImageChoice() } ||
            targets.distinct().size != targets.size || startIndex !in targets.indices
        ) return false
        if (targets.any { it in workflow.sampleImageTargets }) return false
        val plan = when (val result = DownloadWorkflowPlanner.create(workflow)) {
            is DownloadPlanResult.Success -> result.plan
            is DownloadPlanResult.Rejected -> {
                _downloadLearning.value = status.copy(message = result.reason)
                return false
            }
        }
        if (automationRun != null) return false
        val run = AutomationRun(
            id = java.util.UUID.randomUUID().toString(),
            epoch = epoch,
            targets = targets,
            plan = plan,
            calibration = calibration,
            index = startIndex,
            completedBefore = completedBefore,
        )
        automationRun = run
        _downloadLearning.value = status.copy(
            phase = if (calibration) DownloadLearningStatus.Phase.RUNNING_CALIBRATION else DownloadLearningStatus.Phase.RUNNING_BATCH,
            completedItems = completedBefore,
            totalItems = targets.size,
            failedIndex = null,
            message = if (calibration) "Validating the learned workflow on a third image."
                else "Downloading image " + (startIndex + 1) + " of " + targets.size + ".",
        )
        val started = runCatching {
            channel.postMessage(JSONObject().put("command", "replay-start").put("replayId", run.id))
        }.isSuccess
        if (!started) {
            clearAutomationRun(run)
            _downloadLearning.value = _downloadLearning.value.copy(
                phase = if (calibration) DownloadLearningStatus.Phase.CALIBRATING else DownloadLearningStatus.Phase.FAILED,
                message = "The automation channel could not start replay.",
                failedIndex = if (calibration) null else startIndex,
            )
            return false
        }
        runCurrentTarget(run)
        return true
    }

    private fun runCurrentTarget(run: AutomationRun) {
        if (automationRun !== run || run.epoch != epoch) return
        if (run.index >= run.targets.size) {
            finishAutomationRun(run)
            return
        }
        run.awaitingDownload = false
        run.downloadCommandSent = false
        run.downloadCommandSentAtNanos = null
        run.downloadReceived = false
        requestExpectedState(run, run.plan.initialState) {
            executePreparationSteps(run, run.plan.beforeImage, 0) {
                activateAndWait(run, "activate-image", run.targets[run.index], run.plan.focusedState) {
                    executePreparationSteps(run, run.plan.beforeDownload, 0) {
                        activateDownloadForRun(run)
                    }
                }
            }
        }
    }

    private fun executePreparationSteps(
        run: AutomationRun,
        steps: List<WorkflowStep>,
        index: Int,
        onComplete: () -> Unit,
    ) {
        if (automationRun !== run) return
        if (index >= steps.size) return onComplete()
        val step = steps[index]
        when (step.kind) {
            WorkflowStepKind.WAIT_FOR_PAGE -> {
                val expected = step.expectedState ?: return failAutomationRun(run, "A required page state was incomplete.")
                requestExpectedState(run, expected) { executePreparationSteps(run, steps, index + 1, onComplete) }
            }
            WorkflowStepKind.NAVIGATE, WorkflowStepKind.OPEN_MENU -> {
                val target = step.target ?: return failAutomationRun(run, "A required navigation control was missing.")
                val command = if (step.kind == WorkflowStepKind.NAVIGATE) "activate-navigation" else "activate-menu"
                val nextWait = (index + 1 until steps.size).firstOrNull { steps[it].kind == WorkflowStepKind.WAIT_FOR_PAGE }
                if (nextWait != index + 1) {
                    return failAutomationRun(run, "A navigation or menu action has no immediate state check.")
                }
                val expected = steps[nextWait].expectedState
                    ?: return failAutomationRun(run, "A navigation state was incomplete.")
                activateAndWait(run, command, target, expected) {
                    executePreparationSteps(run, steps, nextWait + 1, onComplete)
                }
            }
            else -> failAutomationRun(run, "The inferred workflow contains an unsupported preparation step.")
        }
    }

    private fun activateAndWait(
        run: AutomationRun,
        command: String,
        target: SemanticTarget,
        expected: PageState,
        onComplete: () -> Unit,
    ) {
        run.expectedState = expected
        run.resumeAfterState = onComplete
        sendAutomationCommand(run, command, target) { ok ->
            if (!ok) failAutomationRun(run, "The site's " + command.removePrefix("activate-") + " control could not be uniquely resolved.")
            else requestExpectedState(run, expected)
        }
    }

    private fun activateDownloadForRun(run: AutomationRun) {
        if (automationRun !== run) return
        run.awaitingDownload = true
        run.downloadReceived = false
        val timeout = Runnable {
            if (automationRun === run && run.awaitingDownload && !run.downloadReceived) {
                failAutomationRun(run, "The site's download action did not produce a native image download.")
            }
        }
        run.downloadTimeout = timeout
        main.postDelayed(timeout, 25_000)
        run.downloadCommandSentAtNanos = System.nanoTime()
        val sent = sendAutomationCommand(run, "activate-download", run.plan.downloadTarget) { ok ->
            if (!ok) {
                failAutomationRun(run, "The site's download control could not be activated.")
            } else {
                if (run.downloadReceived) completeNativeDownload(run)
            }
        }
        run.downloadCommandSent = sent
        if (sent && run.downloadReceived) completeNativeDownload(run)
    }

    private fun onNativeDownloadForRun(run: AutomationRun) {
        if (automationRun !== run || run.epoch != epoch || !run.awaitingDownload) return
        val sentAt = run.downloadCommandSentAtNanos ?: return
        val elapsed = System.nanoTime() - sentAt
        if (elapsed < 0L || elapsed > 25_000_000_000L) return
        run.downloadReceived = true
        // A real native image response is the only success signal; the command acknowledgement is not.
        run.commandTimeout?.let(main::removeCallbacks)
        run.commandTimeout = null
        run.commandRequestId = null
        run.commandName = null
        run.commandReply = null
        completeNativeDownload(run)
    }

    private fun completeNativeDownload(run: AutomationRun) {
        if (automationRun !== run || run.epoch != epoch || !run.awaitingDownload || !run.downloadCommandSent || !run.downloadReceived) return
        run.awaitingDownload = false
        run.downloadTimeout?.let(main::removeCallbacks)
        run.downloadTimeout = null
        val returnTarget = run.plan.returnTarget
        if (returnTarget != null) {
            activateAndWait(run, "activate-return", returnTarget, run.plan.initialState) {
                completeAutomationItem(run)
            }
        } else {
            if (!canGoBack()) return failAutomationRun(run, "The learned workflow needs browser history to return to the image list.")
            run.expectedState = run.plan.initialState
            run.resumeAfterState = { completeAutomationItem(run) }
            session.goBack()
            requestExpectedState(run, run.plan.initialState)
        }
    }

    private fun completeAutomationItem(run: AutomationRun) {
        if (automationRun !== run) return
        run.completedBefore += 1
        run.index += 1
        _downloadLearning.value = _downloadLearning.value.copy(
            completedItems = run.completedBefore,
            message = if (run.calibration) "Third-image calibration download verified." else
                "Downloaded " + run.completedBefore + " of " + run.targets.size + " selected images.",
        )
        runCurrentTarget(run)
    }

    private fun requestExpectedState(run: AutomationRun, expected: PageState, onComplete: (() -> Unit)? = null) {
        if (automationRun !== run || run.epoch != epoch) return
        if (onComplete != null) run.resumeAfterState = onComplete
        run.expectedState = expected
        val channel = automationPort ?: return
        if (run.stateRequestId != null) return
        val requestId = java.util.UUID.randomUUID().toString()
        run.stateRequestId = requestId
        val timeout = Runnable {
            if (automationRun === run && run.stateRequestId == requestId) {
                run.stateRequestId = null
                failAutomationRun(run, "The page did not reach the expected state.")
            }
        }
        run.stateTimeout = timeout
        main.postDelayed(timeout, 10_000)
        val sent = runCatching {
            channel.postMessage(
                JSONObject().put("command", "wait-for-page-state")
                    .put("replayId", run.id).put("requestId", requestId)
                    .put("expectedState", JSONObject().put("ready", expected.ready)
                        .put("dialogPresent", expected.dialogPresent)
                        .put("historyAvailable", expected.historyAvailable)
                        .put("singleImageView", expected.singleImageView)
                        .put("menuPresent", expected.menuPresent)),
            )
        }.isSuccess
        if (!sent) {
            main.removeCallbacks(timeout)
            run.stateTimeout = null
            run.stateRequestId = null
            failAutomationRun(run, "The page-state request could not be sent.")
        }
    }

    private fun sendAutomationCommand(
        run: AutomationRun,
        command: String,
        target: SemanticTarget,
        onResult: (Boolean) -> Unit,
    ): Boolean {
        if (automationRun !== run || run.epoch != epoch) return false
        val channel = automationPort
        if (channel == null) {
            failAutomationRun(run, "The page automation channel is disconnected.")
            return false
        }
        val requestId = java.util.UUID.randomUUID().toString()
        run.commandRequestId = requestId
        run.commandName = command
        run.commandReply = onResult
        val timeout = Runnable {
            if (automationRun === run && run.commandRequestId == requestId) {
                run.commandRequestId = null
                run.commandName = null
                run.commandReply = null
                if (run.awaitingDownload) {
                    // The native response is the success signal; it may arrive after the DOM acknowledgement timeout.
                    return@Runnable
                }
                if (run.expectedState != null) requestExpectedState(run, run.expectedState!!)
                else failAutomationRun(run, "The site did not acknowledge the semantic action.")
            }
        }
        run.commandTimeout = timeout
        main.postDelayed(timeout, 4_000)
        val sent = runCatching {
            channel.postMessage(
                JSONObject().put("command", command).put("replayId", run.id)
                    .put("requestId", requestId).put("target", semanticTargetJson(target)),
            )
        }.isSuccess
        if (!sent) {
            main.removeCallbacks(timeout)
            run.commandTimeout = null
            run.commandRequestId = null
            run.commandName = null
            run.commandReply = null
            failAutomationRun(run, "The semantic action could not be sent.")
            return false
        }
        return true
    }

    private fun semanticTargetJson(target: SemanticTarget): JSONObject {
        val ancestors = JSONArray()
        target.ancestors.forEach { anchor ->
            ancestors.put(
                JSONObject().put("tag", anchor.tag).put("role", anchor.role)
                    .put("accessibleName", anchor.accessibleName ?: JSONObject.NULL)
                    .put("testId", anchor.testId ?: JSONObject.NULL),
            )
        }
        return JSONObject().put("tag", target.tag).put("role", target.role)
            .put("accessibleName", target.accessibleName ?: JSONObject.NULL)
            .put("testId", target.testId ?: JSONObject.NULL)
            .put("imageAlt", target.imageAlt ?: JSONObject.NULL)
            .put("containsImage", target.containsImage)
            .put("ancestors", ancestors)
    }

    private fun clearAutomationRun(run: AutomationRun) {
        if (automationRun !== run) return
        run.stateTimeout?.let(main::removeCallbacks)
        run.commandTimeout?.let(main::removeCallbacks)
        run.downloadTimeout?.let(main::removeCallbacks)
        runCatching { automationPort?.postMessage(JSONObject().put("command", "replay-stop").put("replayId", run.id)) }
        run.stateRequestId = null
        run.commandRequestId = null
        run.commandReply = null
        run.expectedState = null
        run.resumeAfterState = null
        automationRun = null
    }

    private fun failAutomationRun(run: AutomationRun, reason: String) {
        if (automationRun !== run) return
        clearAutomationRun(run)
        val status = _downloadLearning.value
        _downloadLearning.value = if (run.calibration) {
            status.copy(
                phase = DownloadLearningStatus.Phase.CALIBRATING,
                targetedElement = run.targets.firstOrNull(),
                calibrationTarget = run.targets.firstOrNull(),
                message = reason,
            )
        } else {
            status.copy(
                phase = DownloadLearningStatus.Phase.FAILED,
                completedItems = run.completedBefore,
                totalItems = run.targets.size,
                failedIndex = run.index,
                message = reason + " Return to the image listing if needed, then retry, skip, or cancel this item.",
            )
        }
    }

    private fun finishAutomationRun(run: AutomationRun) {
        if (automationRun !== run) return
        clearAutomationRun(run)
        val status = _downloadLearning.value
        _downloadLearning.value = if (run.calibration) {
            status.copy(
                phase = DownloadLearningStatus.Phase.READY,
                calibrationTarget = null,
                targetedElement = null,
                selectedImages = emptyList(),
                completedItems = 0,
                totalItems = 0,
                failedIndex = null,
                message = "Third image validated. Select images for a batch.",
            )
        } else {
            status.copy(
                phase = DownloadLearningStatus.Phase.COMPLETE,
                completedItems = run.completedBefore,
                totalItems = run.targets.size,
                failedIndex = null,
                message = "Batch complete: " + run.completedBefore + " images downloaded.",
            )
        }
    }

    private fun armLearningTimeout(captureId: String) {
        learningTimeout?.let(main::removeCallbacks)
        val timeout = Runnable {
            if (learningCaptureId == captureId) cancelDownloadLearning("Downloader learning timed out and was discarded.")
        }
        learningTimeout = timeout
        main.postDelayed(timeout, 5 * 60_000L)
    }

    override fun beginDownloadLearning(): Boolean {
        val provider = current ?: return false
        if (!authorized || !Providers.onProviderHost(provider, url) || automationPort == null || learningCaptureId != null) return false
        val id = java.util.UUID.randomUUID().toString()
        learningCaptureId = id
        learningSequence = 0
        learningSamples.clear()
        learningObservations.clear()
        learningAwaitingReturn = false
        learningReturnRequested = false
        learningReturnCandidate = null
        learningDownloadCandidate = null
        learningDownloadCandidateAtNanos = null
        armLearningTimeout(id)
        _downloadLearning.value = DownloadLearningStatus(DownloadLearningStatus.Phase.CAPTURING_FIRST, 0, "Start on the image listing. Select and download one image using the site's own controls, then return to the listing. Repeat with a different image.")
        automationPort?.postMessage(JSONObject().put("command", "capture-start").put("captureId", id))
        return true
    }

    override fun cancelDownloadLearning() = cancelDownloadLearning("Learning cancelled.")

    private fun cancelDownloadLearning(reason: String) {
        val id = learningCaptureId
        val run = automationRun
        if (id == null && run == null && _downloadLearning.value.phase == DownloadLearningStatus.Phase.IDLE) return
        learningCaptureId = null
        learningTimeout?.let(main::removeCallbacks)
        learningTimeout = null
        learningAwaitingReturn = false
        learningReturnRequested = false
        learningReturnCandidate = null
        learningDownloadCandidate = null
        learningDownloadCandidateAtNanos = null
        learningObservations.clear()
        learningSamples.clear()
        targetReply?.invoke(null)
        targetReply = null
        targetRequestId = null
        if (id != null) runCatching {
            automationPort?.postMessage(JSONObject().put("command", "capture-stop").put("captureId", id))
        }
        run?.let(::clearAutomationRun)
        _downloadLearning.value = DownloadLearningStatus(DownloadLearningStatus.Phase.FAILED, 0, reason)
    }

    private fun recordDownloadCompleted() {
        val run = automationRun
        if (run != null) {
            if (run.awaitingDownload) onNativeDownloadForRun(run)
            else failAutomationRun(run, "An unexpected native download occurred outside the learned download step.")
            return
        }
        if (learningCaptureId == null) return
        if (learningAwaitingReturn) {
            cancelDownloadLearning("A second native download occurred before returning to the image listing.")
            return
        }
        if (learningDownloadCandidate == null ||
            !DownloadAutomationPolicy.withinWindow(learningDownloadCandidateAtNanos, System.nanoTime(), 25_000_000_000L)
        ) {
            cancelDownloadLearning("The native image download was not tied to a recent site control activation.")
            return
        }
        learningObservations += WorkflowObservation(ObservationKind.DOWNLOAD_COMPLETED)
        learningAwaitingReturn = true
        learningReturnRequested = false
        learningReturnCandidate = null
        learningDownloadCandidate = null
        learningDownloadCandidateAtNanos = null
    }

    private fun recordLearningBack(returnTarget: SemanticTarget? = null) {
        if (learningCaptureId == null || !learningAwaitingReturn) return
        if (returnTarget != null && learningObservations.lastOrNull()?.let {
                it.kind == ObservationKind.ACTIVATE && it.target == returnTarget
            } == true
        ) {
            learningObservations[learningObservations.lastIndex] = WorkflowObservation(ObservationKind.BACK, returnTarget)
        } else {
            learningObservations += WorkflowObservation(ObservationKind.BACK, returnTarget)
        }
        val providerOrigin = originOf(url) ?: return cancelDownloadLearning("The provider origin changed during learning.")
        learningSamples += DownloadSample(providerOrigin, learningObservations.toList(), completed = true)
        learningObservations.clear()
        learningAwaitingReturn = false
        learningReturnRequested = false
        learningReturnCandidate = null
        learningDownloadCandidate = null
        learningDownloadCandidateAtNanos = null
        if (learningSamples.size == 1) {
            val nextCaptureId = java.util.UUID.randomUUID().toString()
            learningCaptureId = nextCaptureId
            learningSequence = 0
            armLearningTimeout(nextCaptureId)
            _downloadLearning.value = DownloadLearningStatus(DownloadLearningStatus.Phase.CAPTURING_SECOND, 1, "First download captured. Select and download a different image, then return to the image list.")
            automationPort?.postMessage(JSONObject().put("command", "capture-start").put("captureId", nextCaptureId))
            return
        }
        val id = learningCaptureId
        learningCaptureId = null
        learningTimeout?.let(main::removeCallbacks)
        learningTimeout = null
        runCatching { automationPort?.postMessage(JSONObject().put("command", "capture-stop").put("captureId", id)) }
        when (val inferred = DownloadWorkflowInference.infer(learningSamples[0], learningSamples[1])) {
            is WorkflowInference.Success -> _downloadLearning.value = DownloadLearningStatus(
                DownloadLearningStatus.Phase.CALIBRATING, 2,
                "Drop the Orb onto a third image, then validate the learned workflow.", inferred.workflow,
            )
            is WorkflowInference.Rejected -> _downloadLearning.value = DownloadLearningStatus(DownloadLearningStatus.Phase.FAILED, 2, inferred.reason)
        }
        learningSamples.clear()
    }

    // ---- delegates ----

    private fun allowLoad(uri: String): Boolean = Providers.navigable(uri) || uri == "about:blank" || uri.startsWith("blob:https://")

    private fun navigation(isMain: Boolean): GeckoSession.NavigationDelegate = object : GeckoSession.NavigationDelegate {
        /** Offline, DNS or TLS failure: there is no page to use, so offer Retry. */
        override fun onLoadError(s: GeckoSession, uri: String?, error: WebRequestError): GeckoResult<String>? {
            if (isMain && s === session && (uri == null || Providers.navigable(uri))) blank()
            return null
        }

        override fun onLoadRequest(s: GeckoSession, request: GeckoSession.NavigationDelegate.LoadRequest): GeckoResult<AllowOrDeny>? {
            if (allowLoad(request.uri)) return GeckoResult.fromValue(AllowOrDeny.ALLOW)
            // A plain-http hop in a redirect chain is retried as https; anything else is refused.
            Providers.httpsUpgrade(request.uri)?.let { up -> main.post { s.loadUri(up) } }
            return GeckoResult.fromValue(AllowOrDeny.DENY)
        }

        override fun onNewSession(s: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
            // window.open (OAuth and SSO sign-in): one pop-up at a time, hosted above the page.
            closePopup()
            val child = GeckoSession(settings())
            child.setNavigationDelegate(navigation(false))
            child.setContentDelegate(content(false))
            child.setPromptDelegate(prompts())
            popupSession = child
            main.post { showPopup(child, 0) }
            return GeckoResult.fromValue(child)
        }

        override fun onLocationChange(s: GeckoSession, newUrl: String?, perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>, hasUserGesture: Boolean) {
            if (isMain && s === session) {
                url = newUrl
                val provider = current
                val nextOrigin = originOf(newUrl)
                val learningStatus = _downloadLearning.value
                val workflowActive = learningStatus.phase != DownloadLearningStatus.Phase.IDLE &&
                    (learningStatus.workflow != null || learningStatus.phase != DownloadLearningStatus.Phase.FAILED)
                if ((learningCaptureId != null || automationRun != null || workflowActive) &&
                    (provider == null || !Providers.onProviderHost(provider, newUrl) || nextOrigin != automationOrigin)
                ) cancelDownloadLearning("The page left the learned provider origin.")
                if (targetRequestId != null &&
                    (provider == null || !Providers.onProviderHost(provider, newUrl) || nextOrigin != automationOrigin)
                ) {
                    targetReply?.invoke(null)
                    targetReply = null
                    targetRequestId = null
                }
            }
        }

        override fun onCanGoBack(s: GeckoSession, can: Boolean) { if (isMain && s === session) canBack = can }
    }

    /** Gecko opens the session it was handed once the result lands; attach the view only after, never open it here. */
    private fun showPopup(child: GeckoSession, tries: Int) {
        if (popupSession !== child) return
        if (child.isOpen) { _popup.value = GeckoView(context).also { it.setSession(child) }; return }
        if (tries < 40) main.postDelayed({ showPopup(child, tries + 1) }, 50) else closePopup()
    }

    private fun progress(): GeckoSession.ProgressDelegate = object : GeckoSession.ProgressDelegate {
        override fun onPageStart(s: GeckoSession, pageUrl: String) { if (s === session) { finishImage(null); scheduleBlankCheck() } }

        override fun onPageStop(s: GeckoSession, success: Boolean) {
            if (s !== session) return
            val p = current ?: return
            val at = url
            if (!Providers.navigable(at)) return
            if (!success) { if (Providers.onProviderHost(p, at)) blank(); return }
            if (at != null) _iconLoads.value = PageIconLoad(at, ++iconLoadSequence)
            if (!readySent) {
                if (leftSite && !Providers.onProviderHost(p, at)) return
                readySent = true; leftSite = false
                emit(WorkspaceEvent.Ready(p.id, true))
            } else if (authorized && !Providers.onProviderHost(p, at)) {
                authorized = false; readySent = false; leftSite = true
                emit(WorkspaceEvent.Left)
            }
        }
    }

    private fun content(isMain: Boolean): GeckoSession.ContentDelegate = object : GeckoSession.ContentDelegate {
        override fun onCloseRequest(s: GeckoSession) { if (!isMain) closePopup() }
        override fun onCrash(s: GeckoSession) { if (isMain && s === session) blank() else if (s === popupSession) closePopup() }
        override fun onKill(s: GeckoSession) { onCrash(s) }
        override fun onExternalResponse(s: GeckoSession, response: WebResponse) {
            if (isMain && s === session) saveDownload(response)
        }
    }

    private fun prompts(): GeckoSession.PromptDelegate = object : GeckoSession.PromptDelegate {
        override fun onFilePrompt(s: GeckoSession, prompt: GeckoSession.PromptDelegate.FilePrompt): GeckoResult<GeckoSession.PromptDelegate.PromptResponse>? {
            val registry = (context as? ComponentActivity)?.activityResultRegistry ?: return GeckoResult.fromValue(prompt.dismiss())
            val result = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
            val intent = Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, prompt.type == GeckoSession.PromptDelegate.FilePrompt.Type.MULTIPLE)
            prompt.mimeTypes?.takeIf { it.isNotEmpty() }?.let { intent.putExtra(Intent.EXTRA_MIME_TYPES, it) }
            lateinit var launcher: ActivityResultLauncher<Intent>
            launcher = registry.register("gecko-file-${System.nanoTime()}", ActivityResultContracts.StartActivityForResult()) { r ->
                val data = r.data
                val uris = ArrayList<Uri>()
                data?.data?.let(uris::add)
                data?.clipData?.let { clip -> for (i in 0 until clip.itemCount) clip.getItemAt(i).uri?.let(uris::add) }
                result.complete(if (r.resultCode != android.app.Activity.RESULT_OK || uris.isEmpty()) prompt.dismiss() else prompt.confirm(context, uris.toTypedArray()))
                launcher.unregister()
            }
            try { launcher.launch(intent) } catch (_: ActivityNotFoundException) { result.complete(prompt.dismiss()); launcher.unregister() }
            return result
        }
    }

    // ---- downloads ----

    /** Only an image, only https, only while unlocked; the stream is already authenticated, so it is copied, not re-requested. */
    private fun saveDownload(response: WebResponse) {
        val mime = response.headers.entries.firstOrNull { it.key.equals("content-type", true) }?.value?.substringBefore(';')?.trim()
        val disposition = response.headers.entries.firstOrNull { it.key.equals("content-disposition", true) }?.value
        val name = URLUtil.guessFileName(response.uri, disposition, mime)
        val body = response.body
        if (!authorized || !response.uri.startsWith("https://") || !DownloadRules.isImage(mime, name) || body == null) { emit(WorkspaceEvent.DownloadUnavailable); return }
        thread(name = "provider-download") {
            val bytes = runCatching { body.use { ImageSaver.save(context, name, mime, it, preferences.get("android.downloadFolderUri")?.let(Uri::parse)) } }.getOrNull()
            main.post {
                if (bytes == null || bytes <= 0L) emit(WorkspaceEvent.DownloadUnavailable) else {
                    emit(WorkspaceEvent.Download(DownloadRecord("gk-${System.nanoTime()}", name, bytes)))
                    recordDownloadCompleted()
                }
            }
        }
    }

    // ---- blank-page detection ----

    private fun blank() { val p = current ?: return; rebuildOnNextOpen = true; emit(WorkspaceEvent.Blank(p.id)) }

    /**
     * A page that never finishes, or finishes with nothing drawn, is reported blank. Checked after load starts and
     * again after it should have rendered. Read-only: one measurement from the content script, no changes to the page.
     */
    private fun scheduleBlankCheck() {
        val sessionEpoch = epoch
        for (delayMs in listOf(12_000L, 30_000L)) main.postDelayed({
            val p = current ?: return@postDelayed
            if (epoch != sessionEpoch || !Providers.onProviderHost(p, url)) return@postDelayed
            val target = port
            // The content script connects at document_idle: a slow page has no port at 12 s and is not blank yet.
            if (target == null) { if (delayMs >= 30_000L) blank(); return@postDelayed }
            val id = "health-${++requestSeq}"
            healthWaiters[id] = { json -> if (epoch == sessionEpoch && PageHealth.isBlank(json)) blank() }
            target.postMessage(JSONObject().put("id", id).put("kind", "health"))
            main.postDelayed({ healthWaiters.remove(id) }, 10_000)
        }, delayMs)
    }

    // ---- PageHost ----

    private fun rebuild() {
        closePopup()
        val old = session
        val oldView = _views.value as? GeckoView
        port = null
        automationPort = null
        automationSession = null
        automationOrigin = null
        automationProviderId = null
        automationEpoch = -1L
        targetReply?.invoke(null)
        targetReply = null
        targetRequestId = null
        url = null; canBack = false
        cancelDownloadLearning("The browser page was replaced.")
        session = newSession()
        _views.value = GeckoView(context).also { it.setSession(session) }
        oldView?.releaseSession()
        old.close()
    }

    override fun closePopup() {
        val s = popupSession
        popupSession = null
        (_popup.value as? GeckoView)?.releaseSession()
        _popup.value = null
        s?.let { if (it.isOpen) it.close() }
    }

    override fun canGoBack(): Boolean = current != null && canBack
    override fun goBack(): Boolean {
        automationRun?.let { failAutomationRun(it, "Replay paused because you used browser back.") }
        if (!canGoBack()) return false
        if (learningAwaitingReturn) {
            learningReturnRequested = true
            learningReturnCandidate = null
        }
        session.goBack()
        return true
    }
    override fun reload() { session.reload() }
    override fun setDesktopMode(enabled: Boolean): Boolean {
        val provider = current ?: return false
        if (!Providers.onProviderHost(provider, url)) return false
        if (isDesktopMode() == enabled) return true
        val target = url ?: provider.url
        preferences.put(desktopKey(provider.id), enabled.toString())
        authorized = false
        pendingId = null
        composerTarget = null
        epoch++
        cancelDownloadLearning("The browser display mode changed.")
        emit(WorkspaceEvent.Left)
        readySent = false
        leftSite = false
        rebuild()
        session.loadUri(target)
        return true
    }
    override fun currentUrl(): String? = url
    override fun loadUrl(url: String) { if (url.startsWith("https://")) session.loadUri(url) }
    override fun start() {}

    override fun destroy() {
        cancelDownloadLearning("The app left the provider session.")
        closePopup()
        (_views.value as? GeckoView)?.releaseSession()
        session.close()
    }

    // ---- WorkspaceTransport ----

    override fun open(provider: String) {
        val p = Providers.get(provider) ?: return
        cancelDownloadLearning("The provider changed.")
        current = p; readySent = false; leftSite = false; authorized = false; pendingId = null; composerTarget = null; epoch++
        // Session settings (UA and viewport) are selected per provider before its first document loads.
        rebuildOnNextOpen = false
        rebuild()
        if (extensionFailed) installExtension()
        // The content script is injected at page load, so the page waits for the extension to be installed.
        if (extension == null) pendingUrl = p.url else session.loadUri(p.url)
    }

    /** A fresh session on every close: reusing one after about:blank is a suspect for the blank page on reopen. */
    override fun close() { cancelDownloadLearning("The provider was closed."); current = null; authorized = false; pendingId = null; composerTarget = null; readySent = false; pendingUrl = null; epoch++; rebuild() }

    override fun lock() { cancelDownloadLearning("The provider session was locked."); authorized = false; pendingId = null; composerTarget = null; epoch++; finishImage(null) }

    override fun setExpanded(expanded: Boolean) {}

    /** A new selection cannot replace an authorized target or a request in flight. */
    override fun inspectImage(target: ComposerTarget, onResult: (String?) -> Unit) {
        finishImage(null)
        val p = current ?: return onResult(null)
        if (!authorized || pendingId != null || !Providers.onProviderHost(p, url)) return onResult(null)
        val channel = port ?: return onResult(null)
        val id = java.util.UUID.randomUUID().toString()
        val originalEpoch = epoch
        val originalUrl = url
        imageRequest = id
        imageReply = { digest -> onResult(digest.takeIf { authorized && epoch == originalEpoch && url == originalUrl && port === channel }) }
        runCatching { channel.postMessage(JSONObject().put("id", id).put("kind", "image").put("provider", p.id).put("target", JSONObject(target.asJson()))) }.onFailure { finishImage(null) }
        main.postDelayed({ if (imageRequest == id) finishImage(null) }, 3000)
    }

    override fun selectComposerTarget(target: ComposerTarget) {
        if (!authorized && pendingId == null) composerTarget = target.copy(key = null)
    }

    override fun hover(target: ComposerTarget, onResult: (HoverKind) -> Unit) {
        val p = current ?: return onResult(HoverKind.NONE)
        val channel = port ?: return onResult(HoverKind.NONE)
        if (!Providers.onProviderHost(p, url)) return onResult(HoverKind.NONE)
        val id = java.util.UUID.randomUUID().toString()
        hoverReplies[id] = onResult
        main.postDelayed({ hoverReplies.remove(id) }, 3000)
        runCatching { channel.postMessage(JSONObject().put("id", id).put("kind", "hover").put("provider", p.id).put("target", JSONObject(target.asJson()))) }
    }

    override fun retargetComposer(target: ComposerTarget, onResult: (Boolean) -> Unit) {
        val p = current ?: return onResult(false)
        val channel = port ?: return onResult(false)
        if (!authorized || pendingId != null || !Providers.onProviderHost(p, url)) return onResult(false)
        val id = java.util.UUID.randomUUID().toString()
        val originalEpoch = epoch
        retargetRequest = id
        retargetReply = { key ->
            val ok = key.length in 1..4096 && authorized && pendingId == null && epoch == originalEpoch
            if (ok) composerTarget = target.copy(key = key)
            onResult(ok)
        }
        runCatching { channel.postMessage(JSONObject().put("id", id).put("provider", p.id).put("prompt", "").put("submit", false).put("probe", true).put("target", JSONObject(target.copy(key = null).asJson()))) }
        main.postDelayed({ if (retargetRequest == id) finishRetarget("") }, 3000)
    }

    private fun finishRetarget(key: String) {
        val reply = retargetReply
        retargetRequest = null; retargetReply = null
        reply?.invoke(key)
    }

    override fun check(requestId: String, provider: String) = probe(requestId, provider, attempt = 0)

    private fun result(id: String, ok: Boolean, state: String, message: String) { emit(WorkspaceEvent.Result(id, ok, state, message)) }

    /** The composer may still be rendering, or the page's script not yet connected; poll the read-only probe for a few seconds, never longer. */
    private fun probe(requestId: String, id: String, attempt: Int) {
        val selection = composerTarget ?: return result(requestId, false, "stop", "Place the orb inside the empty prompt box and confirm.")
        val p = current
        if (p == null || p.id != id || !Providers.onProviderHost(p, url)) {
            return result(requestId, false, "stop", "The page is not on the selected provider's site.")
        }
        if (pendingId != null && pendingId != requestId) return result(requestId, false, "stop", "A request is already running.")
        val target = port
        if (target == null) {
            if (attempt >= 20) return result(requestId, false, "stop", "The page did not answer the composer check.")
            val sessionEpoch = epoch
            main.postDelayed({ if (epoch == sessionEpoch && current === p) probe(requestId, id, attempt + 1) }, 500)
            return
        }
        pendingId = requestId
        probeAttempt = attempt
        val sessionEpoch = epoch
        main.postDelayed({ if (epoch == sessionEpoch && pendingId == requestId) { pendingId = null; result(requestId, false, "stop", "The page did not answer the composer check.") } }, 15_000)
        target.postMessage(JSONObject().put("id", requestId).put("provider", id).put("prompt", "").put("submit", false).put("probe", true).put("target", JSONObject(selection.asJson())))
    }

    override fun send(requestId: String, provider: String, prompt: String) {
        val selection = composerTarget?.takeIf { it.key != null } ?: return result(requestId, false, "stop", "Place the orb inside the empty prompt box and confirm.")
        val p = current
        if (p == null || p.id != provider || !authorized) return result(requestId, false, "stop", "Open the provider, sign in and confirm before sending.")
        if (!Providers.onProviderHost(p, url)) return result(requestId, false, "stop", "The page is not on the selected provider's site.")
        if (pendingId != null) return result(requestId, false, "stop", "A request is already running.")
        if (prompt.length > ComposerScript.MAX_PROMPT) return result(requestId, false, "stop", "Prompt is too long for the provider (limit ${ComposerScript.MAX_PROMPT} characters).")
        val target = port ?: return result(requestId, false, "stop", "The page is not ready; submission was not attempted.")
        pendingId = requestId
        probeAttempt = -1
        val sessionEpoch = epoch
        main.postDelayed({ if (epoch == sessionEpoch && pendingId == requestId) { pendingId = null; result(requestId, false, "stop", "The page did not answer; submission outcome unknown. Do not retry automatically.") } }, 30_000)
        target.postMessage(JSONObject().put("id", requestId).put("provider", provider).put("prompt", prompt).put("submit", true).put("probe", false).put("target", JSONObject(selection.asJson())))
    }

    /** One message per request from the content script of the main frame of a recognized provider origin. */
    private fun fromPage(message: Any, from: WebExtension.Port) {
        if (from !== port) return
        val data = message as? JSONObject ?: return
        val id = data.optString("id")
        if (id == imageRequest) {
            val digest = data.optString("digest").takeIf { data.optString("state") == "image-hit" && it.matches(Regex("^[0-9a-f]{64}$")) }
            finishImage(digest); return
        }
        hoverReplies.remove(id)?.let { it(HoverKind.of(data.optString("kind"))); return }
        if (id == retargetRequest) {
            finishRetarget(data.optString("targetKey").takeIf { data.optString("state") == "ready" }.orEmpty()); return
        }
        if (data.optString("state") == "health") {
            val h = data.optJSONObject("health") ?: return
            healthWaiters.remove(id)?.invoke("{\"t\":${h.optInt("t")},\"e\":${h.optInt("e")}}")
            return
        }
        val p = current ?: return
        val pending = pendingId ?: return
        if (id != pending) return
        val state = data.optString("state")
        if (state == "waiting" && probeAttempt in 0 until 20) {
            val next = probeAttempt + 1
            val sessionEpoch = epoch
            pendingId = null
            main.postDelayed({ if (epoch == sessionEpoch && current === p) probe(pending, p.id, next) }, 500)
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
