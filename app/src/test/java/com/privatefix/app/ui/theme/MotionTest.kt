package com.privatefix.app.ui.theme

import androidx.compose.animation.core.TweenSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Reduced motion must not animate decorative content; normal motion must still
 * take a visible amount of time (item 81).
 */
class MotionTest {

    @Test
    fun reducedMotionDurationIsZero() {
        assertEquals(0, Motion.duration(reducedMotion = true))
        assertEquals(0, Motion.duration(reducedMotion = true, millis = 500))
    }

    @Test
    fun normalMotionDurationIsPositive() {
        assertTrue(Motion.duration(reducedMotion = false) > 0)
        assertEquals(Motion.shortMillis, Motion.duration(reducedMotion = false))
        assertEquals(500, Motion.duration(reducedMotion = false, millis = 500))
    }

    @Test
    fun reducedMotionCrossfadeSpecIsZeroLength() {
        val spec: TweenSpec<Float> = Motion.crossfadeSpec(reducedMotion = true)
        assertEquals(0, spec.durationMillis)
    }

    @Test
    fun normalMotionCrossfadeSpecIsPositive() {
        val spec = Motion.crossfadeSpec(reducedMotion = false)
        assertTrue("crossfade duration ${spec.durationMillis}", spec.durationMillis > 0)
        assertEquals(Motion.mediumMillis, spec.durationMillis)

        val custom = Motion.crossfadeSpec(reducedMotion = false, millis = 333)
        assertEquals(333, custom.durationMillis)
    }

    @Test
    fun reducedMotionCrossfadeBestowsNoDelayOnStateChange() {
        // A zero-duration tween is Compose's contract for "snap to the new state".
        assertEquals(0, Motion.crossfadeSpec(reducedMotion = true, millis = 1_000).durationMillis)
    }
}
