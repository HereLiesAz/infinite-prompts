package com.hereliesaz.infiniteprompts

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** The prompt panel's behavior, ported from app/app.mjs and its feedback and download UI tests. */
class PromptControllerTest {
    private class MapStore(val map: MutableMap<String, String> = HashMap()) : KeyValueStore {
        override fun get(key: String) = map[key]
        override fun put(key: String, value: String) { map[key] = value }
    }

    private class Fake : WorkspaceTransport {
        val sent = ArrayList<List<String>>()
        val checks = ArrayList<String>()
        override fun open(provider: String) {}
        override fun close() {}
        override fun lock() {}
        override fun check(requestId: String, provider: String) { checks.add(requestId) }
        override fun send(requestId: String, provider: String, prompt: String) { sent.add(listOf(requestId, provider, prompt)) }
        override fun setExpanded(expanded: Boolean) {}
    }

    private fun seeded(start: Long): Rng { var s = start; return { s = (s * 1664525L + 1013904223L) and 0xFFFFFFFFL; s / 4294967296.0 } }

    private class Rig(val test: TestScope, val store: MapStore = MapStore()) {
        val fake = Fake()
        var n = 0
        val c = PromptController(test.backgroundScope, fake, { "r${++n}" }, store, run { var s = 7L; { s = (s * 1664525L + 1013904223L) and 0xFFFFFFFFL; s / 4294967296.0 } })
        suspend fun authorize(provider: String = "flux"): Int {
            c.workspace.open(provider); c.workspace.onEvent(WorkspaceEvent.Ready(provider, true))
            val confirm = test.async { c.workspace.confirm() }
            test.runCurrent()
            c.workspace.onEvent(WorkspaceEvent.Result(fake.checks.last(), true, "ready", "ok"))
            confirm.await()
            return assertNotNull(c.workspace.session())
        }
    }

    @Test fun sendingRequiresAnUnlockedSessionAndNeverFallsBackSilently() = runTest {
        val r = Rig(this)
        r.c.setPremise("A premise.")
        r.c.send(generateNew = false)
        assertTrue(r.c.state.value.status.contains("Sign in"))
        assertEquals(0, r.fake.sent.size)
    }

    @Test fun aPastedBackSuffixIsNeverDoubled() = runTest {
        val r = Rig(this)
        r.authorize("flux")
        r.c.setPremise("A quiet harbor. ${Grammar.SUFFIX} ${Grammar.SUFFIX}")
        assertEquals("A quiet harbor.", r.c.state.value.core)
        r.c.setSuffix("noir")
        r.c.setPremise("A film noir") // the user's own words, not a pasted suffix
        assertEquals("A film noir", r.c.state.value.core)
        r.c.setPremise("A quiet harbor. noir")
        val sending = async { r.c.send(generateNew = false) }
        runCurrent()
        val (id, _, prompt) = r.fake.sent.single()
        assertEquals("A quiet harbor. noir", prompt)
        r.c.workspace.onEvent(WorkspaceEvent.Result(id, true, "clicked", "ok"))
        sending.await()
    }

    @Test fun anEditedSuffixIsSentPersistedAndKeptWithItsDispatch() = runTest {
        val r = Rig(this)
        r.authorize("flux")
        r.c.setPremise("A quiet harbor.")
        r.c.setSuffix("Soft grey light, shallow depth.")
        val sending = async { r.c.send(generateNew = false) }
        runCurrent()
        val (id, _, prompt) = r.fake.sent.single()
        assertEquals("A quiet harbor. Soft grey light, shallow depth.", prompt)
        r.c.workspace.onEvent(WorkspaceEvent.Result(id, true, "clicked", "ok"))
        sending.await()
        val d = r.c.state.value.evidence.dispatches.single()
        assertEquals("Soft grey light, shallow depth.", d.suffix)
        assertEquals("A quiet harbor.", DownloadEvidence.core(d.prompt, d.suffix))
        // Persisted, and a fresh controller on the same store reads it back.
        assertEquals("Soft grey light, shallow depth.", Rig(this, r.store).c.state.value.suffix)
        // A blank box means the fixed suffix again.
        r.c.setSuffix("  ")
        assertEquals(Grammar.SUFFIX, r.c.state.value.activeSuffix)
    }

