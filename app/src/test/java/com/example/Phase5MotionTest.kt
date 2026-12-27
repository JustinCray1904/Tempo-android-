package com.example

import com.example.data.model.AnimationIntensity
import com.example.ui.motion.CoverBounds
import com.example.ui.motion.dragDeltaToExpandProgress
import com.example.ui.motion.lerpCoverBounds
import com.example.ui.motion.resolveExpandRelease
import com.example.ui.motion.resolveMotionConfig
import com.example.ui.motion.shouldShowFlyingCover
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase5MotionTest {

    @Test
    fun resolveMotionConfig_systemRemoveAnimationsDisablesMotion() {
        val cfg = resolveMotionConfig(
            performanceModeEnabled = false,
            requestedIntensity = AnimationIntensity.FLUID,
            ambientGlowEnabled = true,
            liveVisualizerEnabled = true,
            hapticsEnabled = true,
            systemAnimatorScale = 0f
        )
        assertTrue(cfg.systemReduced)
        assertFalse(cfg.enableSpringPhysics)
        assertFalse(cfg.enableAmbientMesh)
        assertFalse(cfg.enableVisualizer)
        assertEquals(0, cfg.tabTransitionDurationMs)
        assertEquals(0, cfg.coverCrossfadeMs)
        assertEquals(0, cfg.themeFadeDurationMs)
    }

    @Test
    fun resolveMotionConfig_performanceModeReducesMotionAndDisablesFades() {
        val cfg = resolveMotionConfig(
            performanceModeEnabled = true,
            requestedIntensity = AnimationIntensity.FLUID,
            ambientGlowEnabled = true,
            liveVisualizerEnabled = true,
            hapticsEnabled = false,
            systemAnimatorScale = 1f
        )
        assertFalse(cfg.systemReduced)
        assertTrue(cfg.performanceModeEnabled)
        assertFalse(cfg.enableSpringPhysics)
        assertFalse(cfg.enableAmbientMesh)
        assertFalse(cfg.enableVisualizer)
        assertEquals(90, cfg.tabTransitionDurationMs)
        assertEquals(0, cfg.coverCrossfadeMs)
        assertEquals(0, cfg.themeFadeDurationMs)
    }

    @Test
    fun resolveMotionConfig_fluidAndSubtleDurationsAreSnappy() {
        val fluid = resolveMotionConfig(
            performanceModeEnabled = false,
            requestedIntensity = AnimationIntensity.FLUID,
            ambientGlowEnabled = true,
            liveVisualizerEnabled = true,
            hapticsEnabled = true,
            systemAnimatorScale = 1f
        )
        assertTrue(fluid.enableSpringPhysics)
        assertEquals(200, fluid.tabTransitionDurationMs)
        assertEquals(180, fluid.coverCrossfadeMs)
        assertEquals(200, fluid.themeFadeDurationMs)

        val subtle = resolveMotionConfig(
            performanceModeEnabled = false,
            requestedIntensity = AnimationIntensity.SUBTLE,
            ambientGlowEnabled = true,
            liveVisualizerEnabled = true,
            hapticsEnabled = true,
            systemAnimatorScale = 1f
        )
        assertTrue(subtle.enableSpringPhysics)
        assertEquals(140, subtle.tabTransitionDurationMs)
        assertEquals(120, subtle.coverCrossfadeMs)
        assertEquals(140, subtle.themeFadeDurationMs)
    }

    @Test
    fun lerpCoverBounds_interpolatesAndClamps() {
        val mini = CoverBounds(left = 20f, top = 1800f, width = 120f, height = 120f)
        val full = CoverBounds(left = 180f, top = 300f, width = 720f, height = 720f)

        assertEquals(mini, lerpCoverBounds(mini, full, 0f))
        assertEquals(full, lerpCoverBounds(mini, full, 1f))
        assertEquals(mini, lerpCoverBounds(mini, full, -0.5f))
        assertEquals(full, lerpCoverBounds(mini, full, 1.5f))

        val mid = lerpCoverBounds(mini, full, 0.5f)
        assertEquals(100f, mid.left, 0.001f)
        assertEquals(1050f, mid.top, 0.001f)
        assertEquals(420f, mid.width, 0.001f)
        assertEquals(420f, mid.height, 0.001f)
    }

    @Test
    fun dragDeltaToExpandProgress_movesAndClampsProperly() {
        assertEquals(0.75f, dragDeltaToExpandProgress(1f, 250f, 1000f), 0.001f)
        assertEquals(0.5f, dragDeltaToExpandProgress(0.25f, -250f, 1000f), 0.001f)
        assertEquals(0f, dragDeltaToExpandProgress(0.1f, 400f, 1000f), 0.001f)
        assertEquals(1f, dragDeltaToExpandProgress(0.9f, -400f, 1000f), 0.001f)
    }

    @Test
    fun resolveExpandRelease_handlesThresholdsAndFlings() {
        // Slow drag from expanded
        assertTrue(resolveExpandRelease(progress = 0.85f, velocityY = 0f, wasExpanded = true))
        assertFalse(resolveExpandRelease(progress = 0.70f, velocityY = 0f, wasExpanded = true))

        // Slow drag from collapsed
        assertTrue(resolveExpandRelease(progress = 0.40f, velocityY = 0f, wasExpanded = false))
        assertFalse(resolveExpandRelease(progress = 0.25f, velocityY = 0f, wasExpanded = false))

        // Fast flings override position
        assertFalse(resolveExpandRelease(progress = 0.98f, velocityY = 900f, wasExpanded = true))
        assertTrue(resolveExpandRelease(progress = 0.10f, velocityY = -900f, wasExpanded = false))
    }

    @Test
    fun shouldShowFlyingCover_onlyMidTransitionWithValidBoundsAndMotion() {
        val mini = CoverBounds(left = 10f, top = 800f, width = 100f, height = 100f)
        val full = CoverBounds(left = 100f, top = 200f, width = 500f, height = 500f)
        val invalid = CoverBounds(left = 0f, top = 0f, width = 0f, height = 0f)

        assertTrue(shouldShowFlyingCover(0.5f, mini, full, animationsEnabled = true))
        assertFalse(shouldShowFlyingCover(0f, mini, full, animationsEnabled = true))
        assertFalse(shouldShowFlyingCover(1f, mini, full, animationsEnabled = true))
        assertFalse(shouldShowFlyingCover(0.5f, mini, full, animationsEnabled = false))
        assertFalse(shouldShowFlyingCover(0.5f, invalid, full, animationsEnabled = true))
        assertFalse(shouldShowFlyingCover(0.5f, null, full, animationsEnabled = true))
    }
}
