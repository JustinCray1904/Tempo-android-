package com.example.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Adaptive dark-glass colours derived from a cover palette, ported from
 * PC MainWindow.Ambience.cs (UpdateAmbientColours).
 */
@Immutable
data class AmbientColors(
    val text: Color,
    val fg1: Color,
    val muted: Color,
    val fg3: Color,
    val raised: Color,
    val slate: Color,
    val track: Color,
    val accent: Color,
    val accentHover: Color,
    val accentMid: Color,
    val accentDim: Color,
    val accentSoft: Color,
    val onAccent: Color,
    val railColor: Color,
    val barColor: Color,
    val menuColor: Color,
    val isNeutral: Boolean
)

/**
 * Pure-Kotlin cover palette extraction & colour math ported directly from PC
 * AuroraBackground.cs (CoverPalette), ShellThumbnail.cs (DominantColor),
 * MainWindow.Ambience.cs (UpdateAmbientColours), and CircleVisualizer.cs (HueShift).
 *
 * Works identically on the Android runtime and in plain JVM unit tests.
 */
object CoverPalette {

    private val DefaultDarkFallback = Color(24, 24, 28)
    private val OnLightAccentInk = Color(0x0B, 0x13, 0x20)

    /**
     * Up to four colours of the cover itself, most present first: black if the cover is black,
     * grey if it is grey, and any colour taking up a meaningful portion. Saturated pixels count
     * slightly more (`1 + 2 * sat`) so a bright accent on a dark cover still makes the list.
     * Never empty, and pads with lighter/darker mixes of existing colours (never invented hues).
     */
    fun fromPixels(argbPixels: IntArray, width: Int, height: Int): List<Color> {
        val found = ArrayList<Color>(4)
        if (argbPixels.isNotEmpty() && width > 0 && height > 0) {
            val maxDim = max(width, height)
            val scale = min(1.0, 40.0 / maxDim.toDouble())
            val sw = max(1, (width * scale).roundToInt())
            val sh = max(1, (height * scale).roundToInt())

            // 512 colour boxes (8 steps per channel), black & white included
            val bins = 512
            val weight = DoubleArray(bins)
            val sr = DoubleArray(bins)
            val sg = DoubleArray(bins)
            val sb = DoubleArray(bins)

            for (sy in 0 until sh) {
                val y = ((sy.toDouble() / sh) * height).toInt().coerceIn(0, height - 1)
                val rowOff = y * width
                for (sx in 0 until sw) {
                    val x = ((sx.toDouble() / sw) * width).toInt().coerceIn(0, width - 1)
                    val px = argbPixels[rowOff + x]
                    val a = (px ushr 24) and 0xFF
                    if (a < 40) continue
                    val r = (px ushr 16) and 0xFF
                    val g = (px ushr 8) and 0xFF
                    val b = px and 0xFF

                    val (_, sat, _) = toHsv(r.toDouble(), g.toDouble(), b.toDouble())
                    val wgt = 1.0 + 2.0 * sat
                    val bin = (r shr 5) * 64 + (g shr 5) * 8 + (b shr 5)
                    weight[bin] += wgt
                    sr[bin] += r * wgt
                    sg[bin] += g * wgt
                    sb[bin] += b * wgt
                }
            }

            val orderedBins = (0 until bins).sortedByDescending { weight[it] }
            for (bin in orderedBins) {
                val w = weight[bin]
                if (w <= 0.0) break
                val color = rgbByte(sr[bin] / w, sg[bin] / w, sb[bin] / w)
                if (found.all { distance(it, color) > 60.0 }) {
                    found.add(color)
                }
                if (found.size == 4) break
            }
        }

        if (found.isEmpty()) {
            found.add(DefaultDarkFallback)
        }

        // Fewer than 4 colours (e.g. solid cover): mix gently with white/black, never invent a hue
        val original = found.size
        var i = 0
        while (found.size < 4) {
            val base = found[i % original]
            found.add(mix(base, if (i % 2 == 0) Color.White else Color.Black, 0.10))
            i++
        }
        return found
    }

