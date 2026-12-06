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
}
