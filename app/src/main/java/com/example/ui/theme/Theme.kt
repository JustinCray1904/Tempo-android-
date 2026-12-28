package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.data.model.TempoAccentColor
import com.example.data.model.TempoThemeMode
import com.example.ui.motion.LocalMotionConfig
import com.example.ui.motion.MotionConfig

private fun TempoPalette.toColorScheme(): ColorScheme = if (isLight) {
    lightColorScheme(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = primary,
        secondary = secondary,
        onSecondary = onSecondary,
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = secondary,
        tertiary = primaryHighlight,
        onTertiary = onPrimary,
        background = background,
        onBackground = inkPrimary,
        surface = surface,
        onSurface = inkPrimary,
        surfaceVariant = surfaceRaised,
        onSurfaceVariant = inkSecondary,
        surfaceContainerLowest = background,
        surfaceContainerLow = surface,
        surfaceContainer = surfaceRaised,
        surfaceContainerHigh = surfaceHigh,
        surfaceContainerHighest = border,
        outline = border,
        outlineVariant = borderSubtle,
        error = error,
        errorContainer = errorContainer,
        onError = onPrimary,
        onErrorContainer = error
    )
} else {
    darkColorScheme(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = primaryHighlight,
        secondary = secondary,
        onSecondary = onSecondary,
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = secondary,
        tertiary = primaryHighlight,
        onTertiary = onPrimary,
        background = background,
        onBackground = inkPrimary,
        surface = surface,
        onSurface = inkPrimary,
        surfaceVariant = surfaceRaised,
        onSurfaceVariant = inkSecondary,
        surfaceContainerLowest = background,
        surfaceContainerLow = surface,
        surfaceContainer = surfaceRaised,
        surfaceContainerHigh = surfaceHigh,
        surfaceContainerHighest = border,
        outline = border,
        outlineVariant = borderSubtle,
        error = error,
        errorContainer = errorContainer,
        onError = background,
        onErrorContainer = error
    )
}

private val TempoShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun TempoTheme(
    themeMode: TempoThemeMode = TempoThemeMode.DARK,
    accentColor: TempoAccentColor = TempoAccentColor.AMBER,
    artworkPalette: ArtworkPalette? = null,
    hasCustomBackground: Boolean = false,
    motionConfig: MotionConfig = MotionConfig(),
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val rawPalette = paletteFor(
        mode = themeMode,
        accent = accentColor,
        systemIsDark = systemDark,
        artworkPalette = artworkPalette,
        hasCustomBackground = hasCustomBackground
    )
    val palette = rawPalette
    CompositionLocalProvider(
        LocalTempoPalette provides palette,
        LocalMotionConfig provides motionConfig
    ) {
        MaterialTheme(
            colorScheme = palette.toColorScheme(),
            typography = if (palette.isCleanLight) InterTypography else TempoTypography,
            shapes = TempoShapes,
            content = content
        )
    }
}
