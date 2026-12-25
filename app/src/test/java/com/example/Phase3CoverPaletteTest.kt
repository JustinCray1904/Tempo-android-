package com.example

import androidx.compose.ui.graphics.Color
import com.example.ui.theme.CoverPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.max

class Phase3CoverPaletteTest {

    private fun argb(r: Int, g: Int, b: Int, a: Int = 255): Int =
        ((a and 0xFF) shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

    private fun solidPixels(w: Int, h: Int, r: Int, g: Int, b: Int, a: Int = 255): IntArray =
        IntArray(w * h) { argb(r, g, b, a) }

    private fun satOf(c: Color): Double =
        CoverPalette.toHsv(c.red * 255.0, c.green * 255.0, c.blue * 255.0).second

    private fun hueOf(c: Color): Double =
        CoverPalette.toHsv(c.red * 255.0, c.green * 255.0, c.blue * 255.0).first

    private fun hueDiff(a: Double, b: Double): Double {
        val raw = abs(a - b) % 360.0
        return if (raw > 180.0) 360.0 - raw else raw
    }

    @Test
    fun blackCoverStaysDarkNeutralWithNoInventedHue() {
        val px = solidPixels(40, 40, 0, 0, 0)
        val palette = CoverPalette.fromPixels(px, 40, 40)
        assertEquals(4, palette.size)
        palette.forEach { c ->
            assertTrue("Expected zero saturation on black cover, got $c", satOf(c) < 0.02)
            assertTrue("Expected dark tone on black cover, got $c", c.red < 0.15f && c.green < 0.15f && c.blue < 0.15f)
        }
        assertNull("Black cover should have no vivid dominant color", CoverPalette.dominantColor(px, 40, 40))

        val ambient = CoverPalette.computeAmbientColors(palette, Color(0xFFF5A623))
        assertTrue(ambient.isNeutral)
        assertTrue(satOf(ambient.railColor) < 0.01)
    }

    @Test
    fun whiteCoverStaysBrightNeutralWithNoInventedHue() {
        val px = solidPixels(40, 40, 255, 255, 255)
        val palette = CoverPalette.fromPixels(px, 40, 40)
        assertEquals(4, palette.size)
        palette.forEach { c ->
            assertTrue("Expected zero saturation on white cover, got $c", satOf(c) < 0.02)
            assertTrue("Expected bright tone on white cover, got $c", c.red > 0.85f && c.green > 0.85f && c.blue > 0.85f)
        }
        assertNull("White cover should have no vivid dominant color", CoverPalette.dominantColor(px, 40, 40))

        val ambient = CoverPalette.computeAmbientColors(palette, Color(0xFF2DD4BF))
        assertTrue(ambient.isNeutral)
        assertTrue(satOf(ambient.accent) <= 0.07)
    }

    @Test
    fun greyCoverStaysNeutralWithNoInventedHue() {
        val px = solidPixels(40, 40, 128, 128, 128)
        val palette = CoverPalette.fromPixels(px, 40, 40)
        assertEquals(4, palette.size)
        palette.forEach { c ->
            assertTrue("Expected neutral grey saturation, got $c", satOf(c) < 0.02)
        }
        val dominant = CoverPalette.dominantColor(px, 40, 40)
        assertNotNull(dominant)
        assertTrue("Grey dominant color must remain neutral", satOf(dominant!!) < 0.02)

        val ambient = CoverPalette.computeAmbientColors(palette, Color(0xFFEF4444))
        assertTrue(ambient.isNeutral)
        // HueShift on a neutral colour must never invent a hue
        val shiftedLow = CoverPalette.hueShift(dominant, -18.0, satMul = 1.15, valMul = 1.10)
        val shiftedHigh = CoverPalette.hueShift(dominant, 18.0, satMul = 1.15, valMul = 1.10)
        assertTrue(satOf(shiftedLow) < 0.02)
        assertTrue(satOf(shiftedHigh) < 0.02)
    }

    @Test
    fun singleColorCoverPadsWithoutInventingHueAndStaysReadable() {
        val px = solidPixels(40, 40, 0, 180, 170)
        val baseHue = hueOf(Color(0, 180, 170))
        val palette = CoverPalette.fromPixels(px, 40, 40)
        assertEquals(4, palette.size)
        palette.forEach { c ->
            assertTrue(
                "Expected padded single-color palette to keep hue (~$baseHue), got ${hueOf(c)}",
                hueDiff(baseHue, hueOf(c)) < 4.0
            )
        }
        val dominant = CoverPalette.dominantColor(px, 40, 40)
        assertNotNull(dominant)
        assertTrue(hueDiff(baseHue, hueOf(dominant!!)) < 4.0)

        val ambient = CoverPalette.computeAmbientColors(palette, Color.White)
        assertFalse(ambient.isNeutral)
        assertTrue("Expected ambient accent luminance >= 0.45", CoverPalette.relativeLuminance(ambient.accent) >= 0.45)
        assertEquals(Color(0x0B, 0x13, 0x20), ambient.onAccent)
    }

    @Test
    fun colorfulCoverReturnsFourDistinctColorsAndLiftedDominant() {
        val w = 40
        val h = 40
        val px = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            when {
                x < 20 && y < 20 -> argb(225, 40, 50)   // red
                x >= 20 && y < 20 -> argb(30, 110, 235) // blue
                x < 20 && y >= 20 -> argb(240, 195, 40) // gold
                else -> argb(30, 190, 110)              // emerald
            }
        }
        val palette = CoverPalette.fromPixels(px, w, h)
        assertEquals(4, palette.size)
        for (i in palette.indices) {
            for (j in i + 1 until palette.size) {
                assertTrue(
                    "Expected distinct colors (>60 RGB distance) at $i/$j",
                    CoverPalette.distance(palette[i], palette[j]) > 60.0
                )
            }
        }

        val dominant = CoverPalette.dominantColor(px, w, h)
        assertNotNull(dominant)
        val peak = max(dominant!!.red, max(dominant.green, dominant.blue)) * 255f
        assertTrue("Expected lifted dominant peak >= 139, got $peak", peak >= 139f)

        val ambient = CoverPalette.computeAmbientColors(palette, Color.Gray)
        assertFalse(ambient.isNeutral)
        assertTrue(CoverPalette.relativeLuminance(ambient.accent) >= 0.45)
    }

