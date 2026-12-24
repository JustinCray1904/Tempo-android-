package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.example.ui.motion.LocalMotionConfig
import com.example.ui.theme.LocalTempoPalette
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Custom animated Sun emblem with radiant rays that gently rotate when active.
 */
@Composable
fun AnimatedSunIcon(
    isSelected: Boolean,
    tint: Color,
    modifier: Modifier = Modifier
) {
    val motion = LocalMotionConfig.current
    val rayAngle = if (isSelected && motion.enableSpringPhysics) {
        val transition = rememberInfiniteTransition(label = "sun_rays")
        val a by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(14000, easing = LinearEasing), RepeatMode.Restart),
            label = "sun_rot"
        )
        a
    } else 0f

    val scale by animateFloatAsState(
        targetValue = if (isSelected) 1.08f else 0.94f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "sun_scale"
    )

    Canvas(modifier = modifier.graphicsLayer { scaleX = scale; scaleY = scale }) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val coreR = size.minDimension * 0.22f
        val innerRayR = size.minDimension * 0.31f
        val outerRayR = size.minDimension * if (isSelected) 0.45f else 0.40f

        if (isSelected) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(tint.copy(alpha = 0.35f), Color.Transparent),
                    center = Offset(cx, cy),
                    radius = size.minDimension * 0.56f
                ),
                radius = size.minDimension * 0.56f,
                center = Offset(cx, cy)
            )
        }

        rotate(degrees = rayAngle, pivot = Offset(cx, cy)) {
            val rayCount = 8
            for (i in 0 until rayCount) {
                val rad = (i * (2 * PI / rayCount)).toFloat()
                drawLine(
                    color = tint,
                    start = Offset(cx + cos(rad) * innerRayR, cy + sin(rad) * innerRayR),
                    end = Offset(cx + cos(rad) * outerRayR, cy + sin(rad) * outerRayR),
                    strokeWidth = size.minDimension * 0.08f,
                    cap = StrokeCap.Round
                )
            }
        }
        drawCircle(color = tint, radius = coreR, center = Offset(cx, cy))
    }
}

/**
 * Custom animated Crescent Moon emblem with soft twinkling stars when active.
 */
@Composable
fun AnimatedMoonIcon(
    isSelected: Boolean,
    tint: Color,
    modifier: Modifier = Modifier
) {
    val motion = LocalMotionConfig.current
    val twinkle = if (isSelected && motion.enableSpringPhysics) {
        val transition = rememberInfiniteTransition(label = "moon_twinkle")
        val t by transition.animateFloat(
            initialValue = 0.4f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(tween(1500), RepeatMode.Reverse),
            label = "star_alpha"
        )
        t
    } else if (isSelected) 0.9f else 0.35f

    val tilt by animateFloatAsState(
        targetValue = if (isSelected) -14f else 0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "moon_tilt"
    )

    Canvas(modifier = modifier) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val r = size.minDimension * 0.30f

        if (isSelected) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(tint.copy(alpha = 0.28f), Color.Transparent),
                    center = Offset(cx, cy),
                    radius = size.minDimension * 0.56f
                ),
                radius = size.minDimension * 0.56f,
                center = Offset(cx, cy)
            )
        }

        rotate(degrees = tilt, pivot = Offset(cx, cy)) {
            val outer = Path().apply {
                addOval(androidx.compose.ui.geometry.Rect(cx - r, cy - r, cx + r, cy + r))
            }
            val cutout = Path().apply {
                val shiftX = r * 0.55f
                val shiftY = -r * 0.25f
                val cr = r * 0.85f
                addOval(androidx.compose.ui.geometry.Rect(cx + shiftX - cr, cy + shiftY - cr, cx + shiftX + cr, cy + shiftY + cr))
            }
            val crescent = Path.combine(PathOperation.Difference, outer, cutout)
            drawPath(path = crescent, color = tint)
        }

        // Tiny twinkling accent stars
        drawCircle(
            color = tint.copy(alpha = twinkle),
            radius = size.minDimension * 0.055f,
            center = Offset(cx + r * 0.78f, cy - r * 0.72f)
        )
        drawCircle(
            color = tint.copy(alpha = (1.3f - twinkle).coerceIn(0.25f, 1f)),
            radius = size.minDimension * 0.036f,
            center = Offset(cx + r * 1.12f, cy - r * 0.22f)
        )
    }
}

/**
 * Tactile horizontal Sun / Moon theme slider:
 * - Slide LEFT  -> Moon (Dark theme)
 * - Slide RIGHT -> Sun  (Light theme)
 * When Liquid Glass or System theme is active, NEITHER Dark nor Light is selected;
 * the slider thumb fades away so only the active Glass/System tile is highlighted.
 */
