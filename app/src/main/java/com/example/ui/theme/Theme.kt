package com.example.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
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
private fun TempoPalette.animated(durationMs: Int): TempoPalette {
    if (durationMs <= 0) return this
    val spec = tween<Color>(durationMillis = durationMs, easing = FastOutSlowInEasing)
    val animBg by animateColorAsState(background, spec, label = "theme_bg")
    val animSurface by animateColorAsState(surface, spec, label = "theme_surface")
    val animRaised by animateColorAsState(surfaceRaised, spec, label = "theme_surface_raised")
    val animHigh by animateColorAsState(surfaceHigh, spec, label = "theme_surface_high")
    val animDarkSurface by animateColorAsState(darkSurface, spec, label = "theme_dark_surface")
    val animPrimary by animateColorAsState(primary, spec, label = "theme_primary")
    val animPrimaryHi by animateColorAsState(primaryHighlight, spec, label = "theme_primary_hi")
    val animPrimaryCont by animateColorAsState(primaryContainer, spec, label = "theme_primary_cont")
    val animSecondary by animateColorAsState(secondary, spec, label = "theme_secondary")
    val animSecondaryCont by animateColorAsState(secondaryContainer, spec, label = "theme_secondary_cont")
    val animInk by animateColorAsState(inkPrimary, spec, label = "theme_ink")
    val animInkSec by animateColorAsState(inkSecondary, spec, label = "theme_ink_sec")
    val animInkMuted by animateColorAsState(inkMuted, spec, label = "theme_ink_muted")
    val animBorder by animateColorAsState(border, spec, label = "theme_border")
    val animBorderSubtle by animateColorAsState(borderSubtle, spec, label = "theme_border_subtle")
    return copy(
        background = animBg,
        surface = animSurface,
        surfaceRaised = animRaised,
        surfaceHigh = animHigh,
        darkSurface = animDarkSurface,
        primary = animPrimary,
        primaryHighlight = animPrimaryHi,
        primaryContainer = animPrimaryCont,
        secondary = animSecondary,
        secondaryContainer = animSecondaryCont,
        inkPrimary = animInk,
        inkSecondary = animInkSec,
        inkMuted = animInkMuted,
        border = animBorder,
        borderSubtle = animBorderSubtle
    )
}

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
    val palette = rawPalette.animated(motionConfig.themeFadeDurationMs)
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
