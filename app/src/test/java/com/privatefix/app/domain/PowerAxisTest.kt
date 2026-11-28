package com.privatefix.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PowerAxisTest {

    @Test
    fun mixedDataKeepsZeroBetweenSidesWithoutClipping() {
        val (min, max) = PowerAxis.dynamic(listOf(-2.0, 4.0))

        assertTrue(min < -2.0)
        assertTrue(max > 4.0)
        assertTrue(min < 0.0 && max > 0.0)
    }

    @Test
    fun allPositivePutsZeroAtTheBottom() {
        val (min, max) = PowerAxis.dynamic(listOf(0.5, 1.0))

        assertEquals(0.0, min, 1e-9)
        assertTrue(max > 1.0)
    }

    @Test
    fun allNegativePutsZeroAtTheTop() {
        val (min, max) = PowerAxis.dynamic(listOf(-2.0, -0.5))

        assertTrue(min < -2.0)
        assertEquals(0.0, max, 1e-9)
    }

    @Test
    fun emptyOrZeroDataHasFiniteRange() {
        val (min, max) = PowerAxis.dynamic(emptyList())

        assertEquals(-0.1, min, 1e-9)
        assertEquals(0.1, max, 1e-9)
    }
}