@Composable
fun SunMoonSliderToggle(
    selectedMode: com.example.data.model.TempoThemeMode,
    onSlideToDark: () -> Unit,
    onSlideToLight: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalTempoPalette.current
    val motion = LocalMotionConfig.current
    val haptics = LocalHapticFeedback.current

    val isDarkSelected = selectedMode == com.example.data.model.TempoThemeMode.DARK
    val isLightSelected = selectedMode == com.example.data.model.TempoThemeMode.LIGHT
    val hasSliderSelection = isDarkSelected || isLightSelected

    var dragProgress by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<Float?>(null) }
    val targetFraction = when {
        isLightSelected -> 1f
        isDarkSelected -> 0f
        else -> 0.5f
    }
    val animatedFraction by animateFloatAsState(
        targetValue = dragProgress ?: targetFraction,
        animationSpec = if (dragProgress != null) {
            spring(stiffness = Spring.StiffnessHigh)
        } else {
            spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow)
        },
        label = "sun_moon_slider_pos"
    )
    val thumbAlpha by animateFloatAsState(
        targetValue = if (hasSliderSelection || dragProgress != null) 1f else 0f,
        animationSpec = tween(220),
        label = "sun_moon_thumb_alpha"
    )

    val trackBg = if (palette.isLiquidGlass) {
        Brush.horizontalGradient(
            listOf(Color(0x5524254E), Color(0x448274CE), Color(0x55F6CE88))
        )
    } else {
        Brush.horizontalGradient(
            listOf(
                Color(0xFF171A2B).copy(alpha = if (palette.isLight) 0.16f else 0.96f),
                palette.primary.copy(alpha = if (palette.isLight) 0.22f else 0.26f)
            )
        )
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(58.dp)
            .clip(CircleShape)
            .background(trackBg)
            .border(
                1.dp,
                palette.cardBorderBrush(if (hasSliderSelection) palette.primary.copy(alpha = 0.55f) else null),
                CircleShape
            )
            .pointerInput(selectedMode) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        dragProgress = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        dragProgress = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                    },
                    onDragEnd = {
                        val finalP = dragProgress ?: targetFraction
                        dragProgress = null
                        if (finalP >= 0.5f && !isLightSelected) {
                            motion.confirm(haptics)
                            onSlideToLight()
                        } else if (finalP < 0.5f && !isDarkSelected) {
                            motion.confirm(haptics)
                            onSlideToDark()
                        }
                    },
                    onDragCancel = { dragProgress = null }
                )
            }
            .padding(4.dp)
    ) {
        val pillWidth = maxWidth / 2f
        val maxOffset = maxWidth - pillWidth

        // Direct tap left/right zones so choosing Dark or Light works even from neutral Glass/System
        Row(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .clip(CircleShape)
                    .clickable {
                        motion.confirm(haptics)
                        onSlideToDark()
                    },
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                AnimatedMoonIcon(
                    isSelected = false,
                    tint = if (palette.isLiquidGlass) Color.White.copy(alpha = 0.72f)
                    else if (palette.isLight) palette.inkSecondary else palette.inkMuted,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Dark",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (palette.isLiquidGlass) Color.White.copy(alpha = 0.78f)
                    else if (palette.isLight) palette.inkSecondary else palette.inkMuted
                )
            }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .clip(CircleShape)
                    .clickable {
                        motion.confirm(haptics)
                        onSlideToLight()
                    },
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                AnimatedSunIcon(
                    isSelected = false,
                    tint = if (palette.isLiquidGlass) Color.White.copy(alpha = 0.72f)
                    else if (palette.isLight) palette.inkMuted else palette.inkSecondary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Light",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (palette.isLiquidGlass) Color.White.copy(alpha = 0.78f)
                    else if (palette.isLight) palette.inkMuted else palette.inkSecondary
                )
            }
        }

        // Sliding luminous capsule thumb — completely hidden when Glass or System is active
        if (thumbAlpha > 0.02f) {
            val thumbTint = androidx.compose.ui.graphics.lerp(
                Color(0xFF282B54),
                Color(0xFFFFF8E6),
                animatedFraction
            )
            val thumbInk = androidx.compose.ui.graphics.lerp(
                Color(0xFFE0E7FF),
                Color(0xFF92400E),
                animatedFraction
            )
            Box(
                modifier = Modifier
                    .offset(x = maxOffset * animatedFraction)
                    .width(pillWidth)
                    .height(50.dp)
                    .graphicsLayer { alpha = thumbAlpha }
                    .shadow(
                        elevation = 10.dp * thumbAlpha,
                        shape = CircleShape,
                        ambientColor = if (animatedFraction > 0.5f) Color(0xFFF5A623) else Color(0xFF6B7CFF),
                        spotColor = if (animatedFraction > 0.5f) Color(0xFFF5A623) else Color(0xFF6B7CFF)
                    )
                    .clip(CircleShape)
                    .background(thumbTint)
                    .border(1.dp, Color.White.copy(alpha = 0.65f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (animatedFraction >= 0.5f) {
                        AnimatedSunIcon(
                            isSelected = true,
                            tint = Color(0xFFD98200),
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Light",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = thumbInk
                        )
                    } else {
                        AnimatedMoonIcon(
                            isSelected = true,
                            tint = Color(0xFFC7D2FE),
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Dark",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = thumbInk
                        )
                    }
                }
            }
        }
    }
}

