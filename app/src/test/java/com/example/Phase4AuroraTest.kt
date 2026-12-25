package com.example

import androidx.compose.ui.graphics.Color
import com.example.ui.components.AuroraEngine
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class Phase4AuroraTest {

    @Test
    fun orientationSwitchesBetween54x96PortraitAnd96x54LandscapeAndReusesBuffer() {
        val engine = AuroraEngine(initialLandscape = false)
        assertEquals(54, engine.width)
        assertEquals(96, engine.height)
        val portraitBuf = engine.pixels
        assertEquals(54 * 96, portraitBuf.size)

        // Same orientation must reuse the exact same backing IntArray
        assertFalse(engine.ensureOrientation(isLandscape = false))
        assertSame(portraitBuf, engine.pixels)

        // Flip to landscape: 96x54
        assertTrue(engine.ensureOrientation(isLandscape = true))
        assertEquals(96, engine.width)
        assertEquals(54, engine.height)
        val landscapeBuf = engine.pixels
        assertEquals(96 * 54, landscapeBuf.size)
        assertNotSame(portraitBuf, landscapeBuf)

        // Repeated landscape check reuses landscapeBuf
        assertFalse(engine.ensureOrientation(isLandscape = true))
        assertSame(landscapeBuf, engine.pixels)
    }

    @Test
    fun matchesExactPcConstantsAnd30FpsRate() {
        assertEquals(6, AuroraEngine.POINTS)
        assertEquals(33_000_000L, AuroraEngine.MIN_FRAME_INTERVAL_NANOS)
        assertArrayEquals(doubleArrayOf(0.21, 0.17, 0.26, 0.19, 0.23, 0.15), AuroraEngine.SPEED_X, 1e-9)
        assertArrayEquals(doubleArrayOf(0.18, 0.25, 0.16, 0.22, 0.14, 0.27), AuroraEngine.SPEED_Y, 1e-9)
        assertArrayEquals(doubleArrayOf(0.0, 1.9, 3.7, 5.1, 2.6, 4.4), AuroraEngine.PHASE_X, 1e-9)
        assertArrayEquals(doubleArrayOf(2.2, 0.4, 4.9, 1.3, 3.3, 5.8), AuroraEngine.PHASE_Y, 1e-9)
    }

    @Test
    fun usesRealPhoneAspectRatioBelowDesktop06Clamp() {
        val palette = listOf(Color(255, 0, 0), Color(0, 0, 255), Color(0, 255, 0), Color(255, 255, 0))
        val tallPhone = AuroraEngine(initialLandscape = false).apply {
            setPalette(palette)
            step(dtSeconds = 0.0, aspectRatio = 0.45, motionEnabled = false) // 9:20 phone
        }
        val desktopClamped = AuroraEngine(initialLandscape = false).apply {
            setPalette(palette)
            step(dtSeconds = 0.0, aspectRatio = 0.60, motionEnabled = false)
        }
        val diffCount = tallPhone.pixels.indices.count { tallPhone.pixels[it] != desktopClamped.pixels[it] }
        assertTrue("Expected real phone aspect (0.45) to differ from desktop clamp (0.60)", diffCount > 100)
    }

    @Test
    fun solidColorPaletteProducesUniformOpaquePixels() {
        val engine = AuroraEngine(initialLandscape = false)
        engine.setPalette(listOf(Color(42, 128, 210)))
        assertTrue(engine.step(dtSeconds = 0.0, aspectRatio = 0.5, motionEnabled = true))

        for (px in engine.pixels) {
            val a = (px ushr 24) and 0xFF
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF
            assertEquals(255, a)
            assertTrue("Expected red ~42, got $r", abs(r - 42) <= 1)
            assertTrue("Expected green ~128, got $g", abs(g - 128) <= 1)
            assertTrue("Expected blue ~210, got $b", abs(b - 210) <= 1)
        }
    }

    @Test
    fun firstPaletteSnapsAndSubsequentPaletteFadesOverRoughlyOneSecond() {
        val engine = AuroraEngine(initialLandscape = false)
        engine.setPalette(listOf(Color(0, 0, 0)))
        assertEquals(0.0, engine.currentPointRgb(0).first, 1e-6)

        engine.setPalette(listOf(Color(255, 255, 255)))
        // Immediately after setPalette, current is still at 0
        assertEquals(0.0, engine.currentPointRgb(0).first, 1e-6)

        // After 10 frames x 0.1 s = 1.0 s with k = 1 - exp(-dt * 3), value should be ~95% there
        repeat(10) {
            engine.step(dtSeconds = 0.1, aspectRatio = 0.5, motionEnabled = false)
        }
        val rAfter1s = engine.currentPointRgb(0).first
        assertTrue("Expected ~95% transition after 1.0 s, got $rAfter1s", rAfter1s in 235.0..255.0)
    }

    @Test
    fun motionAdvancesFieldPixelsOverTime() {
        val engine = AuroraEngine(initialLandscape = false)
        engine.setPalette(listOf(Color(255, 40, 80), Color(40, 120, 255), Color(30, 220, 160), Color(240, 200, 40)))
        engine.step(dtSeconds = 0.0, aspectRatio = 0.5, motionEnabled = false)
        val initial = engine.pixels.copyOf()

        repeat(20) {
            engine.step(dtSeconds = 0.1, aspectRatio = 0.5, motionEnabled = true)
        }
        val changed = initial.indices.count { initial[it] != engine.pixels[it] }
        assertTrue("Expected swirling Aurora motion to change pixels over time", changed > 2000)
    }

    @Test
    fun staticModeStopsRedrawingOnceColorFadeSettles() {
        val engine = AuroraEngine(initialLandscape = false)
        engine.setPalette(listOf(Color(20, 20, 20)))
        assertTrue(engine.step(dtSeconds = 0.0, aspectRatio = 0.5, motionEnabled = false))
        assertFalse("Static settled engine should not request more frames", engine.needsFrames(motionEnabled = false))
        assertFalse("Static settled engine should skip redraw", engine.step(dtSeconds = 0.033, aspectRatio = 0.5, motionEnabled = false))

        // Palette change wakes it up temporarily until fade finishes, then sleeps again
        engine.setPalette(listOf(Color(200, 100, 50)))
        assertTrue(engine.needsFrames(motionEnabled = false))
        repeat(40) {
            engine.step(dtSeconds = 0.1, aspectRatio = 0.5, motionEnabled = false)
        }
        assertFalse("Expected static engine to stop after fade completes", engine.needsFrames(motionEnabled = false))
    }

    @Test
    fun monochromePaletteRendersStrictlyNeutralPixels() {
        val engine = AuroraEngine(initialLandscape = false)
        engine.setPalette(listOf(Color(16, 16, 16), Color(120, 120, 120), Color(220, 220, 220), Color(60, 60, 60)))
        engine.step(dtSeconds = 0.0, aspectRatio = 0.5, motionEnabled = true)

        for (px in engine.pixels) {
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF
            assertTrue("Expected neutral greyscale pixel, got ($r,$g,$b)", abs(r - g) <= 1 && abs(g - b) <= 1)
        }
    }
}
