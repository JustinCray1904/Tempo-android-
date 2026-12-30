package com.example

import androidx.compose.ui.graphics.Color
import com.example.data.local.parseThemeMode
import com.example.data.model.TempoAccentColor
import com.example.data.model.TempoThemeMode
import com.example.intelligence.WaveformPartialHelper
import com.example.intelligence.WaveformPeaks
import com.example.intelligence.WaveformPrefetchPlanner
import com.example.ui.components.MiniPlayerProgressGeometry
import com.example.ui.theme.ArtworkPalette
import com.example.ui.theme.CoverPalette
import com.example.ui.theme.LightTempoPalette
import com.example.ui.theme.lightModeCoverAccent
import com.example.ui.theme.paletteFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class Round5FixesTest {

    @Test
    fun cleanLightRemovedAndPersistedValueMigratesToLight() {
        val names = TempoThemeMode.entries.map { it.name }.toSet()
        assertFalse("CLEAN_LIGHT must be removed", "CLEAN_LIGHT" in names)
        assertEquals(TempoThemeMode.LIGHT, parseThemeMode("CLEAN_LIGHT"))
        assertEquals(TempoThemeMode.LIGHT, parseThemeMode("  CLEAN_LIGHT  "))
        assertEquals(TempoThemeMode.LIGHT, parseThemeMode("LIGHT"))
        assertEquals(TempoThemeMode.DARK, parseThemeMode("DARK"))
        assertEquals(TempoThemeMode.SYSTEM, parseThemeMode("SYSTEM"))
        assertEquals(TempoThemeMode.LIQUID_GLASS, parseThemeMode("LIQUID_GLASS"))
        assertEquals(TempoThemeMode.DARK, parseThemeMode("DELETED_LEGACY"))
    }

    @Test
    fun lightModeDerivesContrastSafeAccentFromCoverAndNeverUsesBlackPlayButton() {
        val blueCover = ArtworkPalette(
            primary = Color(0xFF3B82F6),
            secondary = Color(0xFF93C5FD),
            glow = Color(0xFF3B82F6),
            shadow = Color.Black,
            backdropTop = Color(0xFF1E3A8A),
            backdropBottom = Color(0xFF0F172A),
            isMonochrome = false
        )
        val lightBlue = paletteFor(
            mode = TempoThemeMode.LIGHT,
            accent = TempoAccentColor.AMBER,
            systemIsDark = false,
            artworkPalette = blueCover,
            hasCustomBackground = false
        )
        val lightDefault = paletteFor(
            mode = TempoThemeMode.LIGHT,
            accent = TempoAccentColor.AMBER,
            systemIsDark = false,
            artworkPalette = null,
            hasCustomBackground = false
        )
        assertNotEquals("Light mode must react to cover accent", lightDefault.primary, lightBlue.primary)
        assertNotEquals(
            "Light mode play accent must not be forced to darkSurface black",
            lightBlue.darkSurface,
            lightBlue.primary
        )
        assertTrue(
            "Light accent text must meet >= 4.5:1 on white sheet/surface",
            CoverPalette.contrastRatio(lightBlue.primary, lightBlue.surface) >= 4.5
        )
        assertTrue(
            "Light highlight icon must meet >= 3.0:1 on white surface",
            CoverPalette.contrastRatio(lightBlue.primaryHighlight, lightBlue.surface) >= 3.0
        )
    }

    @Test
    fun paleWhiteGreyAndYellowCoversAreDarkenedForLightBackgroundReadability() {
        val problematicCoverColors = listOf(
            "pure_white" to Color(0xFFFFFFFF),
            "mono_light_grey" to Color(0xFFF8FAFC),
            "mono_grey" to Color(0xFFE5E7EB),
            "slate_grey" to Color(0xFFCBD5E1),
            "bright_yellow" to Color(0xFFFACC15),
            "pale_yellow" to Color(0xFFFEF08A)
        )
        val backgrounds = listOf(
            "white" to Color.White,
            "light_bg" to LightTempoPalette.background
        )

        for ((bgName, bg) in backgrounds) {
            for ((colorName, raw) in problematicCoverColors) {
                val safeText = lightModeCoverAccent(raw, bg, 4.5)
                val safeIcon = lightModeCoverAccent(raw, bg, 3.0)
                val textRatio = CoverPalette.contrastRatio(safeText, bg)
                val iconRatio = CoverPalette.contrastRatio(safeIcon, bg)
                assertTrue(
                    "Text contrast failed for $colorName on $bgName: $textRatio",
                    textRatio >= 4.5
                )
                assertTrue(
                    "Icon contrast failed for $colorName on $bgName: $iconRatio",
                    iconRatio >= 3.0
                )

                val containerBg = CoverPalette.compositeOver(safeIcon.copy(alpha = 0.14f), bg)
                val safeOnContainer = CoverPalette.ensureContrast(safeText, containerBg, 4.5)
                val onContainerRatio = CoverPalette.contrastRatio(safeOnContainer, containerBg)
                assertTrue(
                    "Selected text contrast failed for $colorName on $bgName container: $onContainerRatio",
                    onContainerRatio >= 4.5
                )
            }
        }
    }

    @Test
    fun miniPlayerProgressGeometryClampsFractionAndComputesTopEdgeOnlyLength() {
        assertEquals(0f, MiniPlayerProgressGeometry.clampedFraction(1000L, 0L), 0.0001f)
        assertEquals(0f, MiniPlayerProgressGeometry.clampedFraction(-500L, 1000L), 0.0001f)
        assertEquals(0f, MiniPlayerProgressGeometry.clampedFraction(0L, 1000L), 0.0001f)
        assertEquals(0.5f, MiniPlayerProgressGeometry.clampedFraction(500L, 1000L), 0.0001f)
        assertEquals(1f, MiniPlayerProgressGeometry.clampedFraction(1000L, 1000L), 0.0001f)
        assertEquals(1f, MiniPlayerProgressGeometry.clampedFraction(2500L, 1000L), 0.0001f)

        val width = 400f
        val height = 72f
        val desiredR = 22f
        val stroke = 3f
        val effR = MiniPlayerProgressGeometry.effectiveCornerRadiusPx(width, height, desiredR, stroke)
        assertEquals(22f, effR, 0.001f)
        val innerR = effR - stroke * 0.5f
        val expectedLength = (width - 2f * effR) + (PI * innerR).toFloat()
        val actualLength = MiniPlayerProgressGeometry.totalPathLengthPx(width, height, desiredR, stroke)
        assertEquals(expectedLength, actualLength, 0.01f)

        // Very tall desired radius clamps cleanly to half width / height
        val clampedR = MiniPlayerProgressGeometry.effectiveCornerRadiusPx(40f, 30f, 100f, 4f)
        assertEquals(18f, clampedR, 0.001f)
    }

    @Test
    fun waveformPartialHelperReportsEarlyFirstBarsAndPrefetchOrdersCurrentThenNext() {
        assertFalse(WaveformPartialHelper.shouldReportPartial(0, 0))
        assertFalse(WaveformPartialHelper.shouldReportPartial(1, 0))
        assertTrue(
            "First partial must fire at bucket ${WaveformPartialHelper.FIRST_PARTIAL_BUCKET}",
            WaveformPartialHelper.shouldReportPartial(WaveformPartialHelper.FIRST_PARTIAL_BUCKET, 0)
        )
        assertFalse(WaveformPartialHelper.shouldReportPartial(5, 2))
        assertTrue(WaveformPartialHelper.shouldReportPartial(22, 2))

        val peaks = FloatArray(WaveformPeaks.BUCKETS)
        assertNull(WaveformPartialHelper.buildPartialSnapshot(peaks, 2))
        peaks[0] = 0.25f
        peaks[1] = 0.50f
        val early = WaveformPartialHelper.buildPartialSnapshot(peaks, 2)
        assertNotNull(early)
        assertTrue(early!![1] > early[0])
        assertEquals(0f, early[2], 0.0001f)
        assertEquals(0f, early[early.lastIndex], 0.0001f)

        val ordered = WaveformPrefetchPlanner.orderedUncached(
            libraryUris = listOf("u1", "u2", "u3", "u4"),
            currentUri = "u3",
            nextUri = "u4",
            isCached = { it == "u1" }
        )
        assertEquals(listOf("u3", "u4", "u2"), ordered)
    }

    @Test
    fun benchmarkThreeMinuteStereoPeakScanAndNormalizeOnJvm() {
        // Synthetic 3-minute 44.1kHz stereo signal (15,876,000 interleaved samples)
        val totalSamples = 180 * 44_100 * 2
        val chunk = ShortArray(8192) { i ->
            (sin(i * 0.05) * 24_000.0).toInt().toShort()
        }
        val buckets = WaveformPeaks.BUCKETS
        val peaks = FloatArray(buckets)
        val perBucket = (totalSamples / buckets).toLong()
        val inv = 1f / 32768f

        var sampleIndex = 0L
        var nextBoundary = perBucket
        var currentBucket = 0
        var firstBarMs = -1L

        val startNs = System.nanoTime()
        while (sampleIndex < totalSamples) {
            val count = minOf(chunk.size.toLong(), totalSamples - sampleIndex).toInt()
            var k = 0
            while (k < count) {
                if (sampleIndex >= nextBoundary && currentBucket < buckets - 1) {
                    currentBucket++
                    nextBoundary += perBucket
                }
                val rem = if (currentBucket < buckets - 1) {
                    (nextBoundary - sampleIndex).coerceIn(1L, (count - k).toLong()).toInt()
                } else {
                    count - k
                }
                val end = k + rem
                var maxInChunk = (peaks[currentBucket] * 32768f).toInt()
                while (k < end) {
                    val s = chunk[k].toInt()
                    val a = if (s < 0) -s else s
                    if (a > maxInChunk) maxInChunk = a
                    k++
                }
                peaks[currentBucket] = (maxInChunk * inv).coerceAtMost(1.5f)
                sampleIndex += rem
            }
            if (firstBarMs < 0L && WaveformPartialHelper.shouldReportPartial(currentBucket, 0, buckets)) {
                val snap = WaveformPartialHelper.buildPartialSnapshot(peaks, currentBucket)
                if (snap != null) firstBarMs = (System.nanoTime() - startNs) / 1_000_000L
            }
        }
        val normalized = WaveformPeaks.normalize(peaks)
        val fullMs = (System.nanoTime() - startNs) / 1_000_000L
        println("ROUND5_JVM_WAVEFORM_BENCH: samples=$totalSamples firstBarMs=$firstBarMs fullMs=$fullMs ok=${normalized != null}")

        assertNotNull(normalized)
        assertEquals(buckets, normalized!!.size)
        assertTrue("Expected positive peak after normalization", normalized.all { it > 0.5f && abs(it) <= 1.0f })
        assertTrue("Pure-JVM first bar should be under 300ms, was ${firstBarMs}ms", firstBarMs in 0..300)
        assertTrue("Pure-JVM full 3-min peak scan should be under 2000ms, was ${fullMs}ms", fullMs < 2000)
    }
}
