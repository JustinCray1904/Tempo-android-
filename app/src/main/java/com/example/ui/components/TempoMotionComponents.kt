package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.annotation.DrawableRes
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.graphicsLayer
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
import coil.compose.AsyncImagePainter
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
    customBgBitmap: androidx.compose.ui.graphics.ImageBitmap? = null,
    isActive: Boolean = true
) {
    val palette = LocalTempoPalette.current
    val motion = LocalMotionConfig.current
    val animActive = rememberIsLifecycleStarted() && isActive && motion.enableAmbientMesh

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

    // 2. Clean Light theme: strictly flat #FFFFFF with zero glass, blur, or ambient glow
    if (palette.isCleanLight) {
        Box(modifier = modifier.background(palette.background))
        return
    }

    // 3. Non-Liquid-Glass themes: keep Dark mode true OLED pitch black (#000000)
    if (!palette.isLiquidGlass) {
        if (artworkPalette == null || artworkPalette.isMonochrome) {
            Box(modifier = modifier.background(palette.background))
            return
        }
        val isDark = !palette.isLight
        val tintStrength = if (isDark) 0.10f else 0.22f
        Box(modifier = modifier.background(palette.background)) {
            if (!isDark || motion.enableAmbientMesh) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(artworkPalette.primary.copy(alpha = tintStrength), Color.Transparent),
                            center = Offset(w * 0.22f, h * 0.08f),
                            radius = w * (if (isDark) 0.72f else 1.05f)
                        ),
                        center = Offset(w * 0.22f, h * 0.08f),
                        radius = w * (if (isDark) 0.72f else 1.05f)
                    )
                    if (!isDark) {
                        drawCircle(
                            brush = Brush.radialGradient(
                                listOf(artworkPalette.secondary.copy(alpha = 0.14f), Color.Transparent),
                                center = Offset(w * 0.82f, h * 0.42f),
                                radius = w * 0.95f
                            ),
                            center = Offset(w * 0.82f, h * 0.42f),
                            radius = w * 0.95f
                        )
                    }
                }
            }
        }
        return
    }

    // 3. Liquid Glass theme — uses 100% pure playing track artwork palette when active (zero purple!)
    val orbA = artworkPalette?.primary ?: Color(0xFFA7B8FF)
    val orbB = artworkPalette?.secondary ?: Color(0xFFE7A2D9)
    val orbC = artworkPalette?.glow ?: Color(0xFF9EA5FF)
    val baseTop = artworkPalette?.backdropTop ?: Color(0xFF5C60A6)
    val baseMid = artworkPalette?.let {
        androidx.compose.ui.graphics.lerp(it.backdropTop, it.backdropBottom, 0.45f)
    } ?: Color(0xFF7D6FB8)
    val baseBot = artworkPalette?.backdropBottom ?: Color(0xFF5A5294)

    if (!animActive) {
        Canvas(
            modifier = modifier.background(Brush.verticalGradient(listOf(baseTop, baseMid, baseBot)))
        ) {
            val w = size.width
            val h = size.height
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(orbA.copy(alpha = 0.42f), orbA.copy(alpha = 0.14f), Color.Transparent),
                    center = Offset(w * 0.20f, h * 0.14f),
                    radius = w * 1.24f
                ),
                center = Offset(w * 0.20f, h * 0.14f),
                radius = w * 1.24f
            )
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(orbB.copy(alpha = 0.36f), orbB.copy(alpha = 0.12f), Color.Transparent),
                    center = Offset(w * 0.84f, h * 0.36f),
                    radius = w * 1.18f
                ),
                center = Offset(w * 0.84f, h * 0.36f),
                radius = w * 1.18f
            )
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(orbC.copy(alpha = 0.34f), orbC.copy(alpha = 0.10f), Color.Transparent),
                    center = Offset(w * 0.28f, h * 0.80f),
                    radius = w * 1.26f
                ),
                center = Offset(w * 0.28f, h * 0.80f),
                radius = w * 1.26f
            )
        }
        return
    }

    val transition = rememberInfiniteTransition(label = "liquid_glass_bg")
    val driftPhase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 16000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "glass_drift"
    )

    Canvas(
        modifier = modifier.background(Brush.verticalGradient(listOf(baseTop, baseMid, baseBot)))
    ) {
        val w = size.width
        val h = size.height

        // Continuous seamless sinusoidal orbits (strictly integer harmonics so loop wrap has zero jump)
        val c1 = Offset(
            x = w * (0.28f + 0.16f * cos(driftPhase)),
            y = h * (0.20f + 0.11f * sin(driftPhase))
        )
        val r1 = w * 1.24f * (1f + 0.06f * sin(driftPhase))
        drawCircle(
            brush = Brush.radialGradient(
                listOf(
                    orbA.copy(alpha = 0.44f),
                    orbA.copy(alpha = 0.22f),
                    orbA.copy(alpha = 0.07f),
                    Color.Transparent
                ),
                center = c1,
                radius = r1
            ),
            center = c1,
            radius = r1
        )

        val c2 = Offset(
            x = w * (0.76f - 0.18f * sin(driftPhase + 0.9f)),
            y = h * (0.36f + 0.12f * cos(driftPhase + 0.4f))
        )
        val r2 = w * 1.18f * (1f - 0.06f * cos(driftPhase))
        drawCircle(
            brush = Brush.radialGradient(
                listOf(
                    orbB.copy(alpha = 0.38f),
                    orbB.copy(alpha = 0.18f),
                    orbB.copy(alpha = 0.06f),
                    Color.Transparent
                ),
                center = c2,
                radius = r2
            ),
            center = c2,
            radius = r2
        )

        val c3 = Offset(
            x = w * (0.34f + 0.16f * sin(2f * driftPhase + 2.1f) * 0.6f),
            y = h * (0.78f - 0.11f * cos(driftPhase + 1.1f))
        )
        val r3 = w * 1.28f * (1f + 0.05f * cos(driftPhase + 1.2f))
        drawCircle(
            brush = Brush.radialGradient(
                listOf(
                    orbC.copy(alpha = 0.36f),
                    orbC.copy(alpha = 0.16f),
                    orbC.copy(alpha = 0.05f),
                    Color.Transparent
                ),
                center = c3,
                radius = r3
            ),
            center = c3,
            radius = r3
        )

        // Gentle frosted diagonal specular light veil
        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.14f),
                    Color.White.copy(alpha = 0.02f),
                    Color.White.copy(alpha = 0.06f)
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
    pagePosition: Float? = null,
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
        val animatedOffset by animateDpAsState(
            targetValue = segmentWidth * selectedIndex.coerceIn(0, count - 1),
            animationSpec = tween(
                durationMillis = motion.tabTransitionDurationMs,
                easing = FastOutSlowInEasing
            ),
            label = "capsule_offset"
        )
        val effectiveOffset = if (pagePosition != null) {
            segmentWidth * pagePosition.coerceIn(0f, (count - 1).toFloat())
        } else {
            animatedOffset
        }

        // Sliding capsule pill
        Box(
            modifier = Modifier
                .offset(x = effectiveOffset)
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
    modifier: Modifier = Modifier,
    isVisible: Boolean = true
) {
    val palette = LocalTempoPalette.current
    val motion = LocalMotionConfig.current
    val animActive = rememberIsLifecycleStarted() && isVisible && motion.enableAmbientMesh

    val baseAlpha = if (palette.isLight) 0.24f else if (palette.isLiquidGlass) 0.34f else 0.32f

    if (!animActive) {
        Canvas(modifier = modifier) {
            val w = size.width
            val h = size.height
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primaryGlow.copy(alpha = baseAlpha * 0.88f),
                        primaryGlow.copy(alpha = baseAlpha * 0.30f),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.42f, h * 0.36f),
                    radius = w * 1.20f
                ),
                center = Offset(w * 0.42f, h * 0.36f),
                radius = w * 1.20f
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        secondaryGlow.copy(alpha = baseAlpha * 0.72f),
                        secondaryGlow.copy(alpha = baseAlpha * 0.24f),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.80f, h * 0.24f),
                    radius = w * 1.10f
                ),
                center = Offset(w * 0.80f, h * 0.24f),
                radius = w * 1.10f
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        secondaryGlow.copy(alpha = baseAlpha * 0.56f),
                        secondaryGlow.copy(alpha = baseAlpha * 0.18f),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.24f, h * 0.74f),
                    radius = w * 1.16f
                ),
                center = Offset(w * 0.24f, h * 0.74f),
                radius = w * 1.16f
            )
        }
        return
    }

    val targetAlpha = if (isPlaying) (baseAlpha + 0.10f).coerceAtMost(0.46f) else baseAlpha * 0.72f
    val glowAlpha by animateFloatAsState(
        targetValue = targetAlpha,
        animationSpec = motion.artworkSpec(),
        label = "mesh_alpha"
    )

    val transition = rememberInfiniteTransition(label = "ambient_liquid_blobs")
    val driftPhase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isPlaying) 14000 else 21000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "blob_drift"
    )

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val blendMid = androidx.compose.ui.graphics.lerp(primaryGlow, secondaryGlow, 0.48f)

        // Blob 1: Calm fluid orb gliding smoothly with wide edge falloff
        val b1Center = Offset(
            x = w * (0.44f + 0.17f * cos(driftPhase)),
            y = h * (0.34f + 0.11f * sin(driftPhase))
        )
        val b1Radius = w * 1.22f * (1f + 0.06f * sin(driftPhase))
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    primaryGlow.copy(alpha = glowAlpha),
                    primaryGlow.copy(alpha = glowAlpha * 0.50f),
                    primaryGlow.copy(alpha = glowAlpha * 0.15f),
                    Color.Transparent
                ),
                center = b1Center,
                radius = b1Radius
            ),
            center = b1Center,
            radius = b1Radius
        )

        // Blob 2: Secondary fluid orb sweeping counter-phase along continuous orbital path
        val b2Center = Offset(
            x = w * (0.70f - 0.18f * sin(driftPhase + 0.9f)),
            y = h * (0.30f + 0.13f * cos(driftPhase + 0.3f))
        )
        val b2Radius = w * 1.16f * (1f - 0.06f * cos(driftPhase))
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    secondaryGlow.copy(alpha = glowAlpha * 0.88f),
                    secondaryGlow.copy(alpha = glowAlpha * 0.42f),
                    secondaryGlow.copy(alpha = glowAlpha * 0.12f),
                    Color.Transparent
                ),
                center = b2Center,
                radius = b2Radius
            ),
            center = b2Center,
            radius = b2Radius
        )

        // Blob 3: Blended lower orb melting across bottom controls & lyrics
        val b3Center = Offset(
            x = w * (0.34f + 0.16f * sin(2f * driftPhase + 2.2f) * 0.55f),
            y = h * (0.72f - 0.11f * cos(driftPhase + 1.0f))
        )
        val b3Radius = w * 1.24f * (1f + 0.05f * cos(driftPhase + 1.4f))
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    blendMid.copy(alpha = glowAlpha * 0.78f),
                    blendMid.copy(alpha = glowAlpha * 0.36f),
                    blendMid.copy(alpha = glowAlpha * 0.10f),
                    Color.Transparent
                ),
                center = b3Center,
                radius = b3Radius
            ),
            center = b3Center,
            radius = b3Radius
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
    color: Color = LocalTempoPalette.current.primary,
    isVisible: Boolean = true
) {
    val motion = LocalMotionConfig.current
    val animActive = rememberIsLifecycleStarted() && isVisible && LocalTempoAnimationsActive.current
    if (!isPlaying || !motion.enableSpringPhysics || !animActive) {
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
    secondaryColor: Color = LocalTempoPalette.current.primaryHighlight,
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
                    border = BorderStroke(1.dp, activeColor.copy(alpha = 0.45f))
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
                    .height(if (palette.isLiquidGlass) 28.dp else trackHeight)
            ) {
                val trackH = if (palette.isLiquidGlass) trackHeight.toPx() else size.height
                val topY = (size.height - trackH) / 2f
                val midY = size.height / 2f
                val r = trackH / 2f

                drawRoundRect(
                    color = palette.inkPrimary.copy(alpha = if (palette.isLight) 0.14f else if (palette.isLiquidGlass) 0.24f else 0.18f),
                    topLeft = Offset(0f, topY),
                    size = Size(size.width, trackH),
                    cornerRadius = CornerRadius(r, r)
                )
                val fillW = size.width * displayFraction
                if (fillW > 0f) {
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(activeColor, secondaryColor)
                        ),
                        topLeft = Offset(0f, topY),
                        size = Size(fillW, trackH),
                        cornerRadius = CornerRadius(r, r)
                    )
                }

                if (palette.isLiquidGlass) {
                    val beadR = (if (isDragging) 11.dp else 9.dp).toPx()
                    val cx = fillW.coerceIn(beadR, (size.width - beadR).coerceAtLeast(beadR))
                    val center = Offset(cx, midY)
                    // Soft drop glow behind glass bead
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color.Black.copy(alpha = 0.34f), Color.Transparent),
                            center = Offset(cx, midY + 1.5.dp.toPx()),
                            radius = beadR * 1.48f
                        ),
                        radius = beadR * 1.48f,
                        center = Offset(cx, midY + 1.5.dp.toPx())
                    )
                    // Translucent liquid glass body with top-left highlight refraction
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.42f),
                                Color.White.copy(alpha = 0.14f),
                                secondaryColor.copy(alpha = 0.22f)
                            ),
                            center = Offset(cx - beadR * 0.28f, midY - beadR * 0.30f),
                            radius = beadR * 1.35f
                        ),
                        radius = beadR,
                        center = center
                    )
                    // Crisp diagonal white specular rim
                    drawCircle(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.90f),
                                Color.White.copy(alpha = 0.22f),
                                Color.White.copy(alpha = 0.12f),
                                Color.White.copy(alpha = 0.68f)
                            ),
                            start = Offset(cx - beadR, midY - beadR),
                            end = Offset(cx + beadR, midY + beadR)
                        ),
                        radius = beadR,
                        center = center,
                        style = Stroke(width = 1.3.dp.toPx())
                    )
                } else if (thumbScale > 0.02f) {
                    drawCircle(
                        color = activeColor,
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
    ribbonHeight: Dp = 68.dp,
    visualizerStrength: Float = 1.0f,
    isVisible: Boolean = true
) {
    val palette = LocalTempoPalette.current
    val motion = LocalMotionConfig.current
    val animActive = rememberIsLifecycleStarted() && isVisible && motion.enableVisualizer && isPlaying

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
    val phase = if (animActive) {
        val transition = rememberInfiniteTransition(label = "mod_viz")
        val animatedPhase by transition.animateFloat(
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
        animatedPhase
    } else {
        0f
    }

    val scaledEnergy = (audioEnergy * visualizerStrength.coerceIn(0.2f, 2.0f))
    val ampTarget = when {
        !isPlaying -> 0.14f
        params.enabled -> (0.28f + scaledEnergy * 0.78f + params.bassBoostAmount / 350f).coerceIn(0.2f, 1.15f)
        else -> (0.20f + scaledEnergy * 0.55f).coerceIn(0.18f, 0.95f)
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
 * Album cover component with smooth Coil loading and a clean Material music note placeholder
 * whenever artwork is missing, loading, or fails to decode.
 */
@Composable
fun TempoArtwork(
    artUri: String?,
    contentDescription: String,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 14.dp,
    artBytes: ByteArray? = null,
    trackHash: String? = null,
    revision: Int = 0,
    contentZoom: Float = 1f
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val palette = LocalTempoPalette.current
    val motion = LocalMotionConfig.current
    val crossfadeMs = motion.coverCrossfadeMs
    val effectiveUri = remember(artUri, trackHash) {
        when {
            !artUri.isNullOrBlank() -> artUri
            !trackHash.isNullOrBlank() -> "tempo://artwork/$trackHash"
            else -> null
        }
    }
    val hasBytes = artBytes != null && artBytes.isNotEmpty()
    val model: Any? = remember(effectiveUri, artBytes, revision, crossfadeMs) {
        val rawData: Any? = if (hasBytes) artBytes else effectiveUri
        if (rawData == null) {
            null
        } else {
            coil.request.ImageRequest.Builder(context)
                .data(rawData)
                .memoryCacheKey(
                    when {
                        artBytes != null && artBytes.isNotEmpty() -> "tempo_cover_bytes_${artBytes.contentHashCode()}_r$revision"
                        !effectiveUri.isNullOrBlank() && revision > 0 -> "${effectiveUri}_r$revision"
                        else -> null
                    }
                )
                .apply {
                    if (crossfadeMs > 0) crossfade(crossfadeMs) else crossfade(false)
                }
                .build()
        }
    }
    var showNotePlaceholder by remember(model) { mutableStateOf(model == null) }

    val useGlassPlaceholder = palette.isLiquidGlass && showNotePlaceholder
    val coverShape = RoundedCornerShape(cornerRadius)
    val glassBorderBrush = if (useGlassPlaceholder) {
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.56f),
                Color.White.copy(alpha = 0.14f),
                Color.Transparent,
                Color.White.copy(alpha = 0.36f)
            )
        )
    } else null

    Box(
        modifier = modifier
            .clip(coverShape)
            .background(if (useGlassPlaceholder) Color.White.copy(alpha = 0.12f) else palette.surfaceHigh)
            .then(
                if (glassBorderBrush != null) {
                    Modifier
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = 0.18f),
                                    Color.White.copy(alpha = 0.03f),
                                    Color.White.copy(alpha = 0.08f)
                                )
                            )
                        )
                        .border(width = 1.dp, brush = glassBorderBrush, shape = coverShape)
                } else Modifier
            ),
        contentAlignment = Alignment.Center
    ) {
        if (model != null) {
            AsyncImage(
                model = model,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                onState = { state ->
                    showNotePlaceholder = state !is AsyncImagePainter.State.Success
                },
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (contentZoom > 1.01f && !showNotePlaceholder) {
                            Modifier.graphicsLayer {
                                scaleX = contentZoom
                                scaleY = contentZoom
                            }
                        } else Modifier
                    )
            )
        }
        if (showNotePlaceholder) {
            Icon(
                painter = painterResource(R.drawable.ic_ui_music_note),
                contentDescription = if (model == null) contentDescription else null,
                tint = if (useGlassPlaceholder) Color.White.copy(alpha = 0.86f) else palette.inkSecondary.copy(alpha = 0.72f),
                modifier = Modifier.fillMaxSize(0.46f)
            )
        }
    }
}

