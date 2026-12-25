package com.hereliesaz.infiniteprompts

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** The workspace invariants of the web client's tests/browser-workspace.test.mjs, plus the native transport cases. */
class WorkspaceTest {
    private class Fake : WorkspaceTransport {
        val calls = ArrayList<List<Any>>()
        override fun open(provider: String) { calls.add(listOf("open", provider)) }
        override fun close() { calls.add(listOf("close")) }
        override fun lock() { calls.add(listOf("lock")) }
        override fun check(requestId: String, provider: String) { calls.add(listOf("check", requestId, provider)) }
        override fun send(requestId: String, provider: String, prompt: String) { calls.add(listOf("send", requestId, provider, prompt)) }
        override fun setExpanded(expanded: Boolean) { calls.add(listOf("expanded", expanded)) }
        fun last(name: String) = calls.last { it[0] == name }
        fun count(name: String) = calls.count { it[0] == name }
    }

    private class Harness(scope: CoroutineScope, val test: TestScope) {
        val fake = Fake()
        val dispatches = ArrayList<Dispatch>()
        val downloads = ArrayList<DownloadRecord>()
        private var n = 0
        val ws = Workspace(scope, fake, { "req-${++n}" }, { dispatches.add(it) }, { downloads.add(it) })
        val state get() = ws.state.value
        fun emit(event: WorkspaceEvent) = ws.onEvent(event)
        fun ready(provider: String) = emit(WorkspaceEvent.Ready(provider, true))
        fun result(id: String, ok: Boolean, state: String, message: String? = "m") = emit(WorkspaceEvent.Result(id, ok, state, message))
        fun <T> attempt(block: suspend () -> T): Deferred<Result<T>> = test.async { runCatching { block() } }

        /** Open, report ready, confirm and answer the probe. Returns the session token. */
        suspend fun authorize(provider: String = "chatgpt"): Int {
            ws.open(provider); ready(provider)
            val confirmed = attempt { ws.confirm() }
            test.runCurrent()
            result(fake.last("check")[1] as String, true, "ready")
            confirmed.await().getOrThrow()
            return assertNotNull(ws.session())
        }
    }

    private fun TestScope.harness() = Harness(backgroundScope, this)

    @Test fun initialStateIsLockedWithNothingToConfirmOrClose() = runTest {
        val h = harness()
        assertTrue(!h.state.overlayVisible && !h.state.panelEnabled && !h.state.confirmEnabled && !h.state.closeEnabled)
        assertNull(h.ws.session())
    }

    @Test fun overlayStaysLockedUntilReadyAndAProbePasses() = runTest {
        val h = harness()
        h.ws.open("chatgpt")
        assertEquals(listOf<Any>("open", "chatgpt"), h.fake.last("open"))
        assertTrue(!h.state.overlayVisible && !h.state.confirmEnabled)
        h.ready("chatgpt")
        assertTrue(h.state.confirmEnabled)
        assertNull(h.ws.session(), "ready is not authorization")
        val confirmed = h.attempt { h.ws.confirm() }
        runCurrent()
        assertEquals("chatgpt", h.fake.last("check")[2])
        h.result(h.fake.last("check")[1] as String, true, "ready")
        confirmed.await().getOrThrow()
        assertTrue(h.state.overlayVisible)
        assertNotNull(h.ws.session())
    }

    @Test fun failedProbeKeepsLockedAndAStaleReadyForAnotherProviderIsIgnored() = runTest {
        val h = harness()
        h.ws.open("gemini")
        h.ready("midjourney")
        assertTrue(!h.state.confirmEnabled)
        h.ready("gemini")
        val confirmed = h.attempt { h.ws.confirm() }
        runCurrent()
        h.result(h.fake.last("check")[1] as String, false, "waiting", "No unique, empty, visible composer found on the page.")
        confirmed.await()
        assertTrue(!h.state.overlayVisible)
        assertNull(h.ws.session())
        assertFailsWith<WorkspaceError> { h.ws.send("prompt", h.ws.session()) }
    }

    @Test fun readyWithOkNotExactlyTrueKeepsLockedAndReportsUnavailable() = runTest {
        val h = harness()
        h.ws.open("flux")
        h.emit(WorkspaceEvent.parse("""{"type":"ready","provider":"flux","ok":"true"}""")!!)
        assertTrue(!h.state.confirmEnabled)
        assertTrue(h.state.message.contains("unavailable"))
    }

