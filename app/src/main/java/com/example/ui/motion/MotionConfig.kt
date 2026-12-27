package com.example.ui.motion

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import com.example.data.model.AnimationIntensity

@Immutable
data class MotionConfig(
    val performanceModeEnabled: Boolean = false,
    val effectiveIntensity: AnimationIntensity = AnimationIntensity.FLUID,
    val enableAmbientMesh: Boolean = true,
    val enableVisualizer: Boolean = true,
    val enableHaptics: Boolean = true,
    val enableSpringPhysics: Boolean = true,
    val systemReduced: Boolean = false
) {
    fun <T> sheetSpec(): FiniteAnimationSpec<T> = when {
        performanceModeEnabled || effectiveIntensity == AnimationIntensity.REDUCED ->
            tween(durationMillis = 120, easing = FastOutSlowInEasing)
        effectiveIntensity == AnimationIntensity.SUBTLE ->
            tween(durationMillis = 160, easing = FastOutSlowInEasing)
        else ->
            spring(dampingRatio = 0.86f, stiffness = 620f)
    }

    fun <T> artworkSpec(): FiniteAnimationSpec<T> = when {
        performanceModeEnabled || effectiveIntensity == AnimationIntensity.REDUCED ->
            tween(durationMillis = 90, easing = FastOutSlowInEasing)
        effectiveIntensity == AnimationIntensity.SUBTLE ->
            tween(durationMillis = 140, easing = FastOutSlowInEasing)
        else ->
            spring(dampingRatio = 0.82f, stiffness = 540f)
    }

    fun <T> pillSpec(): FiniteAnimationSpec<T> = when {
        performanceModeEnabled || effectiveIntensity == AnimationIntensity.REDUCED ->
            tween(durationMillis = 80, easing = FastOutSlowInEasing)
        effectiveIntensity == AnimationIntensity.SUBTLE ->
            tween(durationMillis = 120, easing = FastOutSlowInEasing)
        else ->
            spring(dampingRatio = 0.84f, stiffness = 700f)
    }

    fun <T> pressSpec(): FiniteAnimationSpec<T> = when {
        performanceModeEnabled || effectiveIntensity == AnimationIntensity.REDUCED ->
            tween(durationMillis = 50)
        else ->
            spring(dampingRatio = 0.78f, stiffness = 850f)
    }

    val tabTransitionDurationMs: Int
        get() = when {
            systemReduced -> 0
            performanceModeEnabled || effectiveIntensity == AnimationIntensity.REDUCED -> 90
            effectiveIntensity == AnimationIntensity.SUBTLE -> 140
            else -> 200
        }

    val coverCrossfadeMs: Int
        get() = when {
            systemReduced || performanceModeEnabled || effectiveIntensity == AnimationIntensity.REDUCED -> 0
            effectiveIntensity == AnimationIntensity.SUBTLE -> 120
            else -> 180
        }

    val themeFadeDurationMs: Int
        get() = when {
            systemReduced || performanceModeEnabled || effectiveIntensity == AnimationIntensity.REDUCED -> 0
            effectiveIntensity == AnimationIntensity.SUBTLE -> 140
            else -> 200
        }

    fun tick(haptics: HapticFeedback) {
        if (enableHaptics) {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    fun confirm(haptics: HapticFeedback) {
        if (enableHaptics) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }
}

/**
 * Pure resolution helper (unit-tested) that guarantees Performance Mode
 * immediately overrides visual/motion cost across the entire app.
 */
fun resolveMotionConfig(
    performanceModeEnabled: Boolean,
    requestedIntensity: AnimationIntensity,
    ambientGlowEnabled: Boolean,
    liveVisualizerEnabled: Boolean,
    hapticsEnabled: Boolean,
    systemAnimatorScale: Float = 1f
): MotionConfig {
    val systemReduced = systemAnimatorScale <= 0.05f
    if (performanceModeEnabled || systemReduced) {
        return MotionConfig(
            performanceModeEnabled = performanceModeEnabled,
            effectiveIntensity = AnimationIntensity.REDUCED,
            enableAmbientMesh = false,
            enableVisualizer = false,
            enableHaptics = hapticsEnabled,
            enableSpringPhysics = false,
            systemReduced = systemReduced
        )
    }
    val allowRich = requestedIntensity != AnimationIntensity.REDUCED
    return MotionConfig(
        performanceModeEnabled = false,
        effectiveIntensity = requestedIntensity,
        enableAmbientMesh = ambientGlowEnabled && allowRich,
        enableVisualizer = liveVisualizerEnabled && allowRich,
        enableHaptics = hapticsEnabled,
        enableSpringPhysics = allowRich,
        systemReduced = false
    )
}

val LocalMotionConfig = staticCompositionLocalOf { MotionConfig() }

/**
 * Apple-style tactile press scale modifier that gently compresses cards/pills
 * under the user's thumb without blocking normal click handlers.
 */
fun Modifier.tempoPressScale(
    enabled: Boolean = true,
    targetScale: Float = 0.96f
): Modifier = composed {
    val motion = LocalMotionConfig.current
    if (!enabled || !motion.enableSpringPhysics) {
        return@composed this
    }
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (pressed) targetScale else 1f,
        animationSpec = motion.pressSpec(),
        label = "press_scale"
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .pointerInput(Unit) {
            detectTapGestures(
                onPress = {
                    pressed = true
                    tryAwaitRelease()
                    pressed = false
                }
            )
        }
}
