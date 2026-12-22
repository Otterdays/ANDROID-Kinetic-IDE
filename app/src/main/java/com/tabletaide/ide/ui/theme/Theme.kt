package com.tabletaide.ide.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

enum class KineticThemeMode(val id: String, val displayName: String) {
    DARK("dark", "Dark"),
    LIGHT("light", "Light"),
    HIGH_CONTRAST("high_contrast", "High Contrast"),
}

/** Maps every surface role explicitly; unset roles fall back to Material's unrelated purple tints. */
private fun ColorScheme.withPalette(p: KineticPalette): ColorScheme = copy(
    primary = p.primary,
    onPrimary = p.onPrimaryFixed,
    primaryContainer = p.primaryDim,
    onPrimaryContainer = p.onPrimaryFixed,
    secondary = p.secondary,
    onSecondary = p.background,
    secondaryContainer = p.surfaceContainerHighest,
    onSecondaryContainer = p.onSurface,
    tertiary = p.tertiary,
    onTertiary = p.background,
    tertiaryContainer = p.surfaceContainerHighest,
    onTertiaryContainer = p.onSurface,
    error = p.error,
    onError = p.background,
    background = p.background,
    onBackground = p.onSurface,
    surface = p.surface,
    onSurface = p.onSurface,
    surfaceVariant = p.surfaceVariant,
    onSurfaceVariant = p.onSurfaceVariant,
    surfaceTint = Color.Transparent,
    outline = p.outline,
    outlineVariant = p.outlineVariant,
    inverseSurface = p.surfaceContainerHighest,
    inverseOnSurface = p.onSurface,
    inversePrimary = p.primary,
    surfaceBright = p.surfaceBright,
    surfaceDim = p.background,
    surfaceContainerLowest = p.surfaceContainerLowest,
    surfaceContainerLow = p.surfaceContainerLow,
    surfaceContainer = p.surface,
    surfaceContainerHigh = p.surfaceContainerHigh,
    surfaceContainerHighest = p.surfaceContainerHighest,
)

private val DarkPalette = KineticPalette()

@Composable
fun KineticTheme(
    mode: KineticThemeMode = KineticThemeMode.DARK,
    content: @Composable () -> Unit,
) {
    val palette = when (mode) {
        KineticThemeMode.DARK -> DarkPalette
        KineticThemeMode.LIGHT -> LightPalette
        KineticThemeMode.HIGH_CONTRAST -> HighContrastPalette
    }
    val light = mode == KineticThemeMode.LIGHT
    // Written before any child reads it in this composition, so there is no stale first frame.
    if (KineticColors.palette != palette) KineticColors.palette = palette
    MaterialTheme(
        colorScheme = (if (light) lightColorScheme() else darkColorScheme()).withPalette(palette),
        typography = IdeTypography,
        content = content,
    )
}
