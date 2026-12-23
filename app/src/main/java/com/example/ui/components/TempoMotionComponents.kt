package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.AudioModParams
import com.example.data.model.formatDuration
import com.example.ui.motion.LocalMotionConfig
import com.example.ui.theme.LocalTempoPalette
import com.example.ui.theme.MonoTimeStyle
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Root themed backdrop:
 * - If [customBgBitmap] is provided (user custom background image): renders it full-bleed
 *   with a crisp readability veil, completely ignoring the playing song's artwork colors.
 * - Else if [artworkPalette] is active: smoothly tints the WHOLE app background using
 *   colors extracted from the currently playing song's artwork.
 * - Otherwise: crisp Dark / Light surface or luminous Apple Liquid Glass orbs.
 */
@Composable
fun TempoAppBackdrop(
    modifier: Modifier = Modifier,
    artworkPalette: com.example.ui.theme.ArtworkPalette? = null,
    customBgBitmap: androidx.compose.ui.graphics.ImageBitmap? = null
) {
    val palette = LocalTempoPalette.current
    val motion = LocalMotionConfig.current

    // 1. User-selected custom background image takes precedence on whole-app background
    if (customBgBitmap != null) {
        Box(modifier = modifier.background(palette.background)) {
            androidx.compose.foundation.Image(
                bitmap = customBgBitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            // Theme-matched readability veil so cards and text always stay crisp
            val veilAlphaTop = if (palette.isLight) 0.56f else if (palette.isLiquidGlass) 0.34f else 0.52f
            val veilAlphaBot = if (palette.isLight) 0.72f else if (palette.isLiquidGlass) 0.44f else 0.72f
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                palette.background.copy(alpha = veilAlphaTop),
                                palette.background.copy(alpha = (veilAlphaTop + veilAlphaBot) * 0.5f),
                                palette.background.copy(alpha = veilAlphaBot)
                            )
                        )
                    )
            )
        }
        return
    }

    // 2. Non-Liquid-Glass themes tinted dynamically by playing song artwork colors (if any)
    if (!palette.isLiquidGlass) {
        if (artworkPalette == null) {
            Box(modifier = modifier.background(palette.background))
            return
        }
        val tintStrength = if (palette.isLight) 0.24f else 0.42f
        val topTint = androidx.compose.ui.graphics.lerp(palette.background, artworkPalette.primary, tintStrength * 0.65f)
        val botTint = androidx.compose.ui.graphics.lerp(palette.background, artworkPalette.secondary, tintStrength * 0.55f)
        Box(modifier = modifier.background(Brush.verticalGradient(listOf(topTint, palette.background, botTint)))) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(artworkPalette.primary.copy(alpha = tintStrength * 0.85f), Color.Transparent),
                        center = Offset(w * 0.18f, h * 0.10f),
                        radius = w * 0.90f
                    ),
                    center = Offset(w * 0.18f, h * 0.10f),
                    radius = w * 0.90f
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(artworkPalette.secondary.copy(alpha = tintStrength * 0.65f), Color.Transparent),
                        center = Offset(w * 0.86f, h * 0.78f),
                        radius = w * 0.86f
                    ),
                    center = Offset(w * 0.86f, h * 0.78f),
                    radius = w * 0.86f
                )
            }
        }
        return
    }

    // 3. Liquid Glass theme — harmonizes frosted orbs with playing track artwork palette when playing
    val orbA = artworkPalette?.primary ?: Color(0xFFA7B8FF)
    val orbB = artworkPalette?.secondary ?: Color(0xFFE7A2D9)
    val orbC = artworkPalette?.glow ?: Color(0xFF9EA5FF)
    val baseTop = if (artworkPalette != null) {
        androidx.compose.ui.graphics.lerp(Color(0xFF45467A), artworkPalette.backdropTop, 0.58f)
    } else Color(0xFF5C60A6)
    val baseMid = if (artworkPalette != null) {
        androidx.compose.ui.graphics.lerp(Color(0xFF5B5190), artworkPalette.primary, 0.34f)
    } else Color(0xFF7D6FB8)
    val baseBot = if (artworkPalette != null) {
        androidx.compose.ui.graphics.lerp(Color(0xFF3E3B6E), artworkPalette.backdropBottom, 0.62f)
    } else Color(0xFF5A5294)

    if (!motion.enableAmbientMesh) {
        Canvas(
            modifier = modifier.background(Brush.verticalGradient(listOf(baseTop, baseMid, baseBot)))
        ) {
            val w = size.width
            val h = size.height
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(orbA.copy(alpha = 0.64f), Color.Transparent),
                    center = Offset(w * 0.18f, h * 0.12f),
                    radius = w * 0.92f
                ),
                center = Offset(w * 0.18f, h * 0.12f),
                radius = w * 0.92f
            )
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(orbB.copy(alpha = 0.54f), Color.Transparent),
                    center = Offset(w * 0.88f, h * 0.34f),
                    radius = w * 0.86f
                ),
                center = Offset(w * 0.88f, h * 0.34f),
                radius = w * 0.86f
            )
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(orbC.copy(alpha = 0.50f), Color.Transparent),
                    center = Offset(w * 0.25f, h * 0.82f),
                    radius = w * 0.92f
                ),
                center = Offset(w * 0.25f, h * 0.82f),
                radius = w * 0.92f
            )
        }
        return
    }

    val transition = rememberInfiniteTransition(label = "liquid_glass_bg")
    val breathe by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 12000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "glass_breathe"
    )

    Canvas(
        modifier = modifier.background(Brush.verticalGradient(listOf(baseTop, baseMid, baseBot)))
    ) {
        val w = size.width
        val h = size.height

        drawCircle(
            brush = Brush.radialGradient(
                listOf(orbA.copy(alpha = 0.58f + 0.08f * breathe), Color.Transparent),
                center = Offset(w * 0.16f, h * 0.12f),
                radius = w * (0.94f + 0.04f * breathe)
            ),
            center = Offset(w * 0.16f, h * 0.12f),
            radius = w * (0.94f + 0.04f * breathe)
        )

        drawCircle(
            brush = Brush.radialGradient(
                listOf(orbB.copy(alpha = 0.48f + 0.10f * (1f - breathe)), Color.Transparent),
                center = Offset(w * 0.88f, h * 0.30f),
                radius = w * 0.88f
            ),
            center = Offset(w * 0.88f, h * 0.30f),
            radius = w * 0.88f
        )

        drawCircle(
            brush = Brush.radialGradient(
                listOf(orbC.copy(alpha = 0.50f), Color.Transparent),
                center = Offset(w * 0.24f, h * 0.82f),
                radius = w * 0.96f
            ),
            center = Offset(w * 0.24f, h * 0.82f),
            radius = w * 0.96f
        )

        // Frosted diagonal specular light veil across top-left rim
        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.18f),
                    Color.White.copy(alpha = 0.03f),
                    Color.White.copy(alpha = 0.08f)
                ),
                start = Offset.Zero,
                end = Offset(w, h)
            )
        )
    }
}

