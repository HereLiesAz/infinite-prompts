package com.hereliesaz.infiniteprompts

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

/** Port of tests/download-evidence.test.mjs (the CDP observer stays in app/guest-downloads.mjs). */
class DownloadEvidenceTest {
    private fun prompt(core: String) = core + " " + Grammar.SUFFIX

    @Test fun neverInferProvenanceFromLatestDispatchOnePositivePerCoreExplicitVotesPrevail() {
        var state = DownloadEvidenceState()
        state = DownloadEvidence.recordDispatch(state, Dispatch("old", "midjourney", prompt("Old premise.")))
        state = DownloadEvidence.recordDispatch(state, Dispatch("new", "chatgpt", prompt("New premise.")))
        state = DownloadEvidence.recordDownload(state, DownloadRecord("image-1", "first.png", 42))
        state = DownloadEvidence.recordDownload(state, DownloadRecord("image-2", "second.jpg", 55))
        assertEquals(emptyList(), DownloadEvidence.effectiveRatings(emptyList(), state))
        state = DownloadEvidence.attributeDownload(state, "image-1", "old")
        state = DownloadEvidence.attributeDownload(state, "image-2", "old")
        assertEquals(listOf(Rating("Old premise.", 1)), DownloadEvidence.effectiveRatings(emptyList(), state))
        assertEquals(listOf(Rating("Old premise.", -1)), DownloadEvidence.effectiveRatings(listOf(Rating("Old premise.", -1)), state))
        assertSame(state, DownloadEvidence.recordDownload(state, DownloadRecord("image-1", "first.png", 42)))
        val pruned = DownloadEvidence.load(DownloadEvidence.toJson(state.copy(dispatches = emptyList())))
        assertEquals(listOf(Rating("Old premise.", 1)), DownloadEvidence.effectiveRatings(emptyList(), pruned))
        state = DownloadEvidence.attributeDownload(state, "image-1", null)
        state = DownloadEvidence.removeDownload(state, "image-2")
        assertEquals(emptyList(), DownloadEvidence.effectiveRatings(emptyList(), state))
        assertSame(state, DownloadEvidence.attributeDownload(state, "image-1", "missing"))
    }

    @Test fun onlyConfirmedImageDownloadsAndSuffixedDispatchesAreRetained() {
        val empty = DownloadEvidenceState()
        for (bad in listOf(DownloadRecord("a", "file.zip", 3), DownloadRecord("a", "../x.png", 3), DownloadRecord("a", "z.png", 0), DownloadRecord("a b", "z.png", 3))) {
            assertSame(empty, DownloadEvidence.recordDownload(empty, bad))
        }
        assertSame(empty, DownloadEvidence.recordDispatch(empty, Dispatch("d", "midjourney", "no suffix")))
        assertSame(empty, DownloadEvidence.recordDispatch(empty, Dispatch("d", "unknown", prompt("A."))))
        assertSame(empty, DownloadEvidence.recordDispatch(empty, Dispatch("d", "flux", " " + Grammar.SUFFIX)))
    }
    @Test fun photoVotesRequireAttributionDeduplicateAndOverrideDownloadLikesWithoutMultiplyingCoreLabels() {
        val d = Dispatch("d", "midjourney", prompt("A premise."))
        val other = Dispatch("e", "flux", prompt("Another premise."))
        val first = "a".repeat(64)
        val second = "b".repeat(64)
        var state = DownloadEvidenceState(dispatches = listOf(d, other))
        state = DownloadEvidence.recordDownload(state, DownloadRecord("image-1", "first.png", 42))
        state = DownloadEvidence.attributeDownload(state, "image-1", "d")
        assertSame(state, DownloadEvidence.ratePhoto(state, first, "missing", -1))
        assertSame(state, DownloadEvidence.ratePhoto(state, "invalid", "d", 1))
        state = DownloadEvidence.ratePhoto(state, first, "d", -1)
        assertEquals(listOf(Rating("A premise.", -1)), DownloadEvidence.effectiveRatings(emptyList(), state))
        assertSame(state, DownloadEvidence.ratePhoto(state, first, "d", -1))
        state = DownloadEvidence.ratePhoto(state, second, "d", 1)
        assertEquals(emptyList(), DownloadEvidence.effectiveRatings(emptyList(), state))
        val explicit = listOf(Rating("A premise.", 1, "The paradox works."))
        assertEquals(explicit, DownloadEvidence.effectiveRatings(explicit, state))
        state = DownloadEvidence.clearPhoto(state, second)
        val restored = DownloadEvidence.load(DownloadEvidence.toJson(state.copy(dispatches = emptyList())))
        assertEquals(listOf(PhotoRating(first, d, -1)), restored.photos)
        assertEquals(listOf(Rating("A premise.", -1)), DownloadEvidence.effectiveRatings(emptyList(), restored))
        val reversed = DownloadEvidence.ratePhoto(restored, first, "d", 1)
        assertEquals(listOf(Rating("A premise.", 1)), DownloadEvidence.effectiveRatings(emptyList(), reversed))
        assertEquals(listOf(Rating("A premise.", 1)), DownloadEvidence.effectiveRatings(emptyList(), DownloadEvidence.clearPhoto(restored, first)))
        assertEquals(explicit, DownloadEvidence.effectiveRatings(explicit, DownloadEvidence.clearPhoto(restored, first)))
    }
    @Test fun photoReviewTextSurvivesRoundTripAndCanBeCleared() {
        val d = Dispatch("d", "midjourney", prompt("An unfinished thought."))
        val key = "c".repeat(64)
        val initial = DownloadEvidenceState(dispatches = listOf(d))
        val liked = DownloadEvidence.ratePhoto(initial, key, "d", 1, "  Ambiguous, not literal. ")
        assertEquals(listOf(PhotoRating(key, d, 1, "Ambiguous, not literal.")), DownloadEvidence.load(DownloadEvidence.toJson(liked)).photos)
        val revised = DownloadEvidence.ratePhoto(liked, key, "d", -1, "Too explicit.")
        assertEquals(listOf(PhotoRating(key, d, -1, "Too explicit.")), revised.photos)
        assertEquals(emptyList(), DownloadEvidence.clearPhoto(revised, key).photos)
    }
}
