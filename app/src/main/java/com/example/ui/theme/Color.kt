package com.example.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.example.data.model.TempoAccentColor
import com.example.data.model.TempoThemeMode

// Obsidian Studio Dark Base Tokens (True OLED Pitch Black)
val ObsidianVoid = Color(0xFF000000)
val ObsidianSurface = Color(0xFF111116)
val ObsidianSurfaceRaised = Color(0xFF191920)
val ObsidianSurfaceHigh = Color(0xFF22222C)
val ObsidianBorder = Color(0xFF262632)
val ObsidianBorderSubtle = Color(0xFF1A1A22)
val ObsidianGlass = Color(0xF0101014)

// Warm Amber Gold Accent (Tempo Brand default)
val AmberPrimary = Color(0xFFF5A623)
val AmberHighlight = Color(0xFFFFB84D)
val AmberContainer = Color(0xFF2B1E08)
val AmberOnPrimary = Color(0xFF140D02)

// Studio Teal Accent
val StudioTeal = Color(0xFF2DD4BF)
val StudioTealContainer = Color(0xFF0D2B29)

// Text Hierarchy (Dark)
val InkPrimary = Color(0xFFF7F7FA)
val InkSecondary = Color(0xFF9E9EAE)
val InkMuted = Color(0xFF686878)

// Semantic
val TempoError = Color(0xFFF87171)
val TempoErrorContainer = Color(0xFF331517)

@Immutable
data class TempoPalette(
    val mode: TempoThemeMode,
    val accent: TempoAccentColor,
    val background: Color,
    val surface: Color,
    val surfaceRaised: Color,
    val sheetSurface: Color,
    val surfaceHigh: Color,
    val border: Color,
    val borderSubtle: Color,
    val glassBar: Color,
    val primary: Color,
    val primaryHighlight: Color,
    val primaryContainer: Color,
    val onPrimary: Color,
    val secondary: Color,
    val secondaryContainer: Color,
    val onSecondary: Color,
    val inkPrimary: Color,
    val inkSecondary: Color,
    val inkMuted: Color,
    val error: Color,
    val errorContainer: Color,
    val isLight: Boolean,
    val isLiquidGlass: Boolean,
    val usePureNeutralGlass: Boolean = false,
    val isCleanLight: Boolean = false,
    val darkSurface: Color = surfaceRaised,
    val onDarkSurface: Color = inkPrimary,
    val decoration: Color = inkMuted
) {
    fun cardBorderBrush(accentOverride: Color? = null): Brush = when {
        isCleanLight -> Brush.verticalGradient(
            colors = listOf(border, border)
        )
        accentOverride != null -> Brush.linearGradient(
            colors = listOf(
                if (isLiquidGlass) Color.White.copy(alpha = 0.78f) else accentOverride.copy(alpha = 0.65f),
                accentOverride.copy(alpha = if (isLiquidGlass) 0.62f else 0.28f),
                if (isLiquidGlass) Color.White.copy(alpha = 0.44f) else accentOverride.copy(alpha = 0.35f)
            )
        )
        isLiquidGlass -> Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.68f),
                Color.White.copy(alpha = 0.20f),
                Color.White.copy(alpha = 0.14f),
                Color.White.copy(alpha = 0.48f)
            )
        )
        else -> Brush.verticalGradient(
            colors = listOf(border.copy(alpha = 0.78f), border.copy(alpha = 0.52f))
        )
    }

    /**
     * In Liquid Glass mode:
     * - When artwork or custom background is active (`usePureNeutralGlass`), uses 100% pure
     *   neutral/artwork glass translucency with ZERO lavender or purple stops!
     * - Otherwise falls back to airy translucent glass.
     * In Clean Light mode: flat solid white surface with zero glass/blur gradients.
     */
    fun cardSurfaceBrush(accentTint: Color? = null): Brush = when {
        isCleanLight -> Brush.verticalGradient(colors = listOf(surface, surface))
        isLiquidGlass && usePureNeutralGlass && accentTint != null -> Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.22f),
                accentTint.copy(alpha = 0.24f),
                Color.Black.copy(alpha = 0.18f)
            )
        )
        isLiquidGlass && usePureNeutralGlass -> Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.22f),
                Color.White.copy(alpha = 0.10f),
                Color.Black.copy(alpha = 0.16f)
            )
        )
        isLiquidGlass && accentTint != null -> Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.28f),
                accentTint.copy(alpha = 0.22f),
                Color.White.copy(alpha = 0.14f)
            )
        )
        isLiquidGlass -> Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.26f),
                Color.White.copy(alpha = 0.13f),
                Color(0xFFA7A0EC).copy(alpha = 0.18f)
            )
        )
        accentTint != null -> Brush.verticalGradient(
            colors = listOf(
                accentTint.copy(alpha = if (isLight) 0.10f else 0.16f),
                surface
            )
        )
        else -> Brush.verticalGradient(colors = listOf(surface, surface))
    }
}