    @Test fun suffixChipsToggleChunksAndSavedChunksPersist() = runTest {
        val r = Rig(this)
        assertEquals(SuffixChunks.DEFAULTS, r.c.state.value.chunks)
        r.c.toggleChunk("nearly silhouetted")
        assertFalse("nearly silhouetted" in r.c.state.value.activeSuffix)
        r.c.saveChunk("soft grey light")
        r.c.deleteChunk("Monochromatic,")
        val again = Rig(this, r.store).c.state.value
        assertEquals(SuffixChunks.DEFAULTS.drop(1) + "soft grey light", again.chunks)
        assertFalse("nearly silhouetted" in again.suffix)
    }

    @Test fun generateAndSendAppendsTheFixedSuffixOnceAndRecordsTheDispatch() = runTest {
        val r = Rig(this)
        r.authorize("flux")
        val sending = async { r.c.send(generateNew = true) }
        runCurrent()
        val (id, provider, prompt) = r.fake.sent.single()
        assertEquals("flux", provider)
        assertTrue(prompt.endsWith(" " + Grammar.SUFFIX) && prompt.indexOf(Grammar.SUFFIX) == prompt.lastIndexOf(Grammar.SUFFIX))
        assertEquals(r.c.state.value.core + " " + Grammar.SUFFIX, prompt)
        r.c.workspace.onEvent(WorkspaceEvent.Result(id, true, "clicked", "clicked"))
        sending.await()
        assertEquals(listOf(prompt), r.c.state.value.evidence.dispatches.map { it.prompt })
        assertTrue(!r.c.state.value.sending)
        assertTrue(r.store.map.containsKey(DownloadEvidence.KEY))
    }

    @Test fun anEmptyPremiseIsNeverSent() = runTest {
        val r = Rig(this)
        r.authorize("flux")
        r.c.setPremise("   ")
        r.c.send(generateNew = false)
        assertEquals(0, r.fake.sent.size)
        assertTrue(r.c.state.value.status.contains("premise"))
    }

    @Test fun votesAreReversibleIndependentOfFavoritesAndPersisted() = runTest {
        val r = Rig(this)
        r.c.setPremise(" Dignity became indispensable. ")
        r.c.vote(1)
        assertEquals(1, r.c.state.value.vote)
        r.c.toggleFavorite()
        assertTrue(r.c.state.value.favorited && r.c.state.value.vote == 1)
        r.c.vote(1)
        assertNull(r.c.state.value.vote)
        r.c.vote(-1)
        assertEquals(-1, r.c.state.value.vote)
        val again = PromptController(backgroundScope, Fake(), { "x" }, r.store, { 0.5 })
        assertEquals(listOf(Rating("Dignity became indispensable.", -1)), again.state.value.ratings)
        assertEquals(listOf("Dignity became indispensable."), again.state.value.kept)
        assertEquals("Dignity became indispensable. ${Grammar.SUFFIX}", again.exportText())
    }

    @Test fun legacyRejectionsMigrateAndExplicitDislikesOverrideDownloadEvidence() = runTest {
        val store = MapStore(hashMapOf(PromptController.REJECTED_KEY to """["Old rejection."]"""))
        val c = PromptController(backgroundScope, Fake(), { "x" }, store, { 0.5 })
        assertEquals(listOf(Rating("Old rejection.", -1)), c.state.value.ratings)
        val prompt = "Liked by download. ${Grammar.SUFFIX}"
        store.put(DownloadEvidence.KEY, """{"dispatches":[{"id":"d1","provider":"flux","prompt":"$prompt"}],"downloads":[{"id":"x1","filename":"a.png","bytes":5,"attribution":{"id":"d1","provider":"flux","prompt":"$prompt"}}]}""")
        val loaded = PromptController(backgroundScope, Fake(), { "x" }, store, { 0.5 })
        assertEquals(listOf(Rating("Old rejection.", -1), Rating("Liked by download.", 1)), loaded.learningRatings())
        loaded.setPremise("Liked by download."); loaded.vote(-1)
        assertEquals(-1, loaded.learningRatings().first { it.core == "Liked by download." }.vote)
        loaded.attribute("x1", null)
        assertEquals(listOf(Rating("Liked by download.", -1), Rating("Old rejection.", -1)).toSet(), loaded.learningRatings().toSet())
    }

