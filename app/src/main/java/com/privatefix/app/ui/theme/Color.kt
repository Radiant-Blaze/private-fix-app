package com.privatefix.app.ui.theme

import androidx.compose.ui.graphics.Color

// ---------------------------------------------------------------------------
// Redesign seeds (exact values supplied with the UI/UX brief)
//
// These are seeds, not component colors. The M3 roles below derive readable
// surfaces, containers and foregrounds from them. Keep the seed names in one
// place so documentation, contrast tests and future theme tweaks agree.
// ---------------------------------------------------------------------------

val LightBackgroundSeed = Color(0xFFF8F5EF)
val LightSurfaceSeed = Color(0xFFFFFDF8)
val LightPrimarySeed = Color(0xFF477F7D)
val LightSecondarySeed = Color(0xFF948979)
val LightPrimaryTextSeed = Color(0xFF292D30)
val LightSecondaryTextSeed = Color(0xFF676B69)
val LightWarningSeed = Color(0xFFB77938)
val LightErrorSeed = Color(0xFFBA514B)
val LightSuccessSeed = Color(0xFF4C8269)

val DarkBackgroundSeed = Color(0xFF222831)
val DarkSurfaceSeed = Color(0xFF393E46)
val DarkPrimarySeed = Color(0xFF82B9B3)
val DarkSecondarySeed = Color(0xFF948979)
val DarkPrimaryTextSeed = Color(0xFFF1EADF)
val DarkSecondaryTextSeed = Color(0xFFB7B5AD)
val DarkWarningSeed = Color(0xFFE2B36E)
val DarkErrorSeed = Color(0xFFE58B83)
val DarkSuccessSeed = Color(0xFF91C5A5)

// Legacy names retained so existing components, tests and XML aliases keep
// compiling. Their values now point at the current identity.
val WarmBackground = LightBackgroundSeed
val Ink = LightPrimaryTextSeed
val SecondaryText = LightSecondaryTextSeed

val Charcoal = DarkBackgroundSeed
val Slate = DarkSurfaceSeed
val Taupe = DarkSecondarySeed
val WarmIvory = DarkPrimaryTextSeed
val Ivory = WarmIvory

// Accents used by charts, notification icons and rare highlights.
val Teal = LightPrimarySeed
val Coral = LightErrorSeed
val SoftYellow = LightWarningSeed

// --- Light roles ------------------------------------------------------------

val LightPrimary = Color(0xFF457C7A)
val LightOnPrimary = Color.White
val LightPrimaryContainer = Color(0xFFB7E3DF)
val LightOnPrimaryContainer = Color(0xFF10302E)

// #948979 is a decorative seed. This darker neutral keeps secondary labels
// above 4.5:1 on the light surface.
val LightSecondary = Color(0xFF6E6354)
val LightOnSecondary = Color.White
val LightSecondaryContainer = Color(0xFFEFE3D3)
val LightOnSecondaryContainer = Color(0xFF2C2419)

val LightTertiary = Color(0xFF6E6354)
val LightOnTertiary = Color.White
val LightTertiaryContainer = Color(0xFFEDE2D2)
val LightOnTertiaryContainer = Color(0xFF2C2419)

val LightSurface = LightSurfaceSeed
val LightSurfaceElevated = Color(0xFFFBF8F1)
val LightSurfaceVariant = Color(0xFFEDE7DC)
val LightSurfaceContainerLowest = Color(0xFFFFFFFF)
val LightSurfaceContainerLow = Color(0xFFFBF8F1)
val LightSurfaceContainer = Color(0xFFF5F0E7)
val LightSurfaceContainerHigh = Color(0xFFEFE9DE)
val LightSurfaceContainerHighest = Color(0xFFE9E2D6)
val LightSurfaceDim = Color(0xFFDDD8CE)
val LightSurfaceBright = LightSurfaceSeed
val LightOutline = Color(0xFF7A756B)
val LightOutlineVariant = Color(0xFF948E84)
val LightMutedText = LightSecondaryTextSeed
val LightError = LightErrorSeed
val LightOnError = Color.White
val LightErrorContainer = Color(0xFFFFDAD6)
val LightOnErrorContainer = Color(0xFF410002)

// --- Dark roles -------------------------------------------------------------

val DarkPrimary = DarkPrimarySeed
val DarkOnPrimary = Color(0xFF003735)
val DarkPrimaryContainer = Color(0xFF24504E)
val DarkOnPrimaryContainer = Color(0xFFB7E3DF)

// #948979 is a decorative seed in dark mode too. The lighter neutral is the
// readable secondary role.
val DarkSecondary = DarkSecondaryTextSeed
val DarkOnSecondary = Color(0xFF2E3230)
val DarkSecondaryContainer = Color(0xFF4A4238)
val DarkOnSecondaryContainer = Color(0xFFE8DFD1)

val DarkTertiary = Color(0xFFC9C2B5)
val DarkOnTertiary = Color(0xFF2E3230)
val DarkTertiaryContainer = Color(0xFF453B2D)
val DarkOnTertiaryContainer = Color(0xFFF0E4D4)

val DarkSurface = DarkSurfaceSeed
val DarkSurfaceElevated = Color(0xFF434A53)
val DarkSurfaceVariant = Color(0xFF434A53)
val DarkSurfaceContainerLowest = Color(0xFF171B20)
val DarkSurfaceContainerLow = Color(0xFF20252B)
val DarkSurfaceContainer = Color(0xFF262C33)
val DarkSurfaceContainerHigh = Color(0xFF303740)
val DarkSurfaceContainerHighest = Color(0xFF3A424C)
val DarkSurfaceDim = Color(0xFF171B20)
val DarkSurfaceBright = Color(0xFF4A525C)
val DarkOutline = DarkSecondaryTextSeed
val DarkOutlineVariant = Color(0xFF948E84)
val DarkMutedText = DarkSecondaryTextSeed
val DarkError = Color(0xFFF2A59D)
val DarkOnError = Color(0xFF3B0906)
val DarkErrorContainer = Color(0xFF8C3A35)
val DarkOnErrorContainer = Color(0xFFFFDAD6)

// Semantic status colors. Light values are deliberately deeper than the
// decorative seed so the label text clears 4.5:1 on both light surfaces.
val SuccessDark = DarkSuccessSeed
val WarningDark = DarkWarningSeed
val CriticalDark = DarkError
val SuccessLight = Color(0xFF3E6E56)
val WarningLight = Color(0xFF8A571F)
val CriticalLight = Color(0xFFA94A44)