/**
 * Breathing studio emblem used across Tempo's clean empty states.
 */
@Composable
fun TempoBreathingEmptyEmblem(
    @DrawableRes iconRes: Int,
    accentColor: Color = LocalTempoPalette.current.primary,
    modifier: Modifier = Modifier,
    isVisible: Boolean = true
) {
    val palette = LocalTempoPalette.current
    val motion = LocalMotionConfig.current
    val animActive = rememberIsLifecycleStarted() && isVisible && LocalTempoAnimationsActive.current
    val pulseScale = if (motion.enableSpringPhysics && animActive) {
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
                    painter = painterResource(iconRes),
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

/**
 * Shared Tempo bottom sheet with frosted translucent glass surface + 1.dp white top specular
 * border on Liquid Glass theme across Android 9+ (API 28+) without blue bleed-through or flat black opacity.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TempoModalBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    contentColor: Color = LocalTempoPalette.current.inkPrimary,
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = LocalTempoPalette.current
    val sheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    val glassBacking = Color(0xFF141418).copy(alpha = 0.90f)
    val glassScrim = Color(0xB8080A10)

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        sheetState = sheetState,
        shape = sheetShape,
        containerColor = if (palette.isLiquidGlass) glassBacking else palette.sheetSurface,
        contentColor = contentColor,
        scrimColor = if (palette.isLiquidGlass) glassScrim else Color.Black.copy(alpha = 0.52f),
        dragHandle = null
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (palette.isLiquidGlass) {
                        Modifier
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color.White.copy(alpha = 0.08f),
                                        Color.White.copy(alpha = 0.03f),
                                        Color.Transparent
                                    )
                                )
                            )
                            .border(
                                width = 1.dp,
                                brush = Brush.linearGradient(
                                    colors = listOf(
                                        Color.White.copy(alpha = 0.58f),
                                        Color.White.copy(alpha = 0.18f),
                                        Color.Transparent
                                    )
                                ),
                                shape = sheetShape
                            )
                    } else {
                        Modifier
                    }
                )
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp, bottom = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(width = 36.dp, height = 4.dp)
                            .clip(CircleShape)
                            .background(
                                if (palette.isLiquidGlass) Color.White.copy(alpha = 0.45f)
                                else palette.inkMuted.copy(alpha = 0.42f)
                            )
                    )
                }
                content()
            }
        }
    }
}