    @Test fun sendFormatsForTheProviderDispatchesOnceAndNeverRetries() = runTest {
        val h = harness()
        val session = h.authorize()
        val sending = h.attempt { h.ws.send("Premise. Suffix.", session) }
        runCurrent()
        val call = h.fake.last("send")
        assertEquals("chatgpt", call[2]); assertEquals("Generate an image: Premise. Suffix.", call[3])
        assertTrue(assertFailsWith<WorkspaceError> { h.ws.send("second", session) }.message!!.contains("already running"))
        h.result(call[1] as String, true, "clicked")
        sending.await().getOrThrow()
        assertEquals(1, h.fake.count("send"))
        assertEquals(listOf("chatgpt" to "Premise. Suffix."), h.dispatches.map { it.provider to it.prompt })
    }

    @Test fun aRejectedSendLocksTheOverlayAndIsNotRetried() = runTest {
        val h = harness()
        val session = h.authorize("midjourney")
        val sending = h.attempt { h.ws.send("P.", session) }
        runCurrent()
        h.result(h.fake.last("send")[1] as String, false, "stop", "Composer is not empty.")
        assertTrue(sending.await().exceptionOrNull()!!.message!!.contains("not empty"))
        assertTrue(!h.state.overlayVisible)
        assertEquals(1, h.fake.count("send")); assertEquals(0, h.dispatches.size)
    }

    @Test fun onlyClickedCountsAsSentAndNonStringMessagesAreRejected() = runTest {
        val h = harness()
        var session = h.authorize()
        var sending = h.attempt { h.ws.send("P.", session) }
        runCurrent()
        h.result(h.fake.last("send")[1] as String, true, "filled", "filled only")
        assertTrue(sending.await().exceptionOrNull()!!.message!!.contains("not sent"))
        assertTrue(!h.state.overlayVisible)
        session = h.authorize("gemini")
        sending = h.attempt { h.ws.send("P.", session) }
        runCurrent()
        h.result(h.fake.last("send")[1] as String, true, "clicked", null)
        assertTrue(sending.await().exceptionOrNull()!!.message!!.contains("Provider request failed"))
        assertEquals(0, h.dispatches.size)
    }

    @Test fun leavingTheSiteOrClosingInvalidatesTheSessionAndPendingWork() = runTest {
        val h = harness()
        var session = h.authorize()
        h.emit(WorkspaceEvent.Left)
        assertNull(h.ws.session())
        assertTrue(h.fake.count("lock") > 0)
        assertFailsWith<WorkspaceError> { h.ws.send("P.", session) }
        session = h.authorize("flux")
        val sending = h.attempt { h.ws.send("P.", session) }
        runCurrent()
        h.ws.closeBrowser()
        assertTrue(sending.await().exceptionOrNull()!!.message!!.contains("outcome unknown"))
        assertNull(h.ws.session())
        assertEquals(listOf<Any>("close"), h.fake.last("close"))
    }

    @Test fun aRequestTimesOutAfter75sLocksAndIgnoresTheLateResult() = runTest {
        val h = harness()
        val session = h.authorize()
        val sending = h.attempt { h.ws.send("P.", session) }
        runCurrent()
        val id = h.fake.last("send")[1] as String
        advanceTimeBy(74_999); runCurrent()
        assertNotNull(h.ws.session(), "not yet timed out")
        advanceTimeBy(1); runCurrent()
        assertTrue(Regex("timed out.*do not automatically retry", RegexOption.IGNORE_CASE).containsMatchIn(sending.await().exceptionOrNull()!!.message!!))
        assertNull(h.ws.session()); assertTrue(!h.state.overlayVisible)
        h.result(id, true, "clicked", "late")
        assertEquals(0, h.dispatches.size); assertEquals(1, h.fake.count("send"))
    }

    @Test fun aProbeThatTimesOutLocksAndLeavesTheOverlayHidden() = runTest {
        val h = harness()
        h.ws.open("chatgpt"); h.ready("chatgpt")
        val confirmed = h.attempt { h.ws.confirm() }
        advanceTimeBy(75_000); runCurrent()
        confirmed.await()
        assertTrue(!h.state.overlayVisible); assertNull(h.ws.session())
        assertTrue(h.state.message.contains("timed out", ignoreCase = true))
    }