    /**
     * Most characteristic vivid colour of an image (skips near-black and near-white),
     * or `null` if the cover has none (e.g. pure black, pure white, or transparent).
     */
    fun dominantColor(argbPixels: IntArray, width: Int, height: Int): Color? {
        if (argbPixels.isEmpty() || width <= 0 || height <= 0) return null
        val maxDim = max(width, height)
        val scale = min(1.0, 24.0 / maxDim.toDouble())
        val sw = max(1, (width * scale).roundToInt())
        val sh = max(1, (height * scale).roundToInt())

        var sr = 0.0
        var sg = 0.0
        var sb = 0.0
        var totalWeight = 0.0

        for (sy in 0 until sh) {
            val y = ((sy.toDouble() / sh) * height).toInt().coerceIn(0, height - 1)
            val rowOff = y * width
            for (sx in 0 until sw) {
                val x = ((sx.toDouble() / sw) * width).toInt().coerceIn(0, width - 1)
                val px = argbPixels[rowOff + x]
                val a = (px ushr 24) and 0xFF
                if (a < 40) continue
                val r = ((px ushr 16) and 0xFF).toDouble()
                val g = ((px ushr 8) and 0xFF).toDouble()
                val b = (px and 0xFF).toDouble()

                val mx = max(r, max(g, b))
                val mn = min(r, min(g, b))
                if (mx < 50.0 || mn > 225.0) continue // skip black / white
                val weight = 0.15 + (mx - mn) / 255.0
                sr += r * weight
                sg += g * weight
                sb += b * weight
                totalWeight += weight
            }
        }
        if (totalWeight < 0.5) return null

        var rAvg = sr / totalWeight
        var gAvg = sg / totalWeight
        var bAvg = sb / totalWeight
        val peak = max(rAvg, max(gAvg, bAvg))
        if (peak < 140.0) {
            val f = 140.0 / max(peak, 1.0)
            rAvg *= f
            gAvg *= f
            bAvg *= f
        }
        return Color(
            red = rAvg.coerceIn(0.0, 255.0).toInt(),
            green = gAvg.coerceIn(0.0, 255.0).toInt(),
            blue = bAvg.coerceIn(0.0, 255.0).toInt()
        )
    }

    /** Four colours around an accent colour (used while a song has no cover). */
    fun around(accent: Color): List<Color> {
        val (h, s, v) = toHsv(
            accent.red * 255.0,
            accent.green * 255.0,
            accent.blue * 255.0
        )
        return listOf(
            accent,
            fromHsv(h + 40.0, s, v),
            fromHsv(h - 40.0, s, (v * 0.9).coerceIn(0.3, 1.0)),
            fromHsv(h, s, (v * 0.6).coerceIn(0.25, 1.0))
        )
    }

