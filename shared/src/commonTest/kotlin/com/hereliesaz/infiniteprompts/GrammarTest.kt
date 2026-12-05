package com.hereliesaz.infiniteprompts

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Port of tests/grammar.test.mjs and the grammar cases of tests/feedback.test.mjs. */
class GrammarTest {
    /** The same linear congruential generator the JavaScript tests use, so sequences are comparable. */
    private fun seeded(start: Long): Rng {
        var seed = start
        return { seed = (seed * 1664525L + 1013904223L) and 0xFFFFFFFFL; seed / 4294967296.0 }
    }

    private val literal = "Monochromatic, minimalistic dark dramatic lighting, nearly silhouetted with an emotionally charged composition."
    private val visual = Regex("\\b(?:shape|appearance|personify|depict|silhouette|visual metaphor)\\b", RegexOption.IGNORE_CASE)

    @Test fun exactSuffixAndAllFamiliesProduceCompleteNonvisualPremises() {
        assertEquals(literal, Grammar.SUFFIX)
        for (family in Grammar.families) {
            val rng = seeded(71)
            val unique = HashSet<String>()
            repeat(1000) {
                val r = Grammar.generate(family, rng)
                assertEquals(family, r.family)
                assertEquals("${r.core} $literal", r.prompt)
                assertTrue(Regex("^[A-Z].*\\.$").matches(r.core), r.core)
                assertFalse(r.core.contains('<') || r.core.contains('>') || visual.containsMatchIn(r.core), r.core)
                unique.add(r.core)
            }
            assertTrue(unique.size > 25, "$family insufficient diversity: ${unique.size}")
        }
    }

    @Test fun exclusionListPreventsImmediateRepetitions() {
        val rng = seeded(99)
        val history = ArrayList<String>()
        repeat(500) {
            val core = Grammar.generate(rng = rng, avoid = history).core
            assertFalse(core in history)
            history.add(core)
        }
    }

    @Test fun unknownFamilyFailsClosed() {
        assertEquals("Unknown family", assertFailsWith<IllegalArgumentException> { Grammar.generate("bogus", { 0.0 }) }.message)
    }

    private fun sample(ratings: List<Rating>): Pair<Int, Int> {
        val rng = seeded(71)
        val cores = List(1000) { Grammar.generate("reversal", rng, ratings = ratings).core }
        val dignity = Regex("\\bdignity\\b", RegexOption.IGNORE_CASE)
        return cores.count { dignity.containsMatchIn(it) } to cores.toSet().size
    }

    @Test fun ratingsShiftTheDistributionTowardLikedContentWithoutCollapsingDiversity() {
        val baseline = sample(emptyList())
        val liked = sample(listOf(Rating("Dignity.", 1)))
        val disliked = sample(listOf(Rating("Dignity.", -1)))
        assertTrue(liked.first > baseline.first * 1.5, "baseline=$baseline liked=$liked")
        assertTrue(disliked.first < baseline.first, "baseline=$baseline disliked=$disliked")
        assertTrue(liked.second > 25)
    }

    @Test fun ratedGenerationHonorsExactExclusionsEvenWhenThePoolCannotBeFilled() {
        val liked = listOf(Rating("Dignity.", 1))
        val message = assertFailsWith<IllegalStateException> {
            Grammar.generate("reversal", { 0.0 }, avoid = listOf("How sincerity eventually became a matter of convenience."), ratings = liked)
        }.message
        assertTrue(message!!.contains("fresh premise"))
        val result = Grammar.generate("reversal", { 0.0 }, ratings = liked)
        assertEquals("reversal", result.family)
        assertEquals("How sincerity eventually became a matter of convenience.", result.core)
    }
}
