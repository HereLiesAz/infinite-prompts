package com.hereliesaz.infiniteprompts

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/** What native code does for the workspace. Destinations are owned by [Providers]; callers name only an id. */
interface WorkspaceTransport {
    fun open(provider: String)
    fun close()
    /** Native drops its authorization and any request in flight. */
    fun lock()
    fun check(requestId: String, provider: String)
    fun send(requestId: String, provider: String, prompt: String)
    fun setExpanded(expanded: Boolean)
}

/** What native code reports back. Results are self-reported by the provider page and cannot be verified from outside it. */
sealed interface WorkspaceEvent {
    data class Ready(val provider: String?, val ok: Boolean) : WorkspaceEvent
    data object Left : WorkspaceEvent
    data class Result(val id: String?, val ok: Boolean, val state: String?, val message: String?) : WorkspaceEvent
    data class Download(val record: DownloadRecord) : WorkspaceEvent
    data object DownloadUnavailable : WorkspaceEvent
    /** The provider page drew nothing, failed to load, or its renderer died: the view needs a fresh start. */
    data class Blank(val provider: String?) : WorkspaceEvent

    companion object {
        /** Parse a native event; malformed or non-object input yields null and changes nothing. */
        fun parse(json: String): WorkspaceEvent? {
            val o = try { Json.parseToJsonElement(json) as? JsonObject } catch (_: Exception) { null } ?: return null
            fun str(key: String) = (o[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
            fun ok() = (o["ok"] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull == true
            return when (str("type")) {
                "ready" -> Ready(str("provider"), ok())
                "left" -> Left
                "blank" -> Blank(str("provider"))
                "result" -> Result(str("id"), ok(), str("state"), str("message"))
                "download-unavailable" -> DownloadUnavailable
                "download" -> {
                    val r = o["record"] as? JsonObject ?: return null
                    val bytes = (r["bytes"] as? JsonPrimitive)?.takeIf { !it.isString }
                    val n = bytes?.longOrNull ?: bytes?.doubleOrNull?.takeIf { it == kotlin.math.floor(it) }?.toLong()
                    val id = (r["id"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                    val name = (r["filename"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                    if (id == null || name == null || n == null) null else Download(DownloadRecord(id, name, n))
                }
                else -> null
            }
        }
    }
}

/** A request failed or its outcome is unknown; never retried automatically. */
class WorkspaceError(message: String) : Exception(message)

data class WorkspaceState(
    val provider: String? = null,
    val ready: Boolean = false,
    val authorized: Boolean = false,
    val opening: Boolean = false,
    val busy: Boolean = false,
    val expanded: Boolean = true,
    /** The provider page is blank or failed; see [Workspace.BLANK_MESSAGE]. Cleared by the next open. */
    val blank: Boolean = false,
    val message: String = "Choose a provider to load the live website.",
) {
    /** The prompt overlay exists only after sign-in is acknowledged and the composer probe passed. */
    val overlayVisible get() = authorized
    val panelEnabled get() = authorized
    val confirmEnabled get() = ready && !authorized && !busy && !opening
    val closeEnabled get() = provider != null || opening
}

/**
 * The one workspace state machine for every client, ported from
 * app/browser-workspace.mjs (same contract; only the transport differs). A visible page, an explicit
 * sign-in acknowledgment and a successful read-only composer probe are required before the overlay unlocks;
 * every send is one user action with no retry; any session change invalidates pending work. Main thread only.
 */
class Workspace(
    private val scope: CoroutineScope,
    private val transport: WorkspaceTransport,
    private val newId: () -> String,
    private val onDispatch: (Dispatch) -> Unit = {},
    private val onDownload: (DownloadRecord) -> Unit = {},
) {
    companion object {
        const val REQUEST_TIMEOUT_MS = 75_000L
        const val MAX_PROMPT = 8000
        /** Shown whenever the provider page is blank. A stuck WebView process is only fully reset by ending the app. */
        const val BLANK_MESSAGE = "The page is blank. Close the app completely, then open it again. Or try Retry."
    }

    private class Pending(val id: String, val deferred: CompletableDeferred<WorkspaceEvent.Result>, val timer: Job)

    private val _state = MutableStateFlow(WorkspaceState())
    val state: StateFlow<WorkspaceState> = _state
    private var epoch = 0
    private var pending: Pending? = null

    private fun update(change: (WorkspaceState) -> WorkspaceState) { _state.value = change(_state.value).copy(busy = pending != null) }
    private fun report(message: String) = update { it.copy(message = message) }

    private fun expand(open: Boolean) { update { it.copy(expanded = open) }; transport.setExpanded(open) }

    private fun lock() { epoch++; update { it.copy(authorized = false) }; transport.lock(); expand(true) }

    private fun reset() {
        epoch++
        update { it.copy(authorized = false, ready = false, opening = false) }
        pending?.let { it.timer.cancel(); it.deferred.completeExceptionally(WorkspaceError("Browser changed; request outcome unknown. Do not retry automatically.")) }
        pending = null
        if (_state.value.provider != null) transport.close()
        update { it.copy(provider = null) }
        expand(true)
    }

    /** Hide or show the prompt panel; only while authorized. */
    fun togglePanel() { if (_state.value.authorized) expand(!_state.value.expanded) }

    fun closeBrowser() { reset(); report("Browser closed. Reopen the provider and sign in to unlock prompts.") }

    fun onEvent(event: WorkspaceEvent) {
        val s = _state.value
        when (event) {
            is WorkspaceEvent.Download -> if (DownloadEvidence.validDownload(event.record)) onDownload(event.record)
            WorkspaceEvent.DownloadUnavailable -> report("Download observation unavailable for this file.")
            is WorkspaceEvent.Ready -> if (s.provider != null && event.provider == s.provider) {
                update { it.copy(ready = event.ok, opening = false) }
                lock()
                report(if (event.ok) "Sign in on the visible website, then select I have signed in." else "Provider page unavailable. Prompt overlay locked.")
            }
            is WorkspaceEvent.Blank -> if (s.provider != null && (event.provider == null || event.provider == s.provider)) {
                update { it.copy(ready = false, opening = false, blank = true) }
                lock()
                report(BLANK_MESSAGE)
            }
            WorkspaceEvent.Left -> if (s.provider != null && (s.authorized || s.ready)) {
                update { it.copy(ready = false) }
                lock()
                report("The provider page left its site. Prompt overlay locked; return to the provider or reopen it.")
            }
            is WorkspaceEvent.Result -> pending?.takeIf { it.id == event.id }?.let { request ->
                pending = null; request.timer.cancel(); update { it }
                if (event.ok && event.message != null) request.deferred.complete(event)
                else request.deferred.completeExceptionally(WorkspaceError(event.message ?: "Provider request failed."))
            }
        }
    }

    fun open(id: String) {
        if (Providers.get(id) == null) throw WorkspaceError("Unknown provider.")
        if (_state.value.opening || pending != null) throw WorkspaceError("Browser request already running.")
        reset()
        update { it.copy(opening = true, provider = id, blank = false) }
        report("Loading ${Providers.get(id)!!.name}…")
        transport.open(id)
    }

    private fun request(check: Boolean, prompt: String = ""): CompletableDeferred<WorkspaceEvent.Result> {
        val s = _state.value
        val provider = s.provider
        if (provider == null || !s.ready || pending != null || s.opening) throw WorkspaceError("Browser is not ready.")
        val id = newId()
        val deferred = CompletableDeferred<WorkspaceEvent.Result>()
        val timer = scope.launch {
            delay(REQUEST_TIMEOUT_MS)
            pending = null
            lock()
            val message = "Provider response timed out. Inspect the browser; do not automatically retry."
            report(message)
            deferred.completeExceptionally(WorkspaceError(message))
        }
        pending = Pending(id, deferred, timer)
        update { it }
        if (check) transport.check(id, provider) else transport.send(id, provider, Providers.prompt(provider, prompt))
        return deferred
    }

    /** The user acknowledges sign-in; native runs the read-only composer probe. */
    suspend fun confirm() {
        val s = _state.value
        if (!s.ready || s.authorized || pending != null || s.opening) return
        val session = epoch
        // Also makes a repeated identical failure a new message.
        report("Checking the composer…")
        try {
            val result = request(check = true).await()
            if (session != epoch) return
            if (result.state != "ready") throw WorkspaceError("Provider composer is unavailable.")
            epoch++
            update { it.copy(authorized = true) }
            report("Login acknowledged; visible composer verified. Generate and send from the overlay.")
        } catch (e: WorkspaceError) {
            if (session == epoch) { lock(); report(e.message.orEmpty()) }
        }
    }

    /** The session token a send must present; null unless the overlay is unlocked. */
    fun session(): Int? { val s = _state.value; return if (s.authorized && s.ready && s.provider != null) epoch else null }

    /** Every dispatch sends, never merely fills. No launch, navigation or queue here. */
    suspend fun send(prompt: String, session: Int?) {
        val s = _state.value
        val provider = s.provider
        if (session == null || session != epoch || !s.authorized || !s.ready || provider == null) throw WorkspaceError("Open the provider, sign in and confirm before sending.")
        if (JsText.isBlank(prompt) || prompt.length > MAX_PROMPT) throw WorkspaceError("Invalid prompt.")
        if (pending != null) throw WorkspaceError("A prompt request is already running.")
        if (Providers.prompt(provider, prompt).length > MAX_PROMPT) throw WorkspaceError("Prompt is too long for this provider.")
        try {
            val result = request(check = false, prompt = prompt).await()
            if (session != epoch) throw WorkspaceError("Browser session changed; submission outcome unknown.")
            if (result.state != "clicked") throw WorkspaceError("Prompt was not sent. Inspect the live provider.")
            onDispatch(Dispatch(result.id.orEmpty(), provider, prompt))
            report(result.message.orEmpty())
        } catch (e: WorkspaceError) {
            if (session == epoch) { lock(); report(e.message.orEmpty()) }
            throw e
        }
    }
}
