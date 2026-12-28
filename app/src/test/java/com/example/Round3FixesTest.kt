package com.example

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import com.example.data.model.Track
import com.example.playback.PlaybackQueueCoordinator
import com.example.ui.motion.miniPlayerExpandAlpha
import com.example.ui.motion.nowPlayingExpandContentAlpha
import com.example.ui.motion.nowPlayingExpandContentOffsetYPx
import com.example.ui.theme.CoverPalette
import com.example.ui.theme.circularRevealMaxRadius
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class Round3FixesTest {

    private fun sampleTracks() = listOf(
        Track("t1", "file:///music/1.mp3", "Song One", "Artist A", "Album 1", durationMs = 180_000L),
        Track("t2", "file:///music/2.mp3", "Song Two", "Artist B", "Album 1", durationMs = 200_000L),
        Track("t3", "file:///music/3.mp3", "Song Three", "Artist C", "Album 1", durationMs = 210_000L)
    )

    @Test
    fun activeQueueSnapshot_isCachedUntilMutated() {
        val coordinator = PlaybackQueueCoordinator()
        coordinator.setQueue(sampleTracks(), startIndex = 0, shuffle = false)

        val first = coordinator.activeQueue
        val second = coordinator.activeQueue
        assertSame(first, second)
        assertEquals(3, first.size)

        coordinator.removeAt(2)
        val afterMutation = coordinator.activeQueue
        assertNotSame(first, afterMutation)
        assertEquals(2, afterMutation.size)
        assertEquals(3, first.size) // Previous immutable snapshot untouched
    }

    @Test
    fun containerExpandHandoff_hasZeroOverlapAt30Percent() {
        assertEquals(1f, miniPlayerExpandAlpha(0f), 0.001f)
        assertTrue(miniPlayerExpandAlpha(0.15f) in 0.45f..0.55f)
        assertEquals(0f, miniPlayerExpandAlpha(0.30f), 0.001f)
        assertEquals(0f, miniPlayerExpandAlpha(0.60f), 0.001f)

        assertEquals(0f, nowPlayingExpandContentAlpha(0f), 0.001f)
        assertEquals(0f, nowPlayingExpandContentAlpha(0.29f), 0.001f)
        assertEquals(0f, nowPlayingExpandContentAlpha(0.30f), 0.001f)
        assertTrue(nowPlayingExpandContentAlpha(0.55f) > 0.40f)
        assertEquals(1f, nowPlayingExpandContentAlpha(0.85f), 0.001f)
        assertEquals(1f, nowPlayingExpandContentAlpha(1f), 0.001f)
    }

    @Test
    fun containerExpandRise_startsAtMaxRiseAndSettlesToZero() {
        val maxRise = 60f
        assertEquals(maxRise, nowPlayingExpandContentOffsetYPx(0f, maxRise), 0.001f)
        assertEquals(maxRise, nowPlayingExpandContentOffsetYPx(0.30f, maxRise), 0.001f)
        val mid = nowPlayingExpandContentOffsetYPx(0.65f, maxRise)
        assertTrue(mid > 0f && mid < maxRise)
        assertEquals(0f, nowPlayingExpandContentOffsetYPx(1f, maxRise), 0.001f)
    }

    @Test
    fun highlightedRowAndNavBar_meetWcagContrast() {
        val darkBg = Color(0xFF0A0A0F)
        val amber = Color(0xFFF5A623)
        val darkRowBg = CoverPalette.compositeOver(amber.copy(alpha = 0.15f), darkBg)
        val darkTitle = CoverPalette.ensureContrast(Color(0xFFF5F6FA), darkRowBg, 4.5)
        assertTrue(CoverPalette.contrastRatio(darkTitle, darkRowBg) >= 4.5)

        val lightBg = Color(0xFFFFFBF2)
        val lightRowBg = CoverPalette.compositeOver(amber.copy(alpha = 0.12f), lightBg)
        val lightTitle = CoverPalette.ensureContrast(Color(0xFF15171E), lightRowBg, 4.5)
        assertTrue(CoverPalette.contrastRatio(lightTitle, lightRowBg) >= 4.5)

        val navBarBg = Color(0xFF12131B)
        val inactiveNav = CoverPalette.ensureContrast(Color(0xFFA7AEC0), navBarBg, 4.5)
        assertTrue(CoverPalette.contrastRatio(inactiveNav, navBarBg) >= 4.5)
    }

    @Test
    fun circularRevealMaxRadius_coversFarthestCorner() {
        val r = circularRevealMaxRadius(width = 1080f, height = 2400f, origin = Offset(200f, 500f))
        val dx = 1080f - 200f
        val dy = 2400f - 500f
        val farthest = kotlin.math.hypot(dx, dy)
        assertEquals(farthest, r, 0.01f)
    }
}