    @Test fun generationAvoidsRecentPremisesAndOnlyRunsForTheLiveSession() = runTest {
        val r = Rig(this)
        assertTrue(!r.c.generate(null))
        val s = r.authorize("flux")
        val seen = HashSet<String>()
        repeat(30) { assertTrue(r.c.generate(s)); assertTrue(seen.add(r.c.state.value.premise), "repeated ${r.c.state.value.premise}") }
        assertTrue(!r.c.generate(s + 1))
    }

    @Test fun unknownFamilyAndProviderAreIgnored() = runTest {
        val r = Rig(this)
        r.c.setFamily("nonsense"); assertEquals("any", r.c.state.value.family)
        r.c.setProvider("evil"); assertEquals("midjourney", r.c.state.value.provider)
        r.c.setProvider("gemini"); assertEquals("gemini", r.c.state.value.provider)
        assertEquals("gemini", PromptController(backgroundScope, Fake(), { "x" }, r.store, { 0.5 }).state.value.provider)
    }

    @Test fun changingProvidersClosesTheWorkspaceAndLocksSending() = runTest {
        val r = Rig(this)
        r.authorize("flux")
        r.c.setPremise("A premise.")
        r.c.setProvider("gemini")
        assertNull(r.c.workspace.session())
        assertNull(r.c.workspace.state.value.provider)
        r.c.send(generateNew = false)
        assertEquals(0, r.fake.sent.size)
        // Re-selecting the provider that is already live keeps the session.
        val again = Rig(this)
        again.authorize("flux")
        again.c.setProvider("flux")
        assertNotNull(again.c.workspace.session())
    }

    @Test fun aStalePanelStatusNeverMasksALaterWorkspaceMessage() = runTest {
        val r = Rig(this)
        r.authorize("flux")
        r.c.setPremise("A premise.")
        r.c.vote(1)
        assertEquals("Liked.", r.c.statusLine())
        r.c.workspace.closeBrowser()
        assertTrue(r.c.statusLine().startsWith("Browser closed"), r.c.statusLine())
    }

    @Test fun lfmModeUsesTheLocalEngineAndNeverFallsBackToTheGrammar() = runTest {
        val r = Rig(this)
        val session = r.authorize("flux")
        r.c.setMode("lfm")
        assertEquals("lfm", r.c.state.value.mode)
        assertEquals("\"lfm\"", r.store.map[PromptController.MODE_KEY])
        // No engine: visible failure, premise untouched, nothing sent.
        r.c.setPremise("kept")
        assertEquals(false, r.c.generateSelected(session))
        assertEquals("kept", r.c.state.value.premise)
        assertTrue(r.c.state.value.status.contains("not installed"))
        // An engine without the concept graph is not enough: the structural modes need both, and say so.
        r.c.engine = InferenceEngine { _, _, _ -> "never reached" }
        assertEquals(false, r.c.generateSelected(session))
        assertEquals("kept", r.c.state.value.premise)
        assertTrue(r.c.state.value.status.contains("graph is not loaded"))
        // The model path itself (gap, feedback, history, failures) is covered by GraphModesTest on the JVM, where the catalog files exist.
    }