val DarkTempoPalette = TempoPalette(
    mode = TempoThemeMode.DARK,
    accent = TempoAccentColor.AMBER,
    background = ObsidianVoid,
    surface = ObsidianSurface,
    surfaceRaised = ObsidianSurfaceRaised,
    sheetSurface = Color(0xFF171720),
    surfaceHigh = ObsidianSurfaceHigh,
    border = ObsidianBorder,
    borderSubtle = ObsidianBorderSubtle,
    glassBar = ObsidianGlass,
    primary = AmberPrimary,
    primaryHighlight = AmberHighlight,
    primaryContainer = AmberContainer,
    onPrimary = AmberOnPrimary,
    secondary = StudioTeal,
    secondaryContainer = StudioTealContainer,
    onSecondary = ObsidianVoid,
    inkPrimary = InkPrimary,
    inkSecondary = InkSecondary,
    inkMuted = InkMuted,
    error = TempoError,
    errorContainer = TempoErrorContainer,
    isLight = false,
    isLiquidGlass = false,
    darkSurface = Color(0xFF171922),
    onDarkSurface = Color(0xFFF7F7FA)
)

val LightTempoPalette = TempoPalette(
    mode = TempoThemeMode.LIGHT,
    accent = TempoAccentColor.AMBER,
    background = Color(0xFFF2F3F7),
    surface = Color(0xFFFFFFFF),
    surfaceRaised = Color(0xFFFAFAFD),
    sheetSurface = Color(0xFFFFFFFF),
    surfaceHigh = Color(0xFFECEEF4),
    border = Color(0xFFDCDEE8),
    borderSubtle = Color(0xFFE9EBF2),
    glassBar = Color(0xF5FFFFFF),
    primary = Color(0xFFD98200),
    primaryHighlight = Color(0xFFF5A623),
    primaryContainer = Color(0xFFFFF0D4),
    onPrimary = Color(0xFFFFFFFF),
    secondary = Color(0xFF0D9488),
    secondaryContainer = Color(0xFFD9F7F2),
    onSecondary = Color(0xFFFFFFFF),
    inkPrimary = Color(0xFF12131A),
    inkSecondary = Color(0xFF525466),
    inkMuted = Color(0xFF81859A),
    error = Color(0xFFDC2626),
    errorContainer = Color(0xFFFEE2E2),
    isLight = true,
    isLiquidGlass = false,
    darkSurface = Color(0xFF171C26),
    onDarkSurface = Color(0xFFFFFFFF)
)

val LiquidGlassTempoPalette = TempoPalette(
    mode = TempoThemeMode.LIQUID_GLASS,
    accent = TempoAccentColor.AMBER,
    background = Color(0xFF605EA0),
    surface = Color(0x36FFFFFF),
    surfaceRaised = Color(0xEC16171C),
    sheetSurface = Color(0xF214151A),
    surfaceHigh = Color(0x4DFFFFFF),
    border = Color(0x88FFFFFF),
    borderSubtle = Color(0x38FFFFFF),
    glassBar = Color(0xEB15161B),
    primary = Color(0xFFFFFFFF),
    primaryHighlight = Color(0xFFF3E8FF),
    primaryContainer = Color(0x47FFFFFF),
    onPrimary = Color(0xFF1A1B24),
    secondary = Color(0xFFA5F3FC),
    secondaryContainer = Color(0x38A5F3FC),
    onSecondary = Color(0xFF1F2B47),
    inkPrimary = Color(0xFFFFFFFF),
    inkSecondary = Color(0xFFEBEBF5),
    inkMuted = Color(0xFFC8CAD6),
    error = Color(0xFFFFB4B4),
    errorContainer = Color(0x40F87171),
    isLight = false,
    isLiquidGlass = true,
    darkSurface = Color(0xE614151C),
    onDarkSurface = Color(0xFFFFFFFF)
)

val CleanLightInk = Color(0xFF171C26)
val CleanLightSecondary = Color(0xFF6C7689)
val CleanLightDecoration = Color(0xFFA4AAB7)
val CleanLightBackground = Color(0xFFFFFFFF)

val CleanLightTempoPalette = TempoPalette(
    mode = TempoThemeMode.CLEAN_LIGHT,
    accent = TempoAccentColor.AMBER,
    background = CleanLightBackground,
    surface = CleanLightBackground,
    surfaceRaised = Color(0xFFF6F7F9),
    sheetSurface = CleanLightBackground,
    surfaceHigh = Color(0xFFEDF0F4),
    border = Color(0xFFE4E7ED),
    borderSubtle = Color(0xFFF0F2F5),
    glassBar = CleanLightBackground,
    primary = CleanLightInk,
    primaryHighlight = Color(0xFF283040),
    primaryContainer = Color(0xFFF1F3F6),
    onPrimary = CleanLightBackground,
    secondary = CleanLightSecondary,
    secondaryContainer = Color(0xFFEDF0F4),
    onSecondary = CleanLightBackground,
    inkPrimary = CleanLightInk,
    inkSecondary = CleanLightSecondary,
    // Keep readable muted text at #6C7689; #A4AAB7 is reserved strictly for decoration.
    inkMuted = CleanLightSecondary,
    error = Color(0xFFDC2626),
    errorContainer = Color(0xFFFEE2E2),
    isLight = true,
    isLiquidGlass = false,
    isCleanLight = true,
    darkSurface = CleanLightInk,
    onDarkSurface = CleanLightBackground,
    decoration = CleanLightDecoration
)