    /**
     * Port of PC MainWindow.Ambience.cs UpdateAmbientColours: selects the first genuinely
     * chromatic colour from [palette] (else `palette[0]` / [fallbackAccent]), enforces readable
     * WCAG luminance on dark glass (`>= 0.45`), and produces matching neutral/tinted surfaces.
     */
    fun computeAmbientColors(palette: List<Color>, fallbackAccent: Color): AmbientColors {
        var seed = fallbackAccent
        if (palette.isNotEmpty()) {
            seed = palette[0]
            for (candidate in palette) {
                val (_, s, v) = toHsv(candidate.red * 255.0, candidate.green * 255.0, candidate.blue * 255.0)
                if (s > 0.25 && v > 0.20) {
                    seed = candidate
                    break
                }
            }
        }

        val (hue, sat, _) = toHsv(seed.red * 255.0, seed.green * 255.0, seed.blue * 255.0)
        val grey = sat < 0.16
        var accent = fromHsv(hue, if (grey) 0.06 else sat.coerceIn(0.40, 0.85), 0.98)
        for (i in 0 until 8) {
            if (relativeLuminance(accent) >= 0.45) break
            accent = mix(accent, Color.White, 0.12)
        }

        val onAccent = if (relativeLuminance(accent) > 0.40) OnLightAccentInk else Color.White
        val tint = fromHsv(hue, if (grey) 0.0 else min(sat, 0.70), 0.09)
        val menu = fromHsv(hue, if (grey) 0.0 else min(sat, 0.55), 0.16)

        return AmbientColors(
            text = Color(0xF4, 0xF4, 0xF6),
            fg1 = Color(0xFF, 0xFF, 0xFF, 0xDC),
            muted = Color(0xFF, 0xFF, 0xFF, 0xC4),
            fg3 = Color(0xFF, 0xFF, 0xFF, 0x96),
            raised = Color(0xFF, 0xFF, 0xFF, 0x26),
            slate = Color(0xFF, 0xFF, 0xFF, 0x40),
            track = Color(0xFF, 0xFF, 0xFF, 0x38),
            accent = accent,
            accentHover = mix(accent, Color.White, 0.28),
            accentMid = mix(accent, Color.Black, 0.30),
            accentDim = accent.copy(alpha = 0x5C / 255f),
            accentSoft = accent.copy(alpha = 0x3A / 255f),
            onAccent = onAccent,
            railColor = tint.copy(alpha = 0x8C / 255f),
            barColor = tint.copy(alpha = 0x99 / 255f),
            menuColor = menu,
            isNeutral = grey
        )
    }

    /**
     * Rotates the hue (degrees) and scales saturation / brightness (port of PC CircleVisualizer.HueShift).
     * Neutral colours (`sat == 0`) remain strictly neutral without inventing a hue.
     */
    fun hueShift(color: Color, degrees: Double, satMul: Double = 1.0, valMul: Double = 1.0): Color {
        val (h0, s0, v0) = toHsv(color.red * 255.0, color.green * 255.0, color.blue * 255.0)
        val h = ((h0 + degrees) % 360.0 + 360.0) % 360.0
        val s = min(1.0, s0 * satMul)
        val v = min(1.0, v0 * valMul)
        return fromHsv(h, s, v).copy(alpha = color.alpha)
    }

    /** Linear RGB mix matching PC `Mix(a, b, t)`. */
    fun mix(a: Color, b: Color, t: Double): Color {
        val clamped = t.coerceIn(0.0, 1.0)
        val ar = a.red * 255.0
        val ag = a.green * 255.0
        val ab = a.blue * 255.0
        return rgbByte(
            ar + (b.red * 255.0 - ar) * clamped,
            ag + (b.green * 255.0 - ag) * clamped,
            ab + (b.blue * 255.0 - ab) * clamped
        )
    }

    /** WCAG relative luminance (0 = black, 1 = white). */
    fun relativeLuminance(color: Color): Double {
        fun channel(s: Double): Double =
            if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        return 0.2126 * channel(color.red.toDouble()) +
            0.7152 * channel(color.green.toDouble()) +
            0.0722 * channel(color.blue.toDouble())
    }

    /** Composites a potentially translucent foreground color over an opaque background color. */
    fun compositeOver(fg: Color, bg: Color): Color {
        val a = fg.alpha.coerceIn(0f, 1f)
        val inv = 1f - a
        return Color(
            red = (fg.red * a + bg.red * inv).coerceIn(0f, 1f),
            green = (fg.green * a + bg.green * inv).coerceIn(0f, 1f),
            blue = (fg.blue * a + bg.blue * inv).coerceIn(0f, 1f),
            alpha = 1f
        )
    }

    /** WCAG 2.1 contrast ratio between two colors (1.0 .. 21.0). */
    fun contrastRatio(fg: Color, bg: Color): Double {
        val opaqueBg = if (bg.alpha < 1f) compositeOver(bg, Color.Black) else bg
        val opaqueFg = if (fg.alpha < 1f) compositeOver(fg, opaqueBg) else fg
        val l1 = relativeLuminance(opaqueFg)
        val l2 = relativeLuminance(opaqueBg)
        val hi = max(l1, l2)
        val lo = min(l1, l2)
        return (hi + 0.05) / (lo + 0.05)
    }

