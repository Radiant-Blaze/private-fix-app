package com.privatefix.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Material-style width classes for the current app window. */
enum class WindowWidthClass { Compact, Medium, Expanded }

@Composable
fun rememberWindowWidthClass(): WindowWidthClass {
    val widthDp = LocalConfiguration.current.screenWidthDp
    return when {
        widthDp < 600 -> WindowWidthClass.Compact
        widthDp < 840 -> WindowWidthClass.Medium
        else -> WindowWidthClass.Expanded
    }
}

/** Content cap so cards and text do not stretch across a whole tablet display. */
fun WindowWidthClass.maxContentWidth(): Dp = when (this) {
    WindowWidthClass.Compact -> Dp.Unspecified
    WindowWidthClass.Medium -> 900.dp
    WindowWidthClass.Expanded -> 1200.dp
}
