package com.privatefix.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/**
 * Shape scale 12 / 16 / 20 dp.
 *
 * small: controls, chips, segmented buttons and inputs.
 * medium: cards, tiles and grouped list surfaces.
 * large: full-width feature panels and sheets.
 */
val PhoneMonitorShapes = Shapes(
    extraSmall = RoundedCornerShape(12.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(20.dp),
)