/**
 * Apple-style spring-animated sliding capsule segmented control.
 */
@Composable
fun SlidingCapsuleControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    accentColor: Color = LocalTempoPalette.current.primary,
    containerColor: Color = LocalTempoPalette.current.surface,
    activePillColor: Color = LocalTempoPalette.current.surfaceHigh,
    testTagPrefix: String = "segment"
) {
    val palette = LocalTempoPalette.current
    val motion = LocalMotionConfig.current
    val haptics = LocalHapticFeedback.current
    val count = options.size.coerceAtLeast(1)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(containerColor)
            .border(1.dp, palette.cardBorderBrush(), RoundedCornerShape(14.dp))
            .padding(4.dp)
    ) {
        val segmentWidth = maxWidth / count
        val targetOffset = segmentWidth * selectedIndex.coerceIn(0, count - 1)
        val animatedOffset by animateDpAsState(
            targetValue = targetOffset,
            animationSpec = motion.pillSpec(),
            label = "capsule_offset"
        )

        // Sliding capsule pill
        Box(
            modifier = Modifier
                .offset(x = animatedOffset)
                .width(segmentWidth)
                .fillMaxHeight()
                .clip(RoundedCornerShape(10.dp))
                .background(activePillColor)
                .border(1.dp, accentColor.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
        )

        Row(modifier = Modifier.fillMaxSize()) {
            options.forEachIndexed { index, label ->
                val selected = index == selectedIndex
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            if (!selected) {
                                motion.tick(haptics)
                                onSelect(index)
                            }
                        }
                        .testTag("${testTagPrefix}_${label.lowercase().replace(' ', '_')}"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                        ),
                        color = if (selected) palette.inkPrimary else palette.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Artwork-reactive ambient gradient blob backdrop for Now Playing.
 * Intentionally stationary (NO rotation) — smoothly breathes in intensity
 * when music plays and blends the extracted colors from the current song's artwork.
 */
@Composable
fun AmbientMeshBackdrop(
    isPlaying: Boolean,
    primaryGlow: Color = LocalTempoPalette.current.primary,
    secondaryGlow: Color = LocalTempoPalette.current.secondary,
    modifier: Modifier = Modifier
) {
    val palette = LocalTempoPalette.current
    val motion = LocalMotionConfig.current

    val baseAlpha = if (palette.isLight) 0.34f else if (palette.isLiquidGlass) 0.48f else 0.44f

    if (!motion.enableAmbientMesh) {
        Canvas(modifier = modifier) {
            val w = size.width
            val h = size.height
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(primaryGlow.copy(alpha = baseAlpha * 0.90f), Color.Transparent),
                    center = Offset(w * 0.50f, h * 0.38f),
                    radius = w * 0.88f
                ),
                center = Offset(w * 0.50f, h * 0.38f),
                radius = w * 0.88f
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(secondaryGlow.copy(alpha = baseAlpha * 0.65f), Color.Transparent),
                    center = Offset(w * 0.82f, h * 0.22f),
                    radius = w * 0.68f
                ),
                center = Offset(w * 0.82f, h * 0.22f),
                radius = w * 0.68f
            )
        }
        return
    }

    val glowAlpha by animateFloatAsState(
        targetValue = if (isPlaying) baseAlpha else baseAlpha * 0.62f,
        animationSpec = motion.artworkSpec(),
        label = "mesh_alpha"
    )

    val transition = rememberInfiniteTransition(label = "ambient_blob_breathe")
    val pulse by transition.animateFloat(
        initialValue = 0.95f,
        targetValue = 1.07f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isPlaying) 5200 else 9000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "blob_pulse"
    )

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height

        // Stationary centered artwork-colored halo behind the circular cover (zero rotation)
        val mainCenter = Offset(w * 0.50f, h * 0.38f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(primaryGlow.copy(alpha = glowAlpha), Color.Transparent),
                center = mainCenter,
                radius = w * 0.90f * pulse
            ),
            center = mainCenter,
            radius = w * 0.90f * pulse
        )

        // Subtle secondary artwork tone anchored upper-right
        val accentCenter = Offset(w * 0.82f, h * 0.22f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(secondaryGlow.copy(alpha = glowAlpha * 0.78f), Color.Transparent),
                center = accentCenter,
                radius = w * 0.72f
            ),
            center = accentCenter,
            radius = w * 0.72f
        )

        // Lower balanced artwork wash anchoring the controls cleanly
        val lowerCenter = Offset(w * 0.22f, h * 0.70f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(secondaryGlow.copy(alpha = glowAlpha * 0.56f), Color.Transparent),
                center = lowerCenter,
                radius = w * 0.78f
            ),
            center = lowerCenter,
            radius = w * 0.78f
        )
    }
}

