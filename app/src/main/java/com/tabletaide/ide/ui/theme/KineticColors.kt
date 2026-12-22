package com.tabletaide.ide.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

/**
 * [TRACE: stitch_sample_1/DESIGN.md]
 * Kinetic Syntax tokens. Defaults are the dark palette.
 */
data class KineticPalette(
    val background: Color = Color(0xFF060E20),
    val surface: Color = Color(0xFF0F1930),
    val surfaceContainerLow: Color = Color(0xFF091328),
    val surfaceContainerLowest: Color = Color(0xFF000000),
    val surfaceContainerHigh: Color = Color(0xFF141F38),
    val surfaceContainerHighest: Color = Color(0xFF192540),
    val surfaceBright: Color = Color(0xFF1F2B49),
    val surfaceVariant: Color = Color(0xFF192540),
    val primary: Color = Color(0xFF81ECFF),
    val primaryDim: Color = Color(0xFF00D4EC),
    val onPrimaryFixed: Color = Color(0xFF003840),
    val secondary: Color = Color(0xFFC3F400),
    val tertiary: Color = Color(0xFFAC89FF),
    val onSurface: Color = Color(0xFFDEE5FF),
    val onSurfaceVariant: Color = Color(0xFFA3AAC4),
    val outline: Color = Color(0xFF7F88A1),
    val outlineVariant: Color = Color(0xFF40485D),
    val railAccent: Color = Color(0xFF00FFC2),
    val error: Color = Color(0xFFFF716C),
)

internal val LightPalette = KineticPalette(
    background = Color(0xFFF3F6FA),
    surface = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF3F6FA),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFE8EDF3),
    surfaceContainerHighest = Color(0xFFDCE3EB),
    surfaceBright = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFDCE3EB),
    primary = Color(0xFF006A77),
    primaryDim = Color(0xFF00545F),
    onPrimaryFixed = Color(0xFFFFFFFF),
    secondary = Color(0xFF4B6100),
    tertiary = Color(0xFF6A3FC4),
    onSurface = Color(0xFF101417),
    onSurfaceVariant = Color(0xFF3D4850),
    outline = Color(0xFF5E6A73),
    outlineVariant = Color(0xFFBCC5CB),
    railAccent = Color(0xFF00695A),
    error = Color(0xFFBA1A1A),
)

internal val HighContrastPalette = KineticPalette(
    background = Color(0xFF000000),
    surface = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF000000),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerHigh = Color(0xFF0D1114),
    surfaceContainerHighest = Color(0xFF1C2429),
    surfaceBright = Color(0xFF1C2429),
    surfaceVariant = Color(0xFF1C2429),
    primary = Color(0xFF00F0FF),
    primaryDim = Color(0xFF00C4D1),
    onPrimaryFixed = Color(0xFF000000),
    secondary = Color(0xFFD8FF3D),
    tertiary = Color(0xFFCDBDFF),
    onSurface = Color(0xFFFFFFFF),
    onSurfaceVariant = Color(0xFFE7EEF5),
    outline = Color(0xFFB4C9D9),
    outlineVariant = Color(0xFF7C95A5),
    railAccent = Color(0xFF00FFC2),
    error = Color(0xFFFF8A93),
)

/** The active palette. Reads are snapshot-tracked, so composables update when the theme changes. */
object KineticColors {
    var palette by mutableStateOf(KineticPalette())
        internal set

    val background get() = palette.background
    val surface get() = palette.surface
    val surfaceContainerLow get() = palette.surfaceContainerLow
    val surfaceContainerLowest get() = palette.surfaceContainerLowest
    val surfaceContainerHigh get() = palette.surfaceContainerHigh
    val surfaceContainerHighest get() = palette.surfaceContainerHighest
    val surfaceBright get() = palette.surfaceBright
    val surfaceVariant get() = palette.surfaceVariant
    val primary get() = palette.primary
    val primaryDim get() = palette.primaryDim
    val onPrimaryFixed get() = palette.onPrimaryFixed
    val secondary get() = palette.secondary
    val tertiary get() = palette.tertiary
    val onSurface get() = palette.onSurface
    val onSurfaceVariant get() = palette.onSurfaceVariant
    val outline get() = palette.outline
    val outlineVariant get() = palette.outlineVariant
    val railAccent get() = palette.railAccent
    val error get() = palette.error
}
