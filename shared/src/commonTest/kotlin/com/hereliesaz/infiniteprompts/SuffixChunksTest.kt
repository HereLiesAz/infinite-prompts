package com.hereliesaz.infiniteprompts

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SuffixChunksTest {
    @Test fun theDefaultChunksJoinToTheStandardSuffix() = assertEquals(Grammar.SUFFIX, SuffixChunks.DEFAULTS.joinToString(" "))

    @Test fun aTapTakesAChunkOutAndAnotherTapPutsItBack() {
        val without = SuffixChunks.toggle(Grammar.SUFFIX, "nearly silhouetted")
        assertEquals("Monochromatic, minimalistic dark dramatic lighting, with an emotionally charged composition.", without)
        assertFalse(SuffixChunks.included(without, "nearly silhouetted"))
        assertTrue(SuffixChunks.included(SuffixChunks.toggle(without, "nearly silhouetted"), "nearly silhouetted"))
    }

    @Test fun savingIgnoresBlankDuplicateAndOversizeAndKeepsTheNewest() {
        val one = SuffixChunks.add(emptyList(), "  soft  grey light ")
        assertEquals(listOf("soft grey light"), one)
        assertEquals(one, SuffixChunks.add(one, "soft grey light"))
        assertEquals(one, SuffixChunks.add(one, "   "))
        assertEquals(one, SuffixChunks.add(one, "x".repeat(SuffixChunks.MAX_LENGTH + 1)))
        var many = emptyList<String>()
        for (i in 1..50) many = SuffixChunks.add(many, "chunk $i")
        assertEquals(SuffixChunks.MAX, many.size)
        assertEquals("chunk 50", many.last())
        assertEquals(emptyList(), SuffixChunks.remove(one, "soft grey light"))
    }
    @Test fun movingAChipUsesItsFinalIndexWithoutDroppingOthers() {
        val saved = listOf("a", "b", "c", "d")
        assertEquals(listOf("b", "c", "d", "a"), SuffixChunks.move(saved, "a", 3))
        assertEquals(listOf("d", "a", "b", "c"), SuffixChunks.move(saved, "d", 0))
        assertEquals(saved, SuffixChunks.move(saved, "b", 1))
        assertEquals(saved, SuffixChunks.move(saved, "missing", 1))
        assertEquals(saved, SuffixChunks.move(saved, "a", 4))
    }
}