/**
 * Animated 3-bar equalizer indicator for the active track row and mini player.
 */
@Composable
fun AnimatedEqualizerBars(
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    color: Color = LocalTempoPalette.current.primary
) {
    val motion = LocalMotionConfig.current
    if (!isPlaying || !motion.enableSpringPhysics) {
        Canvas(modifier = modifier.size(16.dp)) {
            val barW = size.width / 5f
            val heights = if (isPlaying) floatArrayOf(0.55f, 0.90f, 0.65f) else floatArrayOf(0.28f, 0.42f, 0.28f)
            heights.forEachIndexed { idx, frac ->
                val h = size.height * frac
                drawRoundRect(
                    color = color,
                    topLeft = Offset(idx * barW * 1.9f, size.height - h),
                    size = Size(barW, h),
                    cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                )
            }
        }
        return
    }

    val transition = rememberInfiniteTransition(label = "eq_bars")
    val p1 by transition.animateFloat(
        initialValue = 0.25f, targetValue = 0.95f,
        animationSpec = infiniteRepeatable(tween(420), RepeatMode.Reverse), label = "b1"
    )
    val p2 by transition.animateFloat(
        initialValue = 0.90f, targetValue = 0.30f,
        animationSpec = infiniteRepeatable(tween(520), RepeatMode.Reverse), label = "b2"
    )
    val p3 by transition.animateFloat(
        initialValue = 0.40f, targetValue = 0.85f,
        animationSpec = infiniteRepeatable(tween(380), RepeatMode.Reverse), label = "b3"
    )

    Canvas(modifier = modifier.size(16.dp)) {
        val barW = size.width / 5f
        val values = floatArrayOf(p1, p2, p3)
        values.forEachIndexed { idx, frac ->
            val h = size.height * frac
            drawRoundRect(
                color = color,
                topLeft = Offset(idx * barW * 1.9f, size.height - h),
                size = Size(barW, h),
                cornerRadius = CornerRadius(barW / 2f, barW / 2f)
            )
        }
    }
}

