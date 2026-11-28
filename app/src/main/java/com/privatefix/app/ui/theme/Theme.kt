package com.privatefix.app.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.privatefix.app.data.models.ThemeMode

@Immutable
data class StatusPalette(
    val success: Color,
    val warning: Color,
    val critical: Color,
)

/**
 * Color plus a distinct glyph and text label. Screens should render the symbol or
 * label next to the color so status is never conveyed by hue alone.
 */
@Immutable
data class StatusTreatment(
    val color: Color,
    val symbol: String,
    val label: String,
)

@Immutable
data class StatusTreatments(
    val success: StatusTreatment,
    val warning: StatusTreatment,
    val critical: StatusTreatment,
    val unavailable: StatusTreatment,
)

val LocalStatusColors = staticCompositionLocalOf {
    StatusPalette(
        success = SuccessDark,
        warning = WarningDark,
        critical = CriticalDark,
    )
}

val LocalStatusTreatments = staticCompositionLocalOf {
    StatusTreatments(
        success = StatusTreatment(SuccessDark, "✓", "Healthy"),
        warning = StatusTreatment(WarningDark, "!", "Warning"),
        critical = StatusTreatment(CriticalDark, "✕", "Critical"),
        unavailable = StatusTreatment(DarkMutedText, "—", "Unavailable"),
    )
}

/** True when the user asked the app to avoid decorative or long animations. */
val LocalReducedMotion = staticCompositionLocalOf { false }

/**
 * True when status must pair its color with a glyph/label. Kept for source
 * compatibility; the shared status components now always pair all three.
 */
val LocalColorBlindSafeStatus = staticCompositionLocalOf { true }

private val DarkStatusColors = StatusPalette(
    success = SuccessDark,
    warning = WarningDark,
    critical = CriticalDark,
)

private val LightStatusColors = StatusPalette(
    success = SuccessLight,
    warning = WarningLight,
    critical = CriticalLight,
)

private val HighContrastDarkStatusColors = StatusPalette(
    success = Color(0xFFB7F7CE),
    warning = Color(0xFFFFD98A),
    critical = Color(0xFFFFB4AB),
)

private val HighContrastLightStatusColors = StatusPalette(
    success = Color(0xFF12452A),
    warning = Color(0xFF4F3000),
    critical = Color(0xFF7A1212),
)

/**
 * Custom fallback scheme. Dynamic color, when enabled, replaces the accent and
 * surface roles on Android 12+; this scheme remains the coherent default and the
 * pre-31 fallback.
 */
private val DarkColorScheme = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = DarkOnPrimary,
    primaryContainer = DarkPrimaryContainer,
    onPrimaryContainer = DarkOnPrimaryContainer,
    inversePrimary = LightPrimary,
    secondary = DarkSecondary,
    onSecondary = DarkOnSecondary,
    secondaryContainer = DarkSecondaryContainer,
    onSecondaryContainer = DarkOnSecondaryContainer,
    tertiary = DarkTertiary,
    onTertiary = DarkOnTertiary,
    tertiaryContainer = DarkTertiaryContainer,
    onTertiaryContainer = DarkOnTertiaryContainer,
    background = DarkBackgroundSeed,
    onBackground = WarmIvory,
    surface = DarkSurface,
    onSurface = WarmIvory,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkMutedText,
    outline = DarkOutline,
    outlineVariant = DarkOutlineVariant,
    error = DarkError,
    onError = DarkOnError,
    errorContainer = DarkErrorContainer,
    onErrorContainer = DarkOnErrorContainer,
    surfaceTint = DarkPrimary,
    inverseSurface = WarmIvory,
    inverseOnSurface = Charcoal,
    scrim = Color.Black,
    surfaceDim = DarkSurfaceDim,
    surfaceBright = DarkSurfaceBright,
    surfaceContainerLowest = DarkSurfaceContainerLowest,
    surfaceContainerLow = DarkSurfaceContainerLow,
    surfaceContainer = DarkSurfaceContainer,
    surfaceContainerHigh = DarkSurfaceContainerHigh,
    surfaceContainerHighest = DarkSurfaceContainerHighest,
)

