package com.hereliesaz.infiniteprompts

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Port of tests/feedback.test.mjs (the grammar-distribution cases live in GrammarTest). */
class FeedbackTest {
    private fun json(text: String) = Json.parseToJsonElement(text)

    @Test fun legacyNegativesMigrateOnceAndInvalidStoredEntriesAreIgnored() {
        assertEquals(listOf(Rating("Old rejection.", -1)), Feedback.loadRatings(null, json("""["Old rejection.","Old rejection.",""]""")))
        assertEquals(emptyList(), Feedback.loadRatings(json("[]"), json("""["Old rejection."]""")))
        assertEquals(listOf(Rating("A", 1)), Feedback.loadRatings(json("""[{"core":" A ","vote":1},{"core":"A","vote":-1},{"core":"B","vote":0},null,{"core":"C","vote":"1"},{"core":5,"vote":1}]""")))
        assertEquals(listOf(Rating("D", -1)), Feedback.loadRatings(json("""[{"core":"D","vote":-1.0}]""")))
    }

    @Test fun storedRatingsAreCappedAtTheMaximum() {
        val rows = (1..Feedback.MAX_RATINGS + 5).joinToString(",", "[", "]") { """{"core":"p$it","vote":1}""" }
        assertEquals(Feedback.MAX_RATINGS, Feedback.loadRatings(json(rows)).size)
    }

    @Test fun oneReversibleVotePerPromptChangingAVoteRemovesItsPreviousEvidence() {
        var ratings = Feedback.rate(emptyList(), "  A premise. ", 1)
        assertEquals(Feedback.Examples(listOf("A premise."), emptyList()), Feedback.examples(ratings))
        ratings = Feedback.rate(ratings, "A premise.", -1)
        assertEquals(Feedback.Examples(emptyList(), listOf("A premise.")), Feedback.examples(ratings))
        ratings = Feedback.rate(ratings, "A premise.", -1)
        assertEquals(emptyList(), ratings)
        assertEquals(emptyList(), Feedback.rate(ratings, "   ", 1))
        assertEquals(emptyList(), Feedback.rate(ratings, "x", 0))
    }

    @Test fun feedbackGeneralizesToUnseenPhrasesAndCancelsConflictingEvidence() {
        val score = Feedback.preferenceScorer(listOf(Rating("Dignity became indispensable.", 1), Rating("Certainty became indispensable.", -1)))
        assertTrue(score("The last occasion on which dignity mattered.") > 0)
        assertTrue(score("The last occasion on which certainty mattered.") < 0)
        assertEquals(0.0, score("Indispensable."))
        assertEquals(0.0, score("Unfamiliarity."))
        assertEquals(0.0, Feedback.preferenceScorer(emptyList())("Dignity."))
    }

    @Test fun selectionExploitsPreferencesButPreservesAnUnbiasedExplorationPath() {
        fun c(core: String) = Candidate(core, "x", core)
        val candidates = listOf(c("The disappearance of certainty."), c("The disappearance of dignity."))
        val liked = listOf(Rating("Dignity became indispensable.", 1))
        assertSame(candidates[1], Feedback.prefer(candidates, liked) { 0.9 })
        assertSame(candidates[0], Feedback.prefer(candidates, liked) { 0.1 })
        // A dislike must steer away from the disliked candidate even when it is the default (first) one.
        val disliked = listOf(Rating("Dignity became indispensable.", -1))
        val dignityFirst = listOf(c("The disappearance of dignity."), c("The disappearance of certainty."))
        assertSame(dignityFirst[1], Feedback.prefer(dignityFirst, disliked) { 0.9 })
        assertSame(candidates[0], Feedback.prefer(candidates, disliked) { 0.9 })
    }
    @Test fun explanationsRoundTripAndChangingOrClearingAVoteRetractsItsOldExplanation() {
        val first = listOf(Rating("A premise.", 1))
        val explained = Feedback.explain(first, "A premise.", "  Specific conceptual tension. ")
        assertEquals(listOf(Rating("A premise.", 1, "Specific conceptual tension.")), explained)
        assertEquals(explained, Feedback.loadRatings(Feedback.toJson(explained)))
        assertEquals(first, Feedback.explain(explained, "A premise.", ""))
        assertEquals(listOf(Rating("A premise.", -1)), Feedback.rate(explained, "A premise.", -1))
        assertEquals(emptyList(), Feedback.clear(explained, "A premise."))
        assertEquals(emptyList(), Feedback.explain(emptyList(), "A premise.", "No vote"))
    }
    @Test fun inverseEditRestoresOrderAndRefusesAChangedCurrentRecord() {
        val before = Feedback.toJson(listOf(Rating("A", 1), Rating("B", -1), Rating("C", 1)))
        val after = Feedback.toJson(listOf(Rating("B", 1), Rating("A", 1)))
        val undo = FeedbackUndo.create(FeedbackUndo.PROMPT, "core", "B", before, after)
        assertEquals(before, FeedbackUndo.apply(undo, "core", after))
        val changed = Feedback.toJson(listOf(Rating("B", -1), Rating("A", 1)))
        assertEquals(null, FeedbackUndo.apply(undo, "core", changed))
    }
}