    @Test fun modeSurvivesRestartAndRejectsUnknownValues() = runTest {
        val r = Rig(this)
        r.c.setMode("lfm"); r.c.setMode("bogus")
        assertEquals("lfm", Rig(this, r.store).c.state.value.mode)
        for (m in listOf("hybrid", "adaptive", "pattern")) { r.c.setMode(m); assertEquals(m, Rig(this, r.store).c.state.value.mode) }
    }
    @Test fun managingChipsPersistsOrderWithoutEditingThePremiseOrSuffix() = runTest {
        val r = Rig(this)
        r.c.setPremise("Original premise.")
        r.c.setSuffix("User-authored suffix.")
        assertTrue(r.c.saveChunk("new chunk"))
        assertFalse(r.c.saveChunk("new chunk"))
        r.c.moveChunk("new chunk", 0)
        r.c.deleteChunk("nearly silhouetted")
        val again = Rig(this, r.store).c.state.value
        assertEquals(listOf("new chunk", "Monochromatic,", "minimalistic dark dramatic lighting,", "with an emotionally charged composition."), again.chunks)
        assertEquals("User-authored suffix.", again.suffix)
        assertEquals("Original premise.", r.c.state.value.premise)
        assertTrue(r.fake.sent.isEmpty())
    }
    @Test fun historicalFeedbackAndReasonsPersistAndCanBeRetractedWithoutTouchingTheEditor() = runTest {
        val r = Rig(this)
        r.c.setPremise("Current premise.")
        r.c.voteOn("Earlier premise.", 1)
        r.c.explainVote("Earlier premise.", "Specific and unresolved.")
        val again = Rig(this, r.store).c
        assertEquals(listOf(Rating("Earlier premise.", 1, "Specific and unresolved.")), again.learningRatings())
        assertEquals("Current premise.", r.c.state.value.premise)
        again.clearVote("Earlier premise.")
        assertEquals(emptyList(), Rig(this, r.store).c.learningRatings())
        assertTrue(r.fake.sent.isEmpty())
    }

    @Test fun changingSuffixWhileAClickIsInFlightDoesNotRewriteTheDispatch() = runTest {
        val r = Rig(this)
        r.authorize("flux")
        r.c.setPremise("A quiet harbor.")
        r.c.setSuffix("Original suffix.")
        val sending = async { r.c.send(generateNew = false) }
        runCurrent()
        val id = r.fake.sent.single().first()
        r.c.setSuffix("Later suffix.")
        r.c.workspace.onEvent(WorkspaceEvent.Result(id, true, "clicked", "ok"))
        sending.await()
        val dispatch = r.c.state.value.evidence.dispatches.single()
        assertEquals("A quiet harbor. Original suffix.", dispatch.prompt)
        assertEquals("Original suffix.", dispatch.suffix)
    }
    @Test fun undoSurvivesRestartAndRestoresThePreviousVoteAndReason() = runTest {
        val r = Rig(this)
        r.c.voteOn("A premise.", 1)
        r.c.explainVote("A premise.", "The tension works.")
        r.c.voteOn("A premise.", -1)
        val again = Rig(this, r.store).c
        assertTrue(again.state.value.canUndoFeedback)
        again.undoFeedback()
        assertEquals(listOf(Rating("A premise.", 1, "The tension works.")), again.learningRatings())
        assertFalse(Rig(this, r.store).c.state.value.canUndoFeedback)
        again.clearVote("A premise.")
        val third = Rig(this, r.store).c
        assertTrue(third.learningRatings().isEmpty())
        third.undoFeedback()
        assertEquals(listOf(Rating("A premise.", 1, "The tension works.")), third.learningRatings())
    }
    @Test fun photoUndoPreservesNewerDownloadEventsAndRestoresRemovedPhotoFeedback() = runTest {
        val r = Rig(this)
        r.authorize("flux")
        r.c.setPremise("A premise.")
        val sending = async { r.c.send(generateNew = false) }
        runCurrent()
        val dispatchId = r.fake.sent.single().first()
        r.c.workspace.onEvent(WorkspaceEvent.Result(dispatchId, true, "clicked", "ok"))
        sending.await()
        val digest = "c".repeat(64)
        r.c.ratePhoto(digest, dispatchId, -1, "Too literal.")
        r.c.clearPhoto(digest)
        val again = Rig(this, r.store).c
        again.workspace.onEvent(WorkspaceEvent.Download(DownloadRecord("image-2", "second.png", 128)))
        again.undoFeedback()
        assertEquals(listOf(Rating("A premise.", -1)), again.learningRatings())
        assertEquals(listOf("image-2"), again.state.value.evidence.downloads.map { it.id })
        assertEquals(-1, Rig(this, r.store).c.state.value.evidence.photos.single().vote)
        assertEquals("Too literal.", Rig(this, r.store).c.state.value.evidence.photos.single().reason)
    }
}