    /**
     * Adjusts [preferred] toward white or dark ink until it achieves at least [minRatio]
     * WCAG contrast against [background] (4.5 for text, 3.0 for icons/large controls).
     */
    fun ensureContrast(
        preferred: Color,
        background: Color,
        minRatio: Double = 4.5
    ): Color {
        val opaqueBg = if (background.alpha < 1f) compositeOver(background, Color.Black) else background
        val base = if (preferred.alpha < 1f) compositeOver(preferred, opaqueBg) else preferred
        if (contrastRatio(base, opaqueBg) >= minRatio) return base

        val darkInk = Color(0x10, 0x12, 0x18)
        val whiteInk = Color.White
        val target = when {
            contrastRatio(whiteInk, opaqueBg) >= contrastRatio(darkInk, opaqueBg) &&
                contrastRatio(whiteInk, opaqueBg) >= minRatio -> whiteInk
            contrastRatio(darkInk, opaqueBg) >= minRatio -> darkInk
            contrastRatio(Color.Black, opaqueBg) >= contrastRatio(whiteInk, opaqueBg) -> Color.Black
            else -> whiteInk
        }
        for (step in 1..20) {
            val candidate = mix(base, target, step / 20.0)
            if (contrastRatio(candidate, opaqueBg) >= minRatio) return candidate
        }
        return target
    }

    /** Euclidean RGB distance (0..441.67). */
    fun distance(a: Color, b: Color): Double {
        val dr = (a.red - b.red) * 255.0
        val dg = (a.green - b.green) * 255.0
        val db = (a.blue - b.blue) * 255.0
        return sqrt(dr * dr + dg * dg + db * db)
    }

    /** Converts RGB (`0..255`) to HSV (`hue 0..360`, `sat 0..1`, `value 0..1`). */
    fun toHsv(r255: Double, g255: Double, b255: Double): Triple<Double, Double, Double> {
        val r = r255 / 255.0
        val g = g255 / 255.0
        val b = b255 / 255.0
        val mx = max(r, max(g, b))
        val mn = min(r, min(g, b))
        val delta = mx - mn
        var hue = 0.0
        if (delta > 1e-9) {
            hue = when (mx) {
                r -> ((g - b) / delta) % 6.0
                g -> (b - r) / delta + 2.0
                else -> (r - g) / delta + 4.0
            }
            hue *= 60.0
            if (hue < 0.0) hue += 360.0
        }
        val sat = if (mx <= 0.0) 0.0 else delta / mx
        return Triple(hue, sat, mx)
    }

    /** Converts HSV (`hue 0..360`, `sat 0..1`, `value 0..1`) to Compose [Color]. */
    fun fromHsv(hue: Double, sat: Double, value: Double): Color {
        var h = hue % 360.0
        if (h < 0.0) h += 360.0
        val s = sat.coerceIn(0.0, 1.0)
        val v = value.coerceIn(0.0, 1.0)

        val c = v * s
        val x = c * (1.0 - abs((h / 60.0) % 2.0 - 1.0))
        val m = v - c
        val (r, g, b) = when ((h / 60.0).toInt() % 6) {
            0 -> Triple(c, x, 0.0)
            1 -> Triple(x, c, 0.0)
            2 -> Triple(0.0, c, x)
            3 -> Triple(0.0, x, c)
            4 -> Triple(x, 0.0, c)
            else -> Triple(c, 0.0, x)
        }
        return rgbByte((r + m) * 255.0, (g + m) * 255.0, (b + m) * 255.0)
    }

    private fun rgbByte(r: Double, g: Double, b: Double): Color = Color(
        red = r.roundToInt().coerceIn(0, 255),
        green = g.roundToInt().coerceIn(0, 255),
        blue = b.roundToInt().coerceIn(0, 255)
    )
}