/**
 * Circular cover artwork with a rich artwork-tinted shadow and a live radial bar
 * spectrum visualizer that smoothly disappears when paused.
 * Intentionally does NOT rotate the cover image.
 */
@Composable
fun TempoRadialArtworkVisualizer(
    artUri: String?,
    contentDescription: String,
    isPlaying: Boolean,
    audioEnergy: Float,
    audioModEnabled: Boolean,
    isCrossfading: Boolean,
    visualizerStrength: Float = 1.0f,
    visualizerBands: FloatArray? = null,
    artworkPrimary: Color = LocalTempoPalette.current.primary,
    artworkSecondary: Color = LocalTempoPalette.current.secondary,
    artworkShadow: Color = LocalTempoPalette.current.primary,
    coverArtBytes: ByteArray? = null,
    artworkRevision: Int = 0,
    contentZoom: Float = 1f,
    modifier: Modifier = Modifier
) {
    val palette = LocalTempoPalette.current
    val motion = LocalMotionConfig.current

    val vizVisibility by animateFloatAsState(
        targetValue = if (isPlaying && motion.enableVisualizer) 1f else 0f,
        animationSpec = tween(durationMillis = 180),
        label = "radial_viz_visibility"
    )

    val clampedStrength = visualizerStrength.coerceIn(0.2f, 2.0f)
    val beatDrivenTarget = if (isPlaying) {
        (0.08f + (audioEnergy * clampedStrength) * 1.1f).coerceIn(0.08f, 1.45f)
    } else 0f

    val smoothEnergy by animateFloatAsState(
        targetValue = beatDrivenTarget,
        animationSpec = tween(55),
        label = "radial_energy"
    )

    val artBeatScale = if (isPlaying && motion.enableVisualizer) {
        1f + (audioEnergy * clampedStrength * 0.036f).coerceIn(0f, 0.065f)
    } else 0.94f

    val artScale by animateFloatAsState(
        targetValue = artBeatScale,
        animationSpec = tween(75),
        label = "radial_art_scale"
    )

    val primaryBarColor = if (isCrossfading) palette.secondary else artworkPrimary
    val highlightBarColor = if (isCrossfading) palette.primaryHighlight else artworkSecondary

    val barCount = 64
    val smoothedBars = remember { FloatArray(barCount) }
    var bandRevision by remember { mutableIntStateOf(0) }

    LaunchedEffect(visualizerBands, isPlaying, clampedStrength) {
        val bands = visualizerBands
        val bandCount = bands?.size ?: 0
        for (i in 0 until barCount) {
            val target = if (isPlaying && bands != null && bandCount > 0) {
                // Symmetric left/right mirrored arc from 12 o'clock (0f) to 6 o'clock (1f),
                // distributing bass/mid/treble evenly so top-center pulses dynamically instead of flatlining.
                val circleFrac = i.toFloat() / barCount.toFloat()
                val symFrac = if (circleFrac <= 0.5f) circleFrac * 2f else (1f - circleFrac) * 2f
                val activeSpan = (bandCount - 2).coerceAtLeast(1).toFloat()
                val pos = 1f + symFrac * activeSpan
                val i0 = pos.toInt().coerceIn(0, bandCount - 1)
                val i1 = (i0 + 1).coerceIn(0, bandCount - 1)
                val frac = pos - pos.toInt()
                val mainBand = bands[i0] * (1f - frac) + bands[i1] * frac
                val harmonicIdx = ((bandCount * 0.38f).toInt() + (i % (bandCount / 2).coerceAtLeast(1))).coerceIn(0, bandCount - 1)
                val blended = mainBand * 0.78f + bands[harmonicIdx] * 0.22f
                val shaped = if (blended > 0.001f) {
                    Math.pow((blended * 1.18f * clampedStrength).toDouble(), 0.78).toFloat()
                } else 0f
                shaped.coerceIn(0f, 1.32f)
            } else {
                0f
            }
            val prev = smoothedBars[i]
            val lerpRate = if (target > prev) {
                com.example.playback.TempoDspMath.SimpleFftBars.ATTACK_LERP
            } else {
                com.example.playback.TempoDspMath.SimpleFftBars.DECAY_LERP
            }
            smoothedBars[i] = prev + (target - prev) * lerpRate
        }
        bandRevision++
    }

    Box(
        modifier = modifier.aspectRatio(1f),
        contentAlignment = Alignment.Center
    ) {
        if (vizVisibility > 0.01f) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                @Suppress("UNUSED_VARIABLE")
                val rev = bandRevision
                val center = Offset(size.width / 2f, size.height / 2f)
                val minSide = size.minDimension
                val discRadius = minSide * 0.34f
                val baseBarStart = discRadius + 10.dp.toPx()
                val maxBarLen = ((minSide / 2f) - baseBarStart - 4.dp.toPx()).coerceAtLeast(10.dp.toPx())

                if (motion.enableAmbientMesh) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                primaryBarColor.copy(
                                    alpha = ((0.28f * smoothEnergy) + if (audioModEnabled) 0.12f else 0f).coerceIn(0f, 0.58f) * vizVisibility
                                ),
                                Color.Transparent
                            ),
                            center = center,
                            radius = minSide * 0.50f
                        ),
                        radius = minSide * 0.50f,
                        center = center
                    )
                }

                // 64 bold rounded radial bars with a crisp 10dp breathing gap around the circular cover
                val strokeW = 4.2.dp.toPx()
                val glowStrokeW = 7.0.dp.toPx()

                for (i in 0 until barCount) {
                    val angleRad = (i.toFloat() / barCount) * (2f * PI).toFloat() - (PI / 2f).toFloat()
                    val cosA = cos(angleRad)
                    val sinA = sin(angleRad)

                    val prevNeighbor = smoothedBars[(i - 1 + barCount) % barCount]
                    val nextNeighbor = smoothedBars[(i + 1) % barCount]
                    val bandMag = (prevNeighbor * 0.18f + smoothedBars[i] * 0.64f + nextNeighbor * 0.18f)
                        .coerceIn(0f, 1.32f)

                    val restingBase = if (isPlaying) 0.15f else 0f
                    val len = (maxBarLen * (restingBase + bandMag * 0.85f) * vizVisibility)
                        .coerceIn(0f, maxBarLen.coerceAtLeast(6.dp.toPx()))
                    if (len < 1f) continue

                    val start = Offset(center.x + cosA * baseBarStart, center.y + sinA * baseBarStart)
                    val end = Offset(center.x + cosA * (baseBarStart + len), center.y + sinA * (baseBarStart + len))

                    val ratio = (len / maxBarLen.coerceAtLeast(1f)).coerceIn(0f, 1f)
                    val barColor = androidx.compose.ui.graphics.lerp(primaryBarColor, highlightBarColor, ratio)

                    drawLine(
                        color = barColor.copy(alpha = (0.14f + 0.18f * ratio) * vizVisibility),
                        start = start,
                        end = end,
                        strokeWidth = glowStrokeW,
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = barColor.copy(alpha = (0.72f + 0.28f * ratio) * vizVisibility),
                        start = start,
                        end = end,
                        strokeWidth = strokeW,
                        cap = StrokeCap.Round
                    )
                }
            }
        }

        Canvas(
            modifier = Modifier
                .fillMaxSize(0.84f)
                .graphicsLayer {
                    scaleX = artScale
                    scaleY = artScale
                }
        ) {
            val center = Offset(size.width / 2f, size.height / 2f + 6.dp.toPx())
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.Black.copy(alpha = if (palette.isLight) 0.28f else 0.55f),
                        artworkShadow.copy(alpha = if (palette.isLight) 0.22f else 0.36f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = size.minDimension * 0.50f
                ),
                radius = size.minDimension * 0.50f,
                center = center
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize(0.68f)
                .graphicsLayer {
                    scaleX = artScale
                    scaleY = artScale
                }
                .shadow(
                    elevation = if (isPlaying) 28.dp else 18.dp,
                    shape = CircleShape,
                    ambientColor = artworkShadow.copy(alpha = 0.65f),
                    spotColor = artworkShadow.copy(alpha = 0.72f)
                )
                .clip(CircleShape)
                .border(
                    width = 2.dp,
                    brush = palette.cardBorderBrush(if (audioModEnabled) artworkPrimary else null),
                    shape = CircleShape
                )
        ) {
            TempoArtwork(
                artUri = artUri,
                contentDescription = contentDescription,
                cornerRadius = 999.dp,
                artBytes = coverArtBytes,
                revision = artworkRevision,
                contentZoom = contentZoom,
                modifier = Modifier.fillMaxSize()
            )
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawCircle(
                    brush = Brush.linearGradient(
                        colors = listOf(Color.White.copy(alpha = 0.16f), Color.Transparent, Color.Black.copy(alpha = 0.14f)),
                        start = Offset.Zero,
                        end = Offset(size.width, size.height)
                    )
                )
            }
        }
    }
}