/**
 * Apple Music-style liquid scrubber: slim hairline at rest that expands cleanly
 * when touched/dragged, accompanied by a floating tabular-mono timecode pill.
 */
@Composable
fun TempoLiquidScrubber(
    positionMs: Long,
    durationMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    activeColor: Color = LocalTempoPalette.current.primary,
    showTimestamps: Boolean = true
) {
    val palette = LocalTempoPalette.current
    val motion = LocalMotionConfig.current
    val haptics = LocalHapticFeedback.current
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var trackWidthPx by remember { mutableFloatStateOf(1f) }

    val rawFraction = if (durationMs > 0L) {
        (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val displayFraction = if (isDragging) dragFraction else rawFraction
    val displayMs = if (isDragging) (dragFraction * durationMs).toLong() else positionMs

    val trackHeight by animateDpAsState(
        targetValue = if (isDragging) 11.dp else 5.dp,
        animationSpec = motion.pillSpec(),
        label = "scrubber_height"
    )
    val thumbScale by animateFloatAsState(
        targetValue = if (isDragging) 1f else 0f,
        animationSpec = motion.pillSpec(),
        label = "scrubber_thumb"
    )

    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
        ) {
            androidx.compose.animation.AnimatedVisibility(
                visible = isDragging && durationMs > 0L,
                enter = fadeIn(tween(120)) + scaleIn(initialScale = 0.85f),
                exit = fadeOut(tween(120)) + scaleOut(targetScale = 0.85f),
                modifier = Modifier.align(Alignment.Center)
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = palette.surfaceHigh,
                    border = BorderStroke(1.dp, activeColor.copy(alpha = 0.35f))
                ) {
                    Text(
                        text = formatDuration(displayMs),
                        style = MonoTimeStyle,
                        color = activeColor,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp)
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .onSizeChanged { trackWidthPx = it.width.coerceAtLeast(1).toFloat() }
                .pointerInput(durationMs) {
                    detectTapGestures { offset ->
                        if (durationMs > 0L) {
                            val f = (offset.x / trackWidthPx).coerceIn(0f, 1f)
                            motion.tick(haptics)
                            onSeek((f * durationMs).toLong())
                        }
                    }
                }
                .pointerInput(durationMs) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            if (durationMs > 0L) {
                                isDragging = true
                                dragFraction = (offset.x / trackWidthPx).coerceIn(0f, 1f)
                                motion.tick(haptics)
                            }
                        },
                        onDragEnd = {
                            if (isDragging && durationMs > 0L) {
                                onSeek((dragFraction * durationMs).toLong())
                            }
                            isDragging = false
                        },
                        onDragCancel = { isDragging = false },
                        onHorizontalDrag = { change, _ ->
                            if (durationMs > 0L) {
                                change.consume()
                                dragFraction = (change.position.x / trackWidthPx).coerceIn(0f, 1f)
                            }
                        }
                    )
                }
                .testTag("playback_scrubber"),
            contentAlignment = Alignment.Center
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(trackHeight)
            ) {
                val r = size.height / 2f
                drawRoundRect(
                    color = palette.inkPrimary.copy(alpha = if (palette.isLight) 0.14f else 0.18f),
                    cornerRadius = CornerRadius(r, r)
                )
                val fillW = size.width * displayFraction
                if (fillW > 0f) {
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(activeColor, palette.primaryHighlight)
                        ),
                        size = Size(fillW, size.height),
                        cornerRadius = CornerRadius(r, r)
                    )
                }
                if (thumbScale > 0.02f) {
                    drawCircle(
                        color = if (palette.isLight) palette.surface else palette.inkPrimary,
                        radius = (size.height * 0.72f) * thumbScale,
                        center = Offset(fillW.coerceIn(r, size.width - r), size.height / 2f)
                    )
                }
            }
        }

        if (showTimestamps) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = formatDuration(displayMs),
                    style = MonoTimeStyle,
                    color = if (isDragging) activeColor else palette.inkSecondary
                )
                val remaining = (durationMs - displayMs).coerceAtLeast(0L)
                Text(
                    text = if (durationMs > 0L) "-${formatDuration(remaining)}" else "0:00",
                    style = MonoTimeStyle,
                    color = palette.inkMuted
                )
            }
        }
    }
}

