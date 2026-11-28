package com.privatefix.app.ui.theme

import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.tween
import androidx.compose.ui.unit.dp

/**
 * 4 dp spacing scale. Screen padding is 16 dp, sections are separated by 24 dp,
 * and 8/12 dp are used inside a group. Legacy names are retained so existing
 * screens keep compiling while they migrate to the new rhythm.
 */
object Spacing {
    val xxs = 4.dp
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
    val xxl = 32.dp

    val compact = 8.dp
    val group = 12.dp
    val section = 24.dp

    val screenHorizontal = 16.dp
    val screenTop = 16.dp
    val screenBottom = 32.dp
}

/**
 * Corner scale: 12 dp for controls and inline surfaces, 16 dp for cards and
 * grouped surfaces, 20 dp for large feature panels. The old 6/10 dp values were
 * rounded up so no screen mixes five different radii.
 */
object Radii {
    val xs = 12.dp
    val sm = 12.dp
    val md = 16.dp
    val lg = 20.dp
    val xl = 20.dp
    val pill = 50.dp
}

object Sizes {
    val touchTarget = 48.dp
    val icon = 20.dp
    val iconSmall = 16.dp
    val cardBorder = 1.dp
    val metricValueMinHeight = 34.dp
    val statusGlyphSize = 18.dp
    val divider = 1.dp
}

object ChartTokens {
    val height = 140.dp
    val sparklineHeight = 40.dp
    val lineWidth = 2.dp
    val pointRadius = 3.5.dp
    val gridAlpha = 0.55f
    val zeroLineAlpha = 0.55f
}

object Motion {
    const val shortMillis = 150
    const val mediumMillis = 220

    /**
     * Use as an animation duration. Zero tells Compose to snap, so a user who
     * enabled reduced motion in Settings gets no decorative movement.
     */
    fun duration(reducedMotion: Boolean, millis: Int = shortMillis): Int =
        if (reducedMotion) 0 else millis

    /**
     * Standard content-swap spec. Reduced motion produces a zero-length tween,
     * which Compose resolves to an immediate state change instead of a fade.
     */
    fun crossfadeSpec(
        reducedMotion: Boolean,
        millis: Int = mediumMillis,
    ): TweenSpec<Float> = tween(durationMillis = duration(reducedMotion, millis))
}
