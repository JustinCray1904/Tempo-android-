package com.example

import com.example.intelligence.SpectrumData
import com.example.ui.components.SpectrumVisualizerEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class Phase2VisualizerTest {

    private fun makeSpectrum(
        frames: Int,
        bands: Int = 48,
        fps: Int = 30,
        fill: (frame: Int, band: Int) -> Int
    ): SpectrumData {
        val values = ByteArray(frames * bands)
        for (f in 0 until frames) {
            for (b in 0 until bands) {
                values[f * bands + b] = fill(f, b).coerceIn(0, 255).toByte()
            }
        }
        return SpectrumData(
            frames = frames,
            bands = bands,
            framesPerSecond = fps,
            values = values
        )
    }

    @Test
    fun mirrored96BarsHaveBassAtBottomAndTrebleAtTop() {
        val engine = SpectrumVisualizerEngine()
        assertEquals(48, SpectrumVisualizerEngine.HALF)
        assertEquals(96, SpectrumVisualizerEngine.BAR_COUNT)
        assertEquals(96, engine.cosTable.size)
        assertEquals(96, engine.sinTable.size)
        assertEquals(96, engine.mirrorIndex.size)

        // Bar 0 is at the bottom (PI/2): cos = 0, sin = 1
        assertEquals(0f, engine.cosTable[0], 1e-5f)
        assertEquals(1f, engine.sinTable[0], 1e-5f)
        assertEquals(0, engine.mirrorIndex[0])

        // Bar 48 is at the top (-PI/2): cos = 0, sin = -1
        assertEquals(0f, engine.cosTable[48], 1e-5f)
        assertEquals(-1f, engine.sinTable[48], 1e-5f)
        assertEquals(48, engine.mirrorIndex[48])

        // Strict left/right mirror symmetry around the vertical axis
        for (i in 1 until SpectrumVisualizerEngine.HALF) {
            assertEquals(
                "mirror index mismatch at $i",
                engine.mirrorIndex[i],
                engine.mirrorIndex[SpectrumVisualizerEngine.BAR_COUNT - i]
            )
            assertEquals(
                "cos symmetry mismatch at $i",
                -engine.cosTable[i],
                engine.cosTable[SpectrumVisualizerEngine.BAR_COUNT - i],
                1e-5f
            )
            assertEquals(
                "sin symmetry mismatch at $i",
                engine.sinTable[i],
                engine.sinTable[SpectrumVisualizerEngine.BAR_COUNT - i],
                1e-5f
            )
        }
    }

    @Test
    fun lookAheadReads40msAheadOfPlaybackPosition() {
        // Silence before t = 1.00 s (frame 30 @ 30 fps), full energy from frame 30 onward
        val spectrum = makeSpectrum(frames = 60, bands = 48, fps = 30) { f, _ ->
            if (f >= 30) 255 else 0
        }

        val withLookAhead = SpectrumVisualizerEngine()
        withLookAhead.step(
            dtSeconds = 0.016,
            isPlaying = true,
            positionSeconds = 0.96, // + 0.04 s look-ahead = 1.00 s (frame 30)
            durationSeconds = 2.0,
            spectrum = spectrum,
            liveFftBands = null
        )

        val withoutLookAhead = SpectrumVisualizerEngine()
        withoutLookAhead.step(
            dtSeconds = 0.016,
            isPlaying = true,
            positionSeconds = 0.96,
            durationSeconds = 2.0,
            spectrum = spectrum,
            liveFftBands = null,
            lookAheadSeconds = 0.0
        )

        assertTrue(
            "Expected 40 ms look-ahead to pick up impulse at 1.00 s when at 0.96 s",
            withLookAhead.bands[0] > 0.2
        )
        assertEquals(0.0, withoutLookAhead.bands[0], 1e-6)
    }

    @Test
    fun attackRisesFasterThanReleaseFallsOverSameDt() {
        val loud = makeSpectrum(frames = 60) { _, _ -> 255 }
        val quiet = makeSpectrum(frames = 60) { _, _ -> 0 }
        val dt = 0.03

        val rising = SpectrumVisualizerEngine()
        rising.step(
            dtSeconds = dt,
            isPlaying = true,
            positionSeconds = 0.5,
            durationSeconds = 2.0,
            spectrum = loud,
            liveFftBands = null
        )
        val riseAmount = rising.bands[10]

        val falling = SpectrumVisualizerEngine()
        repeat(40) {
            falling.step(
                dtSeconds = 0.02,
                isPlaying = true,
                positionSeconds = 0.5,
                durationSeconds = 2.0,
                spectrum = loud,
                liveFftBands = null
            )
        }
        val peak = falling.bands[10]
        falling.step(
            dtSeconds = dt,
            isPlaying = true,
            positionSeconds = 0.5,
            durationSeconds = 2.0,
            spectrum = quiet,
            liveFftBands = null
        )
        val fallAmount = peak - falling.bands[10]

        assertTrue("Expected attack ($riseAmount) to exceed release ($fallAmount) for dt=$dt", riseAmount > fallAmount * 3.0)
    }

    @Test
    fun spatialSmoothingUsesExact025_05_025KernelWithNoHarmonicBleedOrExtraBoost() {
        val targetBand = 24
        // 49 logical bands = HALF + 1 so u = d / HALF * (bands - 1) maps 1:1 onto d
        val spectrum = makeSpectrum(frames = 60, bands = SpectrumVisualizerEngine.HALF + 1) { _, b ->
            if (b == targetBand) 255 else 0
        }

        val engine = SpectrumVisualizerEngine()
        repeat(80) {
            engine.step(
                dtSeconds = 0.02,
                isPlaying = true,
                positionSeconds = 0.5,
                durationSeconds = 2.0,
                spectrum = spectrum,
                liveFftBands = null
            )
        }

        // Exact 0.25 / 0.5 / 0.25 kernel with NO extra 1.18x boost
        val center = engine.bands[targetBand]
        assertEquals(1.0, center, 1e-3)
        assertEquals(0.5, engine.smoothedAt(targetBand), 1e-3)
        assertEquals(0.25, engine.smoothedAt(targetBand - 1), 1e-3)
        assertEquals(0.25, engine.smoothedAt(targetBand + 1), 1e-3)

        // Zero harmonic bleed into bass or distant treble bands
        assertEquals(0.0, engine.smoothedAt(0), 1e-6)
        assertEquals(0.0, engine.smoothedAt(10), 1e-6)
        assertEquals(0.0, engine.smoothedAt(40), 1e-6)
        assertEquals(0.0, engine.smoothedAt(SpectrumVisualizerEngine.HALF), 1e-6)

        // Mirrored boundary padding (no seam)
        assertEquals(engine.shaped[2], engine.shaped[0], 1e-9)
        assertEquals(engine.shaped[SpectrumVisualizerEngine.HALF], engine.shaped[SpectrumVisualizerEngine.HALF + 2], 1e-9)
    }

    @Test
    fun lowestFiveBassPositionsDriveRingExpansionAndCoverPulse() {
        val bassOnly = makeSpectrum(frames = 60, bands = 48) { _, b ->
            if (b in 0..4) 255 else 0
        }
        val trebleOnly = makeSpectrum(frames = 60, bands = 48) { _, b ->
            if (b >= 30) 255 else 0
        }

        val bassEngine = SpectrumVisualizerEngine()
        val trebleEngine = SpectrumVisualizerEngine()
        repeat(60) {
            bassEngine.step(0.02, true, 0.5, 2.0, bassOnly, null, strength = 1.0f)
            trebleEngine.step(0.02, true, 0.5, 2.0, trebleOnly, null, strength = 1.0f)
        }

        assertTrue("Expected bass energy close to 1.0, got ${bassEngine.bass}", bassEngine.bass > 0.95)
        assertTrue("Expected cover scale > 1.02 on strong bass, got ${bassEngine.coverScale}", bassEngine.coverScale > 1.02f)

        assertEquals(0.0, trebleEngine.bass, 1e-6)
        assertEquals(0.0, trebleEngine.pulse, 1e-6)
        assertEquals(1.0f, trebleEngine.coverScale, 1e-6f)
    }

    @Test
    fun liveFftFallbackDrivesBandsWhenSpectrumIsUnavailable() {
        val liveBands = FloatArray(32) { i -> if (i < 6) 0.9f else 0.1f }
        val engine = SpectrumVisualizerEngine()

        repeat(20) {
            engine.step(
                dtSeconds = 0.02,
                isPlaying = true,
                positionSeconds = 1800.0, // >25 min track without SpectrumData
                durationSeconds = 2400.0,
                spectrum = null,
                liveFftBands = liveBands
            )
        }

        assertTrue("Expected bass bands to respond to live FFT fallback", engine.smoothedAt(0) > 0.5)
        assertTrue("Expected treble bands to reflect lower live FFT value", engine.smoothedAt(40) < 0.25)
        assertTrue("Expected cover pulse on live bass", engine.coverScale > 1.01f)
    }

    @Test
    fun pauseSmoothlyDecaysEnergyBackToRest() {
        val loud = makeSpectrum(frames = 60) { _, _ -> 255 }
        val engine = SpectrumVisualizerEngine()

        repeat(50) {
            engine.step(0.02, isPlaying = true, 0.5, 2.0, loud, null)
        }
        assertTrue(engine.hasActiveEnergy)
        assertTrue(engine.coverScale > 1.02f)

        // First pause frame must still carry decaying energy (smooth fade, not hard cut)
        engine.step(0.016, isPlaying = false, 0.5, 2.0, loud, null)
        assertTrue("Pause must fade smoothly rather than snap to zero", engine.bands[0] > 0.5)
        assertTrue(engine.hasActiveEnergy)

        // After sufficient elapsed time, energy decays completely to rest
        repeat(120) {
            engine.step(0.02, isPlaying = false, 0.5, 2.0, loud, null)
        }
        assertFalse("Expected visualizer to reach rest after pause decay", engine.hasActiveEnergy)
        assertTrue(abs(engine.coverScale - 1.0f) < 0.002f)
    }

    @Test
    fun strengthSliderScalesPulseUpToCap() {
        val bass = makeSpectrum(frames = 60) { _, b -> if (b in 0..4) 255 else 0 }
        val gentle = SpectrumVisualizerEngine()
        val normal = SpectrumVisualizerEngine()
        val strong = SpectrumVisualizerEngine()
        val max = SpectrumVisualizerEngine()

        repeat(60) {
            gentle.step(0.02, true, 0.5, 2.0, bass, null, strength = 0.5f)
            normal.step(0.02, true, 0.5, 2.0, bass, null, strength = 1.0f)
            strong.step(0.02, true, 0.5, 2.0, bass, null, strength = 1.5f)
            max.step(0.02, true, 0.5, 2.0, bass, null, strength = 2.0f)
        }

        assertTrue(gentle.pulse < normal.pulse)
        assertTrue(normal.pulse < strong.pulse)
        // Pulse intensity capped at 1.5x matching PC CircleVisualizer.cs
        assertEquals(strong.pulse, max.pulse, 1e-4)
    }
}
