package com.example

import com.example.ui.motion.CoverBounds
import com.example.ui.motion.adjustedFlyingCornerRadiusPx
import com.example.ui.motion.miniPlayerContentAlpha
import com.example.ui.motion.morphCoverCornerRadiusDp
import com.example.ui.motion.nowPlayingControlsAlpha
import com.example.ui.motion.shouldShowFlyingCover
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase7TransitionTest {

    @Test
    fun miniAndNowPlayingAlphas_haveCleanNonOverlappingGap() {
        // Mini player content starts opaque and fades out completely by 0.28
        assertEquals(1f, miniPlayerContentAlpha(0f), 0.001f)
        assertTrue(miniPlayerContentAlpha(0.14f) in 0.45f..0.55f)
        assertEquals(0f, miniPlayerContentAlpha(0.28f), 0.001f)
        assertEquals(0f, miniPlayerContentAlpha(0.50f), 0.001f)

        // Now Playing controls stay completely invisible until 0.52 and finish by 0.94
        assertEquals(0f, nowPlayingControlsAlpha(0f), 0.001f)
        assertEquals(0f, nowPlayingControlsAlpha(0.28f), 0.001f)
        assertEquals(0f, nowPlayingControlsAlpha(0.52f), 0.001f)
        assertTrue(nowPlayingControlsAlpha(0.73f) in 0.45f..0.55f)
        assertEquals(1f, nowPlayingControlsAlpha(0.94f), 0.001f)
        assertEquals(1f, nowPlayingControlsAlpha(1f), 0.001f)
    }

    @Test
    fun morphCoverCornerRadius_interpolatesFromRoundedSquareToCircle() {
        val mini = 10f
        val full = 140f
        assertEquals(mini, morphCoverCornerRadiusDp(mini, full, 0f), 0.001f)
        assertEquals(75f, morphCoverCornerRadiusDp(mini, full, 0.5f), 0.001f)
        assertEquals(full, morphCoverCornerRadiusDp(mini, full, 1f), 0.001f)
    }

    @Test
    fun adjustedFlyingCornerRadiusPx_compensatesForScale() {
        val miniPx = 30f
        val fullWidthPx = 600f // full circle radius = 300px
        val scaleAtStart = 0.2f
        val unscaledStart = adjustedFlyingCornerRadiusPx(miniPx, fullWidthPx, progress = 0f, scale = scaleAtStart)
        // Rendered visual radius = unscaledStart * scaleAtStart == miniPx
        assertEquals(miniPx, unscaledStart * scaleAtStart, 0.01f)

        val scaleAtEnd = 1f
        val unscaledEnd = adjustedFlyingCornerRadiusPx(miniPx, fullWidthPx, progress = 1f, scale = scaleAtEnd)
        assertEquals(fullWidthPx * 0.5f, unscaledEnd * scaleAtEnd, 0.01f)
    }

    @Test
    fun shouldShowFlyingCover_handsOffCrisplyAtEnds() {
        val mini = CoverBounds(20f, 1800f, 120f, 120f)
        val full = CoverBounds(140f, 300f, 600f, 600f)
        assertFalse(shouldShowFlyingCover(0f, mini, full, animationsEnabled = true))
        assertTrue(shouldShowFlyingCover(0.1f, mini, full, animationsEnabled = true))
        assertTrue(shouldShowFlyingCover(0.95f, mini, full, animationsEnabled = true))
        assertFalse(shouldShowFlyingCover(0.97f, mini, full, animationsEnabled = true))
        assertFalse(shouldShowFlyingCover(1f, mini, full, animationsEnabled = true))
        assertFalse(shouldShowFlyingCover(0.5f, mini, full, animationsEnabled = false))
    }
}