    @Test fun sendValidatesSessionAndPromptAndFormattedLength() = runTest {
        val h = harness()
        assertFailsWith<WorkspaceError> { h.ws.open("evil") }
        val session = h.authorize("gemini")
        assertFailsWith<WorkspaceError> { h.ws.send("x", null) }
        assertFailsWith<WorkspaceError> { h.ws.send("x", session + 1) }
        assertFailsWith<WorkspaceError> { h.ws.send("   ", session) }
        assertTrue(assertFailsWith<WorkspaceError> { h.ws.send("x".repeat(8001), session) }.message!!.contains("Invalid prompt"))
        assertTrue(assertFailsWith<WorkspaceError> { h.ws.send("x".repeat(7990), session) }.message!!.contains("too long"))
        assertEquals(0, h.fake.count("send"))
    }

    @Test fun aSessionCapturedBeforeARelockCannotSendAfterReauthorizing() = runTest {
        val h = harness()
        val old = h.authorize()
        h.emit(WorkspaceEvent.Left)
        h.ready("chatgpt")
        val confirmed = h.attempt { h.ws.confirm() }
        runCurrent()
        h.result(h.fake.last("check")[1] as String, true, "ready")
        confirmed.await()
        assertFailsWith<WorkspaceError> { h.ws.send("P.", old) }
    }

    @Test fun reopeningAnotherProviderClosesTheOldOneAndInvalidatesItsSession() = runTest {
        val h = harness()
        val session = h.authorize("chatgpt")
        h.ws.open("flux")
        assertEquals(listOf<Any>("close"), h.fake.last("close"))
        assertTrue(!h.state.overlayVisible)
        assertFailsWith<WorkspaceError> { h.ws.send("P.", session) }
        assertTrue(assertFailsWith<WorkspaceError> { h.ws.open("gemini") }.message!!.contains("already running"))
    }

    @Test fun panelTogglesOnlyWhileAuthorizedAndLockingReExpandsIt() = runTest {
        val h = harness()
        h.ws.open("chatgpt"); h.ready("chatgpt")
        h.ws.togglePanel()
        assertTrue(h.state.expanded)
        h.ws.closeBrowser()
        h.authorize()
        h.ws.togglePanel()
        assertTrue(!h.state.expanded); assertEquals(listOf<Any>("expanded", false), h.fake.last("expanded"))
        h.emit(WorkspaceEvent.Left)
        assertTrue(h.state.expanded)
    }

    @Test fun onlyValidDownloadsAreForwardedAndMalformedEventsAreIgnored() = runTest {
        val h = harness()
        h.emit(WorkspaceEvent.parse("""{"type":"download","record":{"id":"dm-1","filename":"a.png","bytes":10}}""")!!)
        h.emit(WorkspaceEvent.parse("""{"type":"download","record":{"id":"dm-2","filename":"../a.png","bytes":10}}""")!!)
        h.emit(WorkspaceEvent.parse("""{"type":"download","record":{"id":"dm-3","filename":"a.txt","bytes":10}}""")!!)
        assertEquals(listOf("dm-1"), h.downloads.map { it.id })
        for (bad in listOf("not json", "[]", "5", """{"type":"nope"}""", """{"type":"download"}""", """{"type":"download","record":{"id":"x","filename":"a.png","bytes":"7"}}""")) assertNull(WorkspaceEvent.parse(bad), bad)
        assertEquals(WorkspaceEvent.DownloadUnavailable, WorkspaceEvent.parse("""{"type":"download-unavailable"}"""))
        h.emit(WorkspaceEvent.DownloadUnavailable)
        assertTrue(h.state.message.contains("unavailable"))
    }

    @Test fun blankPageLocksTellsTheUserToRestartAndRetryReopens() = runTest {
        val h = harness()
        h.authorize("chatgpt")
        h.emit(WorkspaceEvent.Blank("chatgpt"))
        assertTrue(h.state.blank && !h.state.ready && !h.state.authorized && !h.state.opening)
        assertEquals(Workspace.BLANK_MESSAGE, h.state.message)
        assertTrue(Workspace.BLANK_MESSAGE.contains("Close the app completely"))
        assertNull(h.ws.session())
        h.ws.open("chatgpt")
        assertTrue(!h.state.blank && h.state.opening)
    }

    @Test fun blankForAnotherProviderIsIgnoredAndParses() = runTest {
        val h = harness()
        h.ws.open("chatgpt")
        h.emit(WorkspaceEvent.Blank("midjourney"))
        assertTrue(!h.state.blank)
        assertEquals(WorkspaceEvent.Blank("chatgpt"), WorkspaceEvent.parse("""{"type":"blank","provider":"chatgpt"}"""))
    }
}
