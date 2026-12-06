package com.hereliesaz.infiniteprompts

import kotlin.math.exp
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
        val z = exp(2.0) + exp(1.0) + 1.0
        assertEquals(exp(2.0) / z, counts[0].toDouble() / n, 0.03)
        assertEquals(1.0 / z, counts[2].toDouble() / n, 0.03)
        assertEquals(0, counts[3])
    }

    @Test fun repetitionPenaltyCountsEachTokenOnce() {
        // Once: 10/1.01 = 9.90 beats 9.5. Per occurrence (20x): 10/1.01^20 = 8.19 would lose.
        val logits = floatArrayOf(10f, 9.5f)
        val p = SamplingParams(temperature = 1.0, topK = 1, repetitionPenalty = 1.01)
        assertEquals(0, Sampler.next(logits, List(20) { 0 }, p, { 0.0 }))
    }

    @Test fun topKKeepsTheBestInOrder() {
        val logits = floatArrayOf(0f, 3f, 1f, 5f, 2f)
        assertEquals(3, Sampler.next(logits, emptyList(), SamplingParams(temperature = 1.0, topK = 2, repetitionPenalty = 1.0), { 0.0 }))
        assertEquals(1, Sampler.next(logits, emptyList(), SamplingParams(temperature = 1.0, topK = 2, repetitionPenalty = 1.0), { 0.999999 }))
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