/**
 * Animated favorite heart button with bouncy overshoot pop & radial burst particles
 * when transitioned to favorited.
 */
@Composable
fun AnimatedFavoriteHeartButton(
    isFavorite: Boolean,
    onToggle: () -> Unit,
    activeTint: Color = LocalTempoPalette.current.primary,
    inactiveTint: Color = LocalTempoPalette.current.inkMuted,
    iconSize: androidx.compose.ui.unit.Dp = 24.dp,
    modifier: Modifier = Modifier
) {
    val motion = LocalMotionConfig.current
    val haptics = LocalHapticFeedback.current

    val popScale = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(1f) }
    val burstProgress = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(0f) }
    var previousFav by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(isFavorite) }

    androidx.compose.runtime.LaunchedEffect(isFavorite) {
        if (isFavorite && !previousFav) {
            previousFav = true
            kotlinx.coroutines.coroutineScope {
                launch {
                    popScale.snapTo(0.68f)
                    popScale.animateTo(1.32f, animationSpec = tween(durationMillis = 130))
                    popScale.animateTo(
                        targetValue = 1f,
                        animationSpec = if (motion.enableSpringPhysics) {
                            spring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessMedium
                            )
                        } else {
                            tween(durationMillis = 140)
                        }
                    )
                }
                launch {
                    burstProgress.snapTo(0.05f)
                    burstProgress.animateTo(1f, animationSpec = tween(durationMillis = 380))
                    burstProgress.snapTo(0f)
                }
            }
        } else if (!isFavorite && previousFav) {
            previousFav = false
            popScale.snapTo(0.76f)
            popScale.animateTo(1.12f, tween(durationMillis = 100))
            popScale.animateTo(
                targetValue = 1f,
                animationSpec = if (motion.enableSpringPhysics) {
                    spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMedium
                    )
                } else {
                    tween(durationMillis = 120)
                }
            )
        } else {
            previousFav = isFavorite
        }
    }

    androidx.compose.material3.IconButton(
        onClick = {
            motion.tick(haptics)
            onToggle()
        },
        modifier = modifier
    ) {
        Box(contentAlignment = Alignment.Center) {
            val bp = burstProgress.value
            if (bp > 0.01f && bp < 0.99f) {
                Canvas(modifier = Modifier.size(iconSize * 1.9f)) {
                    val alpha = (1f - bp).coerceIn(0f, 1f)
                    val ringRadius = (size.minDimension * 0.28f) + (size.minDimension * 0.26f * bp)
                    drawCircle(
                        color = activeTint.copy(alpha = alpha * 0.55f),
                        radius = ringRadius,
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = (3.dp.toPx() * (1f - bp * 0.6f)))
                    )
                    val center = Offset(size.width / 2f, size.height / 2f)
                    for (i in 0 until 6) {
                        val angle = (i * (2 * PI / 6.0)).toFloat()
                        val dist = ringRadius * 1.15f
                        drawCircle(
                            color = activeTint.copy(alpha = alpha * 0.85f),
                            radius = 2.2.dp.toPx() * (1f - bp * 0.5f),
                            center = Offset(center.x + cos(angle) * dist, center.y + sin(angle) * dist)
                        )
                    }
                }
            }
            Icon(
                imageVector = if (isFavorite) {
                    Icons.Rounded.Favorite
                } else {
                    Icons.Rounded.FavoriteBorder
                },
                contentDescription = if (isFavorite) "Remove favorite" else "Add to favorites",
                tint = if (isFavorite) activeTint else inactiveTint,
                modifier = Modifier
                    .size(iconSize)
                    .graphicsLayer {
                        scaleX = popScale.value
                        scaleY = popScale.value
                    }
            )
        }
    }
}