private val LightColorScheme = lightColorScheme(
    primary = LightPrimary,
    onPrimary = LightOnPrimary,
    primaryContainer = LightPrimaryContainer,
    onPrimaryContainer = LightOnPrimaryContainer,
    inversePrimary = DarkPrimary,
    secondary = LightSecondary,
    onSecondary = LightOnSecondary,
    secondaryContainer = LightSecondaryContainer,
    onSecondaryContainer = LightOnSecondaryContainer,
    tertiary = LightTertiary,
    onTertiary = LightOnTertiary,
    tertiaryContainer = LightTertiaryContainer,
    onTertiaryContainer = LightOnTertiaryContainer,
    background = WarmBackground,
    onBackground = Ink,
    surface = LightSurface,
    onSurface = Ink,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightMutedText,
    outline = LightOutline,
    outlineVariant = LightOutlineVariant,
    error = LightError,
    onError = LightOnError,
    errorContainer = LightErrorContainer,
    onErrorContainer = LightOnErrorContainer,
    surfaceTint = LightPrimary,
    inverseSurface = Ink,
    inverseOnSurface = WarmBackground,
    scrim = Color.Black,
    surfaceDim = LightSurfaceDim,
    surfaceBright = LightSurfaceBright,
    surfaceContainerLowest = LightSurfaceContainerLowest,
    surfaceContainerLow = LightSurfaceContainerLow,
    surfaceContainer = LightSurfaceContainer,
    surfaceContainerHigh = LightSurfaceContainerHigh,
    surfaceContainerHighest = LightSurfaceContainerHighest,
)

/**
 * AMOLED mode only changes surfaces, keeping the accent and status roles intact.
 * Pure black panels let OLED pixels switch off and raise text contrast.
 */
private fun amoledScheme(base: ColorScheme): ColorScheme = base.copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceVariant = Color(0xFF181C21),
    surfaceDim = Color.Black,
    surfaceBright = Color(0xFF313840),
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF070809),
    surfaceContainer = Color(0xFF0D0F12),
    surfaceContainerHigh = Color(0xFF15181C),
    surfaceContainerHighest = Color(0xFF1E2328),
    inverseSurface = Color(0xFFF1EADF),
)

/** Raises text and outline contrast without changing the accent identity. */
private fun highContrastScheme(base: ColorScheme, dark: Boolean): ColorScheme = base.copy(
    onBackground = if (dark) Color.White else Color.Black,
    onSurface = if (dark) Color.White else Color.Black,
    onSurfaceVariant = if (dark) Color(0xFFF4F1EA) else Color(0xFF2C2B28),
    outline = if (dark) Color(0xFFE1DCD2) else Color(0xFF3B3935),
    outlineVariant = if (dark) Color(0xFFB9B3A7) else Color(0xFF645F56),
    surfaceVariant = if (dark) Color(0xFF2F353D) else Color(0xFFEDE7DC),
)

/**
 * App theme. Public signature is intentionally unchanged so MainActivity and
 * previews keep compiling; new behavior is additive (M3 roles, coherent
 * dynamic-color fallback, fixed semantic status colors).
 */
@Composable
fun PhoneMonitorTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    dynamicColor: Boolean = false,
    amoledDark: Boolean = false,
    highContrast: Boolean = false,
    reducedMotion: Boolean = false,
    colorBlindSafeStatus: Boolean = true,
    content: @Composable () -> Unit,
) {
    val useDarkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val context = LocalContext.current
    val dynamic = dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val baseScheme = when {
        dynamic && useDarkTheme -> dynamicDarkColorScheme(context)
        dynamic -> dynamicLightColorScheme(context)
        useDarkTheme -> DarkColorScheme
        else -> LightColorScheme
    }
    val colorScheme = when {
        useDarkTheme && amoledDark && highContrast ->
            highContrastScheme(amoledScheme(baseScheme), dark = true)
        useDarkTheme && amoledDark -> amoledScheme(baseScheme)
        highContrast -> highContrastScheme(baseScheme, dark = useDarkTheme)
        else -> baseScheme
    }

    val statusColors = when {
        useDarkTheme && highContrast -> HighContrastDarkStatusColors
        useDarkTheme -> DarkStatusColors
        highContrast -> HighContrastLightStatusColors
        else -> LightStatusColors
    }
    val treatments = StatusTreatments(
        success = StatusTreatment(statusColors.success, "✓", "Healthy"),
        warning = StatusTreatment(statusColors.warning, "!", "Warning"),
        critical = StatusTreatment(statusColors.critical, "✕", "Critical"),
        unavailable = StatusTreatment(colorScheme.onSurfaceVariant, "—", "Unavailable"),
    )

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !useDarkTheme
                isAppearanceLightNavigationBars = !useDarkTheme
            }
        }
    }

    CompositionLocalProvider(
        LocalStatusColors provides statusColors,
        LocalStatusTreatments provides treatments,
        LocalReducedMotion provides reducedMotion,
        LocalColorBlindSafeStatus provides colorBlindSafeStatus,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = PhoneMonitorTypography,
            shapes = PhoneMonitorShapes,
            content = content,
        )
    }
}
