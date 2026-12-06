package com.hereliesaz.infiniteprompts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Fp16Test {
    @Test fun decodesKnownHalfValues() {
        assertEquals(0f, Fp16.toFloat(0x0000), 0f)
        assertEquals(1f, Fp16.toFloat(0x3C00), 0f)
        assertEquals(-2f, Fp16.toFloat(0xC000.toShort()), 0f)
        assertEquals(65504f, Fp16.toFloat(0x7BFF), 0f)
        assertEquals(0.5f, Fp16.toFloat(0x3800), 0f)
        assertEquals(1.5f, Fp16.toFloat(0x3E00), 0f)
        assertEquals(5.9604645e-8f, Fp16.toFloat(0x0001), 1e-12f) // smallest subnormal, 2^-24
        assertTrue(Fp16.toFloat(0x7C00) == Float.POSITIVE_INFINITY)
        assertTrue(Fp16.toFloat(0x7E00).isNaN())
    }
}