fun paletteFor(
    mode: TempoThemeMode,
    accent: TempoAccentColor = TempoAccentColor.AMBER,
    systemIsDark: Boolean = true,
    artworkPalette: ArtworkPalette? = null,
    hasCustomBackground: Boolean = false
): TempoPalette {
    val resolvedMode = if (mode == TempoThemeMode.SYSTEM) {
        if (systemIsDark) TempoThemeMode.DARK else TempoThemeMode.LIGHT
    } else mode

    val darkPrimary = Color(accent.darkPrimaryHex)
    val darkHighlight = Color(accent.darkHighlightHex)
    val lightPrimary = Color(accent.lightPrimaryHex)
    val darkOnPrimary = Color(accent.darkOnPrimaryHex)

    return when (resolvedMode) {
        TempoThemeMode.DARK, TempoThemeMode.SYSTEM -> {
            val useCoverAccent = !hasCustomBackground && artworkPalette != null && !artworkPalette.isMonochrome
            if (useCoverAccent) {
                val artPri = artworkPalette.primary
                val artSec = artworkPalette.secondary
                val darkBar = lerp(Color(0xFF14161E), artworkPalette.backdropBottom, 0.18f)
                DarkTempoPalette.copy(
                    accent = accent,
                    primary = artPri,
                    primaryHighlight = artSec,
                    primaryContainer = artPri.copy(alpha = 0.20f),
                    onPrimary = contrastingInk(artPri),
                    darkSurface = darkBar,
                    onDarkSurface = Color(0xFFF7F7FA)
                )
            } else {
                DarkTempoPalette.copy(
                    accent = accent,
                    primary = darkPrimary,
                    primaryHighlight = darkHighlight,
                    primaryContainer = darkPrimary.copy(alpha = 0.18f),
                    onPrimary = darkOnPrimary
                )
            }
        }
        TempoThemeMode.LIGHT -> LightTempoPalette.copy(
            accent = accent,
            primary = lightPrimary,
            primaryHighlight = darkPrimary,
            primaryContainer = lightPrimary.copy(alpha = 0.13f),
            onPrimary = Color.White
        )
        TempoThemeMode.CLEAN_LIGHT -> CleanLightTempoPalette.copy(accent = accent)
        TempoThemeMode.LIQUID_GLASS -> {
            val usePureArtworkOrBg = artworkPalette != null || hasCustomBackground
            if (usePureArtworkOrBg) {
                val baseDark = Color(0xFF14151A)
                val artTop = artworkPalette?.backdropTop ?: baseDark
                val artBot = artworkPalette?.backdropBottom ?: baseDark
                val artPri = artworkPalette?.primary ?: darkPrimary
                val artSec = artworkPalette?.secondary ?: darkHighlight
                val raisedBase = lerp(baseDark, Color(0xFF20222A), 0.25f)
                val barBase = lerp(Color(0xFF101116), artBot, 0.14f)
                LiquidGlassTempoPalette.copy(
                    accent = accent,
                    background = artTop,
                    surface = Color(0x28FFFFFF),
                    surfaceRaised = raisedBase.copy(alpha = 0.92f),
                    sheetSurface = Color(0xF214151A),
                    surfaceHigh = Color(0x3DFFFFFF),
                    glassBar = barBase.copy(alpha = 0.91f),
                    primary = artPri,
                    primaryHighlight = artSec,
                    primaryContainer = artPri.copy(alpha = 0.28f),
                    onPrimary = contrastingInk(artPri),
                    inkSecondary = Color(0xFFF0F1F5),
                    inkMuted = Color(0xFFC2C6D2),
                    usePureNeutralGlass = true,
                    darkSurface = lerp(Color(0xFF12131A), artBot, 0.16f).copy(alpha = 0.92f),
                    onDarkSurface = Color.White
                )
            } else {
                LiquidGlassTempoPalette.copy(
                    accent = accent,
                    primary = darkHighlight,
                    primaryHighlight = darkHighlight.copy(
                        red = (darkHighlight.red * 0.7f + 0.3f),
                        green = (darkHighlight.green * 0.7f + 0.3f),
                        blue = (darkHighlight.blue * 0.7f + 0.3f)
                    ),
                    primaryContainer = darkPrimary.copy(alpha = 0.28f),
                    onPrimary = darkOnPrimary
                )
            }
        }
    }
}

fun contrastingInk(bg: Color): Color {
    val lum = 0.299f * bg.red + 0.587f * bg.green + 0.114f * bg.blue
    return if (lum > 0.55f) Color(0xFF101218) else Color.White
}

val LocalTempoPalette = staticCompositionLocalOf { DarkTempoPalette }
