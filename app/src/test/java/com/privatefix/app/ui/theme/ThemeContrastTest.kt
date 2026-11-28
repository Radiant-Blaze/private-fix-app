package com.privatefix.app.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeContrastTest {

    private fun channel(value: Float): Double {
        val c = value.toDouble()
        return if (c <= 0.04045) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
    }

    private fun luminance(color: Color): Double =
        0.2126 * channel(color.red) + 0.7152 * channel(color.green) + 0.0722 * channel(color.blue)

    private fun ratio(a: Color, b: Color): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    @Test
    fun darkTextMeetsAa() {
        listOf(
            DarkSurface to WarmIvory,
            DarkSurface to DarkMutedText,
        ).forEach { (bg, fg) ->
            assertTrue("contrast ${ratio(bg, fg)}", ratio(bg, fg) >= 4.5)
        }
    }

    @Test
    fun darkGraphicalRolesMeetNonTextContrast() {
        listOf(DarkOutline, DarkOutlineVariant, DarkPrimary, Taupe).forEach { fg ->
            assertTrue("contrast ${ratio(DarkSurface, fg)}", ratio(DarkSurface, fg) >= 3.0)
        }
    }

    @Test
    fun lightTextMeetsAa() {
        listOf(
            LightSurface to Ink,
            LightSurface to LightMutedText,
        ).forEach { (bg, fg) ->
            assertTrue("contrast ${ratio(bg, fg)}", ratio(bg, fg) >= 4.5)
        }
    }

    @Test
    fun lightGraphicalRolesMeetNonTextContrast() {
        listOf(LightOutline, LightOutlineVariant, LightPrimary, LightSecondary).forEach { fg ->
            assertTrue("contrast ${ratio(LightSurface, fg)}", ratio(LightSurface, fg) >= 3.0)
        }
    }

    /**
     * AMOLED mode swaps every dark surface for pure black. That is the harshest
     * background the palette is rendered on, so text, status and outline roles are
     * checked against it; the primary content roles are expected to clear AAA.
     */
    @Test
    fun amoledBlackSurfaceKeepsTextAndStatusRolesReadable() {
        val amoledSurface = Color.Black

        listOf(
            WarmIvory,
            DarkMutedText,
            DarkPrimary,
            SuccessDark,
            WarningDark,
            CriticalDark,
        ).forEach { foreground ->
            val contrast = ratio(amoledSurface, foreground)
            assertTrue(
                "AMOLED contrast for $foreground was $contrast",
                contrast >= 7.0,
            )
        }

        listOf(DarkOutline, DarkOutlineVariant).forEach { foreground ->
            val contrast = ratio(amoledSurface, foreground)
            assertTrue("AMOLED outline contrast for $foreground was $contrast", contrast >= 3.0)
        }
    }

    /**
     * High-contrast mode raises on-surface text to pure white (dark) or pure black
     * (light). The shipped primary text roles already have to clear that bar, which
     * this test pins so a palette edit cannot quietly regress the high-contrast target.
     */
    @Test
    fun highContrastTextRolesReachAaaOnTheirThemeSurfaces() {
        listOf(
            DarkSurface to WarmIvory,
            LightSurface to Ink,
        ).forEach { (bg, fg) ->
            val contrast = ratio(bg, fg)
            assertTrue("AAA contrast for $fg on $bg was $contrast", contrast >= 7.0)
        }
    }

    @Test
    fun semanticStatusColorsMeetTextContrastOnBothThemes() {
        listOf(SuccessDark, WarningDark, CriticalDark).forEach { foreground ->
            val contrast = ratio(DarkSurface, foreground)
            assertTrue("dark status contrast for $foreground was $contrast", contrast >= 4.5)
        }
        listOf(SuccessLight, WarningLight, CriticalLight).forEach { foreground ->
            listOf(LightSurface, WarmBackground).forEach { background ->
                val contrast = ratio(background, foreground)
                assertTrue(
                    "light status contrast for $foreground on $background was $contrast",
                    contrast >= 4.5,
                )
            }
        }
    }

    /**
     * Status is always paired with a glyph and a text label in the UI. As an extra
     * guarantee, the semantic hues stay far enough apart under protanopia and
     * deuteranopia that color is still a usable secondary cue instead of collapsing
     * into one tone. Pure Color math, so this runs without a device.
     */
    @Test
    fun statusColorsRemainDistinguishableUnderRedGreenColorBlindness() {
        val palettes = mapOf(
            "dark" to listOf(SuccessDark, WarningDark, CriticalDark),
            "light" to listOf(SuccessLight, WarningLight, CriticalLight),
        )
        val simulations = mapOf(
            "protanopia" to protanopia,
            "deuteranopia" to deuteranopia,
        )

        palettes.forEach { (theme, colors) ->
            simulations.forEach { (simulation, matrix) ->
                for (first in colors.indices) {
                    for (second in first + 1 until colors.size) {
                        val distance = simulatedDeltaE(colors[first], colors[second], matrix)
                        assertTrue(
                            "$theme status $first/$second only ${"%.1f".format(distance)} " +
                                "ΔE apart under $simulation",
                            distance >= 10.0,
                        )
                    }
                }
            }
        }
    }

    // --- Color-vision-deficiency simulation (Viénot 1999, linear sRGB) --------

    private val protanopia = arrayOf(
        doubleArrayOf(0.0, 2.02344, -2.52581),
        doubleArrayOf(0.0, 1.0, 0.0),
        doubleArrayOf(0.0, 0.0, 1.0),
    )

    private val deuteranopia = arrayOf(
        doubleArrayOf(1.0, 0.0, 0.0),
        doubleArrayOf(0.494207, 0.0, 1.24827),
        doubleArrayOf(0.0, 0.0, 1.0),
    )

    private fun simulate(color: Color, matrix: Array<DoubleArray>): DoubleArray {
        val rgb = doubleArrayOf(channel(color.red), channel(color.green), channel(color.blue))
        return DoubleArray(3) { row ->
            matrix[row][0] * rgb[0] + matrix[row][1] * rgb[1] + matrix[row][2] * rgb[2]
        }
    }

    private fun lab(rgb: DoubleArray): DoubleArray {
        val x = 0.4124 * rgb[0] + 0.3576 * rgb[1] + 0.1805 * rgb[2]
        val y = 0.2126 * rgb[0] + 0.7152 * rgb[1] + 0.0722 * rgb[2]
        val z = 0.0193 * rgb[0] + 0.1192 * rgb[1] + 0.9505 * rgb[2]
        fun f(value: Double): Double =
            if (value > 0.008856) Math.cbrt(value) else 7.787 * value + 16.0 / 116.0
        return doubleArrayOf(
            116.0 * f(y) - 16.0,
            500.0 * (f(x / 0.95047) - f(y)),
            200.0 * (f(y) - f(z / 1.08883)),
        )
    }

    private fun simulatedDeltaE(a: Color, b: Color, matrix: Array<DoubleArray>): Double {
        val left = lab(simulate(a, matrix))
        val right = lab(simulate(b, matrix))
        return Math.sqrt(
            (left[0] - right[0]) * (left[0] - right[0]) +
                (left[1] - right[1]) * (left[1] - right[1]) +
                (left[2] - right[2]) * (left[2] - right[2]),
        )
    }
}
