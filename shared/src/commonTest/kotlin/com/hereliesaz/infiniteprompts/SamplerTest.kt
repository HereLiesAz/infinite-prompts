package com.hereliesaz.infiniteprompts

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SamplerTest {
    private val flat = SamplingParams(temperature = 1.0, topK = 3, repetitionPenalty = 1.0)

    @Test fun onlyTheTopKTokensCanBeDrawn() {
        val logits = floatArrayOf(5f, 4f, 3f, 2f, 1f, 0f)
        var s = 1L
        val rng: Rng = { s = (s * 1664525L + 1013904223L) and 0xFFFFFFFFL; s / 4294967296.0 }
        val drawn = (1..500).map { Sampler.next(logits, emptyList(), flat, rng) }.toSet()
        assertEquals(setOf(0, 1, 2), drawn)
    }

    @Test fun drawFrequenciesFollowSoftmaxOverTheKept() {
        val logits = floatArrayOf(2f, 1f, 0f, -9f)
        var s = 7L
        val rng: Rng = { s = (s * 1664525L + 1013904223L) and 0xFFFFFFFFL; s / 4294967296.0 }
        val n = 6000
        val counts = IntArray(4)
        repeat(n) { counts[Sampler.next(logits, emptyList(), flat, rng)]++ }
        val z = Math.exp(2.0) + Math.exp(1.0) + 1.0
        assertEquals(Math.exp(2.0) / z, counts[0].toDouble() / n, 0.03)
        assertEquals(1.0 / z, counts[2].toDouble() / n, 0.03)
        assertEquals(0, counts[3])
    }

    @Test fun repetitionPenaltyShrinksPositiveAndGrowsNegativeLogits() {
        // Token 0 (positive) and 1 (negative) are repeated; with a strong penalty and k=1 the best remaining token wins.
        val logits = floatArrayOf(2.0f, -1.0f, 1.9f)
        val p = SamplingParams(temperature = 1.0, topK = 1, repetitionPenalty = 2.0)
        assertEquals(2, Sampler.next(logits, listOf(0, 1), p, { 0.0 }))
        assertEquals(0, Sampler.next(logits, listOf(1), p, { 0.0 }))
    }

    @Test fun lowTemperatureAlmostAlwaysPicksTheMaximum() {
        val logits = floatArrayOf(1f, 0.9f)
        val cold = SamplingParams(temperature = 0.005, topK = 2, repetitionPenalty = 1.0)
        assertTrue((0 until 100).all { Sampler.next(logits, emptyList(), cold, { it / 100.0 }) == 0 })
    }
}
