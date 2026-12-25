package com.hereliesaz.infiniteprompts

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class ProviderSessionTest {
    private class FakePage : ProviderPage {
        override var url: String? = null
        val ran = mutableListOf<String>()
        override fun load(url: String) { this.url = url }
        override fun run(script: String) { ran += script }
    }

    private val composer = "export async function fillAndMaybeSubmit(){}\nconst adapters={};"
    private val origin = "https://chatgpt.com"

    private class Rig(scope: TestScope, composer: String) {
        val page = FakePage()
        val events = mutableListOf<WorkspaceEvent>()
        val session = ProviderSession(scope, composer, page) { events += it }
        fun results() = events.filterIsInstance<WorkspaceEvent.Result>()
    }

    private fun TestScope.rig() = Rig(this, composer)

    private fun Rig.signedIn(): String {
        session.open("chatgpt"); session.onPageFinished(page.url)
        session.check("c-1", "chatgpt")
        session.onComposerMessage("""{"id":"c-1","state":"ready"}""", origin, true)
        return "c-1"
    }

    @Test fun openLoadsTheProviderAndReportsReadyOnce() = runTest {
        val r = rig()
        r.session.open("chatgpt")
        assertEquals("https://chatgpt.com/", r.page.url)
        r.session.onPageFinished("https://chatgpt.com/")
        r.session.onPageFinished("https://chatgpt.com/c/1")
        assertEquals(listOf<WorkspaceEvent>(WorkspaceEvent.Ready("chatgpt", true)), r.events)
        assertFalse(r.session.isAuthorized)
    }

    @Test fun anUnknownProviderOpensNothing() = runTest {
        val r = rig()
        r.session.open("evil")
        assertNull(r.page.url)
    }

    @Test fun onlyAPassingProbeAuthorizes() = runTest {
        val r = rig()
        r.session.open("chatgpt"); r.session.onPageFinished(r.page.url)
        r.session.check("c-1", "chatgpt")
        assertEquals(1, r.page.ran.size)
        assertTrue(r.page.ran[0].contains(",false,true)"), "probe never submits")
        r.session.onComposerMessage("""{"id":"c-1","state":"ready"}""", origin, true)
        assertTrue(r.session.isAuthorized)
        assertEquals(WorkspaceEvent.Result("c-1", true, "ready", "Composer verified."), r.results().single())
    }

    @Test fun messagesFromTheWrongOriginFrameOrRequestAreIgnored() = runTest {
        val r = rig()
        r.session.open("chatgpt"); r.session.onPageFinished(r.page.url)
        r.session.check("c-1", "chatgpt")
        r.session.onComposerMessage("""{"id":"c-1","state":"ready"}""", "https://gemini.google.com", true)
        r.session.onComposerMessage("""{"id":"c-1","state":"ready"}""", "https://evil.example", true)
        r.session.onComposerMessage("""{"id":"c-1","state":"ready"}""", origin, false)
        r.session.onComposerMessage("""{"id":"other","state":"ready"}""", origin, true)
        r.session.onComposerMessage("not json", origin, true)
        assertTrue(r.results().isEmpty())
        assertFalse(r.session.isAuthorized)
    }

    @Test fun probeOffTheProviderSiteStops() = runTest {
        val r = rig()
        r.session.open("chatgpt"); r.page.url = "https://accounts.example.com/login"
        r.session.check("c-1", "chatgpt")
        assertTrue(r.page.ran.isEmpty())
        assertFalse(r.results().single().ok)
    }

    @Test fun sendRequiresAuthorizationAndOnHostPage() = runTest {
        val r = rig()
        r.session.open("chatgpt"); r.session.onPageFinished(r.page.url)
        r.session.send("s-1", "chatgpt", "p")
        assertFalse(r.results().single().ok, "not authorized")
        assertTrue(r.page.ran.isEmpty())
        r.signedIn()
        r.page.url = "https://other.example/"
        r.session.send("s-2", "chatgpt", "p")
        assertFalse(r.results().last().ok, "off host")
        assertEquals(0, r.page.ran.size - 1, "only the probe ran")
    }

    @Test fun oneSendRunsOnceAndIsNeverRetried() = runTest {
        val r = rig()
        r.signedIn()
        r.session.send("s-1", "chatgpt", "a prompt")
        assertEquals(2, r.page.ran.size)
        assertTrue(r.page.ran[1].contains(",true,false)"))
        r.session.send("s-2", "chatgpt", "again")
        assertEquals(2, r.page.ran.size, "second send while one is running never reaches the page")
        r.session.onComposerMessage("""{"id":"s-1","state":"clicked"}""", origin, true)
        assertTrue(r.results().last().ok)
        advanceTimeBy(ProviderSession.SEND_TIMEOUT_MS * 2)
        assertEquals(2, r.page.ran.size)
        assertEquals(3, r.results().size, "no timeout report after an answer")
    }

    @Test fun anOversizePromptIsRefused() = runTest {
        val r = rig(); r.signedIn()
        r.session.send("s-1", "chatgpt", "x".repeat(ComposerScript.MAX_PROMPT + 1))
        assertFalse(r.results().last().ok)
        assertEquals(1, r.page.ran.size)
    }

    @Test fun aSilentPageTimesOutWithoutRetry() = runTest {
        val r = rig(); r.signedIn()
        r.session.send("s-1", "chatgpt", "p")
        advanceTimeBy(ProviderSession.SEND_TIMEOUT_MS + 1)
        val last = r.results().last()
        assertFalse(last.ok)
        assertTrue(last.message!!.contains("Do not retry"))
        assertEquals(2, r.page.ran.size)
    }

    @Test fun aWaitingComposerIsReprobedThenGivenUp() = runTest {
        val r = rig()
        r.session.open("chatgpt"); r.session.onPageFinished(r.page.url)
        r.session.check("c-1", "chatgpt")
        repeat(ProviderSession.PROBE_ATTEMPTS) {
            r.session.onComposerMessage("""{"id":"c-1","state":"waiting"}""", origin, true)
            advanceTimeBy(ProviderSession.PROBE_INTERVAL_MS + 1)
        }
        assertEquals(ProviderSession.PROBE_ATTEMPTS + 1, r.page.ran.size)
        r.session.onComposerMessage("""{"id":"c-1","state":"waiting"}""", origin, true)
        assertFalse(r.results().single().ok)
        assertFalse(r.session.isAuthorized)
    }

    @Test fun leavingTheProviderSiteDeauthorizes() = runTest {
        val r = rig(); r.signedIn()
        r.session.onPageFinished("https://login.example.com/")
        assertFalse(r.session.isAuthorized)
        assertEquals(WorkspaceEvent.Left, r.events.last())
    }

    @Test fun lockAndCloseDropAuthorizationAndWorkInFlight() = runTest {
        val r = rig(); r.signedIn()
        r.session.send("s-1", "chatgpt", "p")
        r.session.lock()
        assertFalse(r.session.isAuthorized)
        r.session.onComposerMessage("""{"id":"s-1","state":"clicked"}""", origin, true)
        advanceTimeBy(ProviderSession.SEND_TIMEOUT_MS * 2)
        assertEquals(1, r.results().size, "a late answer and the stale timeout are both dropped")
        r.signedIn()
        r.session.close()
        assertFalse(r.session.isAuthorized)
        assertEquals("about:blank", r.page.url)
    }

    @Test fun aLoadBackOnTheSiteAfterLeavingIsReadyAgain() = runTest {
        val r = rig(); r.signedIn()
        r.session.onPageFinished("https://login.example.com/")
        r.session.lock() // what the workspace does on Left
        r.events.clear()
        r.session.onPageFinished("https://login.example.com/step2")
        assertEquals(emptyList<WorkspaceEvent>(), r.events, "still off the site")
        r.session.onPageFinished("https://chatgpt.com/")
        assertEquals(listOf<WorkspaceEvent>(WorkspaceEvent.Ready("chatgpt", true)), r.events)
        assertFalse(r.session.isAuthorized, "sign-in must be confirmed again")
    }

    @Test fun aFailedPageIsBlankAndDeauthorized() = runTest {
        val r = rig(); r.signedIn()
        r.session.onPageFailed()
        assertFalse(r.session.isAuthorized)
        assertEquals(WorkspaceEvent.Blank("chatgpt"), r.events.last())
    }
}
