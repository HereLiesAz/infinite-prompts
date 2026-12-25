package com.hereliesaz.infiniteprompts

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** The one browser a [ProviderSession] drives: a real embedded page, owned by native code. */
interface ProviderPage {
    /** The address the page is on now, or null. */
    val url: String?
    fun load(url: String)
    /** Run [script] in the page's main frame. */
    fun run(script: String)
}

/**
 * The native side of the workspace for hosts whose browser is a plain page object (the desktop embedded browser):
 * HTTPS-host checks, the read-only composer probe, one send with no retry, timeouts, and session invalidation.
 * It is the [WorkspaceTransport] the shared [Workspace] talks to, and it reports back as [WorkspaceEvent]s.
 *
 * Mirrors Android's `ProviderHost` rule for rule; the invariants of AGENTS.md hold here: native authorization
 * comes only from a passing probe, a send happens only for an authorized, on-host page, and nothing is retried.
 * Not thread-safe: call every member from one thread (the UI thread). [scope] must run on that thread.
 */
class ProviderSession(
    private val scope: CoroutineScope,
    private val composer: String,
    private val page: ProviderPage,
    private val events: (WorkspaceEvent) -> Unit,
) : WorkspaceTransport {
    private var current: Providers.Provider? = null
    private var readySent = false
    /** The page left the provider's site while unlocked; only a load back on that site makes it ready again. */
    private var leftSite = false
    @kotlin.concurrent.Volatile private var authorized = false // read by browser download callbacks on other threads
    private var pendingId: String? = null
    private var probeAttempt = 0
    /** Bumped on every open, close and lock; delayed work from an older session is dropped. */
    private var epoch = 0

    /** Safe to read from any thread. */
    val isAuthorized get() = authorized

    // ---- page callbacks (the host forwards what the browser reports) ----

    /** The main frame finished loading [url]. */
    fun onPageFinished(url: String?) {
        val p = current ?: return
        if (!Providers.navigable(url)) return
        if (!readySent) {
            if (leftSite && !Providers.onProviderHost(p, url)) return
            readySent = true; leftSite = false
            events(WorkspaceEvent.Ready(p.id, true))
        } else if (authorized && !Providers.onProviderHost(p, url)) {
            authorized = false; readySent = false; leftSite = true
            events(WorkspaceEvent.Left)
        }
    }

    /** The main frame failed to load, or the renderer died: there is no page to use. */
    fun onPageFailed() {
        val p = current ?: return
        authorized = false
        events(WorkspaceEvent.Blank(p.id))
    }

    /**
     * One message per script run, from the main frame of a recognized provider origin, for the request in flight.
     * [origin] is `https://host`. The page reports its own outcome; it cannot be verified from outside it.
     */
    fun onComposerMessage(message: String, origin: String, isMainFrame: Boolean) {
        val p = current ?: return
        val pending = pendingId ?: return
        if (!isMainFrame || origin !in Providers.allOrigins || origin.removePrefix("https://") !in p.hosts) return
        val data = try { Json.parseToJsonElement(message) as? JsonObject } catch (_: Exception) { null } ?: return
        fun str(key: String) = (data[key] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: ""
        if (str("id") != pending) return
        val state = str("state")
        if (state == "waiting" && probeAttempt in 0 until PROBE_ATTEMPTS) {
            val next = probeAttempt + 1
            val session = epoch
            pendingId = null
            scope.launch { delay(PROBE_INTERVAL_MS); if (epoch == session && current === p) probe(pending, p.id, next) }
            return
        }
        pendingId = null
        val reason = str("reason").take(300)
        when (state) {
            "ready" -> { authorized = true; result(pending, true, state, "Composer verified.") }
            "clicked" -> result(pending, true, state, "Submission click attempted; verify generation in the provider. Not retried.")
            "filled" -> result(pending, false, state, reason.ifEmpty { "Prompt entered but not submitted; submit manually." })
            "waiting" -> result(pending, false, state, "No unique, empty, visible composer found on the page.")
            else -> result(pending, false, state, reason.ifEmpty { "Provider composer is unavailable." })
        }
    }

    // ---- WorkspaceTransport ----

    override fun open(provider: String) {
        val p = Providers.get(provider) ?: return
        current = p; readySent = false; leftSite = false; authorized = false; pendingId = null; epoch++
        page.load(p.url)
    }

    override fun close() { current = null; authorized = false; pendingId = null; readySent = false; epoch++; page.load("about:blank") }

    /** The overlay locked itself (timeout, rejected send, page left): drop native authorization and any request in flight. */
    override fun lock() { authorized = false; pendingId = null; epoch++ }

    override fun setExpanded(expanded: Boolean) {}

    override fun check(requestId: String, provider: String) = probe(requestId, provider, attempt = 0)

    override fun send(requestId: String, provider: String, prompt: String) {
        val p = current
        if (p == null || p.id != provider || !authorized) return result(requestId, false, "stop", "Open the provider, sign in and confirm before sending.")
        if (!Providers.onProviderHost(p, page.url)) return result(requestId, false, "stop", "The page is not on the selected provider's site.")
        if (pendingId != null) return result(requestId, false, "stop", "A request is already running.")
        if (prompt.length > ComposerScript.MAX_PROMPT) return result(requestId, false, "stop", "Prompt is too long for the provider (limit ${ComposerScript.MAX_PROMPT} characters).")
        pendingId = requestId
        probeAttempt = -1
        val session = epoch
        scope.launch {
            delay(SEND_TIMEOUT_MS)
            if (epoch == session && pendingId == requestId) { pendingId = null; result(requestId, false, "stop", "The page did not answer; submission outcome unknown. Do not retry automatically.") }
        }
        page.run(ComposerScript.build(composer, provider, prompt, submit = true, probe = false, id = requestId))
    }

    private fun result(id: String, ok: Boolean, state: String, message: String) = events(WorkspaceEvent.Result(id, ok, state, message))

    /** The composer may still be rendering; poll the read-only probe for a few seconds, never longer. */
    private fun probe(requestId: String, id: String, attempt: Int) {
        val p = current
        if (p == null || p.id != id || !Providers.onProviderHost(p, page.url)) {
            return result(requestId, false, "stop", "The page is not on the selected provider's site.")
        }
        if (pendingId != null && pendingId != requestId) return result(requestId, false, "stop", "A request is already running.")
        pendingId = requestId
        probeAttempt = attempt
        val session = epoch
        scope.launch {
            delay(PROBE_TIMEOUT_MS)
            if (epoch == session && pendingId == requestId) { pendingId = null; result(requestId, false, "stop", "The page did not answer the composer check.") }
        }
        page.run(ComposerScript.build(composer, id, "", submit = false, probe = true, id = requestId))
    }

    companion object {
        const val PROBE_ATTEMPTS = 20
        const val PROBE_INTERVAL_MS = 500L
        const val PROBE_TIMEOUT_MS = 15_000L
        const val SEND_TIMEOUT_MS = 30_000L
    }
}