/**
 * Reactive Audio Mod studio ribbon visualizer responding live to audio energy
 * AND DSP settings (Daycore slows phase, Reverb widens halo, Bass boosts lows).
 */
@Composable
fun TempoVisualizerRibbon(
    params: AudioModParams,
    audioEnergy: Float,
    isPlaying: Boolean,
    accentColor: Color,
    modifier: Modifier = Modifier,
    ribbonHeight: Dp = 68.dp
) {
    val palette = LocalTempoPalette.current
    val motion = LocalMotionConfig.current

    if (!motion.enableVisualizer) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(ribbonHeight)
                .clip(RoundedCornerShape(16.dp))
                .background(palette.surface)
                .border(1.dp, palette.cardBorderBrush(), RoundedCornerShape(16.dp)),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.75f)
                    .height(2.dp)
                    .background(
                        if (params.enabled) accentColor.copy(alpha = 0.75f) else palette.inkMuted.copy(alpha = 0.35f),
                        CircleShape
                    )
            )
            Text(
                text = if (motion.performanceModeEnabled) "Visualizer paused • Performance Mode" else "Visualizer paused",
                style = MaterialTheme.typography.labelSmall,
                color = palette.inkMuted,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 6.dp)
            )
        }
        return
    }

    val speedFactor = params.speedRatio.coerceIn(0.5f, 2f)
    val transition = rememberInfiniteTransition(label = "mod_viz")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = (2600f / speedFactor).roundToInt().coerceIn(1100, 5200),
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "viz_phase"
    )

    val ampTarget = when {
        !isPlaying -> 0.14f
        params.enabled -> (0.34f + audioEnergy * 0.72f + params.bassBoostAmount / 350f).coerceIn(0.2f, 1f)
        else -> (0.22f + audioEnergy * 0.45f).coerceIn(0.18f, 0.75f)
    }
    val smoothAmp by animateFloatAsState(
        targetValue = ampTarget,
        animationSpec = tween(160),
        label = "viz_amp"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(ribbonHeight)
            .clip(RoundedCornerShape(16.dp))
            .background(
                Brush.verticalGradient(
                    listOf(palette.surfaceHigh.copy(alpha = 0.52f), palette.background.copy(alpha = 0.36f))
                )
            )
            .border(
                1.dp,
                palette.cardBorderBrush(if (params.enabled) accentColor else null),
                RoundedCornerShape(16.dp)
            )
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp)) {
            val midY = size.height / 2f
            val reverbSpread = (params.reverbAmount / 100f)
            val echoTrails = if (params.echoAmount > 10 && params.enabled) 2 else if (reverbSpread > 0.12f && params.enabled) 1 else 0
            val bassWeight = 1f + (params.bassBoostAmount / 100f) * 0.5f

            for (trail in echoTrails downTo 1) {
                val path = Path()
                val lag = trail * (0.55f + reverbSpread * 0.6f)
                val alpha = (0.32f / trail) * if (params.enabled) 1f else 0.4f
                val steps = 48
                for (i in 0..steps) {
                    val x = (i.toFloat() / steps) * size.width
                    val env = sin(PI * (i.toFloat() / steps)).toFloat()
                    val y = midY + sin(phase * (1f + trail * 0.1f) - lag + i * 0.24f) *
                        (size.height * 0.34f * smoothAmp * env)
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(
                    path = path,
                    color = accentColor.copy(alpha = alpha),
                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                )
            }

            val barCount = 34
            val step = size.width / (barCount - 1)
            for (i in 0 until barCount) {
                val t = i.toFloat() / (barCount - 1)
                val envelope = sin(PI * t).toFloat()
                val bassCurve = if (t < 0.38f) bassWeight else 1f
                val wave = (0.45f + 0.55f * cos(phase + t * 9.0f).toFloat() * sin(phase * 0.7f - t * 5.2f).toFloat())
                val barHalf = (size.height * 0.44f * smoothAmp * envelope * bassCurve * (0.55f + wave * 0.65f))
                    .coerceIn(2.dp.toPx(), size.height * 0.47f)
                val x = i * step
                drawLine(
                    brush = Brush.verticalGradient(
                        colors = if (params.enabled) {
                            listOf(accentColor, palette.primaryHighlight.copy(alpha = 0.85f))
                        } else {
                            listOf(palette.inkSecondary.copy(alpha = 0.5f), palette.inkMuted.copy(alpha = 0.3f))
                        },
                        startY = midY - barHalf,
                        endY = midY + barHalf
                    ),
                    start = Offset(x, midY - barHalf),
                    end = Offset(x, midY + barHalf),
                    strokeWidth = 3.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }
    }
}

/**
 * Album cover component with smooth Coil loading and Tempo's bespoke vinyl fallback.
 */
@Composable
fun TempoArtwork(
    artUri: String?,
    contentDescription: String,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 14.dp
) {
    val palette = LocalTempoPalette.current
    AsyncImage(
        model = artUri,
        contentDescription = contentDescription,
        placeholder = painterResource(R.drawable.img_default_album_1798021021370),
        error = painterResource(R.drawable.img_default_album_1798021021370),
        fallback = painterResource(R.drawable.img_default_album_1798021021370),
        contentScale = ContentScale.Crop,
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(palette.surfaceHigh)
    )
}

/**
 * Breathing studio emblem used across Tempo's clean empty states.
 */
@Composable
fun TempoBreathingEmptyEmblem(
    icon: ImageVector,
    accentColor: Color = LocalTempoPalette.current.primary,
    modifier: Modifier = Modifier
) {
    val palette = LocalTempoPalette.current
    val motion = LocalMotionConfig.current
    val pulseScale = if (motion.enableSpringPhysics) {
        val transition = rememberInfiniteTransition(label = "empty_pulse")
        val v by transition.animateFloat(
            initialValue = 0.94f,
            targetValue = 1.06f,
            animationSpec = infiniteRepeatable(tween(2400), RepeatMode.Reverse),
            label = "pulse_scale"
        )
        v
    } else 1f

    Box(
        modifier = modifier.size(104.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size((92f * pulseScale).dp)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        listOf(accentColor.copy(alpha = 0.28f), Color.Transparent)
                    )
                )
        )
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = palette.surfaceHigh,
            border = BorderStroke(1.dp, palette.cardBorderBrush(accentColor)),
            modifier = Modifier.size(64.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(30.dp)
                )
            }
        }
    }
}

@Composable
fun TempoSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null
) {
    val palette = LocalTempoPalette.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = palette.inkMuted
        )
        trailing?.invoke()
    }
}

@Composable
fun TempoStatusBadge(
    label: String,
    accentColor: Color = LocalTempoPalette.current.primary,
    containerColor: Color = LocalTempoPalette.current.primaryContainer,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = containerColor,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.4f)),
        modifier = modifier
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = accentColor,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}