    @Test
    fun darkMoodySeedSkipsBlackAndPicksChromaticColorInAmbientColors() {
        val palette = listOf(Color(10, 10, 14), Color(200, 45, 70), Color(24, 24, 28), Color(180, 40, 60))
        val ambient = CoverPalette.computeAmbientColors(palette, Color.Gray)
        assertFalse("Should skip black entry and pick crimson seed", ambient.isNeutral)
        assertTrue(hueDiff(hueOf(Color(200, 45, 70)), hueOf(ambient.accent)) < 12.0)
        assertTrue(CoverPalette.relativeLuminance(ambient.accent) >= 0.45)
    }

    @Test
    fun transparentCoverFallsBackSafely() {
        val px = solidPixels(20, 20, 0, 0, 0, a = 0)
        val palette = CoverPalette.fromPixels(px, 20, 20)
        assertEquals(4, palette.size)
        assertEquals(Color(24, 24, 28), palette[0])
        assertNull(CoverPalette.dominantColor(px, 20, 20))
    }

    @Test
    fun aroundReturnsFourAnchoredAnalogousColors() {
        val accent = Color(56, 189, 248) // sky blue
        val baseHue = hueOf(accent)
        val around = CoverPalette.around(accent)
        assertEquals(4, around.size)
        assertEquals(accent, around[0])
        assertEquals(40.0, hueDiff(baseHue, hueOf(around[1])), 2.5)
        assertEquals(40.0, hueDiff(baseHue, hueOf(around[2])), 2.5)
        assertTrue(hueDiff(baseHue, hueOf(around[3])) < 2.5)
    }

    @Test
    fun hueShiftMatchesVisualizerPlusMinus18Degrees() {
        val base = Color(80, 160, 220)
        val baseHue = hueOf(base)
        val bassColor = CoverPalette.hueShift(base, -18.0, satMul = 1.15, valMul = 1.10)
        val midColor = CoverPalette.hueShift(base, 0.0, satMul = 1.15, valMul = 1.10)
        val trebleColor = CoverPalette.hueShift(base, 18.0, satMul = 1.15, valMul = 1.10)

        assertEquals(18.0, hueDiff(baseHue, hueOf(bassColor)), 2.5)
        assertTrue(hueDiff(baseHue, hueOf(midColor)) < 2.5)
        assertEquals(18.0, hueDiff(baseHue, hueOf(trebleColor)), 2.5)
        assertEquals(36.0, hueDiff(hueOf(bassColor), hueOf(trebleColor)), 3.0)
    }
}
