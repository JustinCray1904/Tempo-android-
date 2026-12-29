package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.RepeatMode
import com.example.data.model.SeekBarStyle
import com.example.data.model.Track
import com.example.data.model.formatDuration
import com.example.playback.PlaybackSnapshot
import com.example.ui.components.AmbientMeshBackdrop
import com.example.ui.components.AnimatedEqualizerBars
import com.example.ui.components.AuroraBackground
import com.example.ui.components.TempoArtwork
import com.example.ui.components.TempoLiquidScrubber
import com.example.ui.components.TempoRadialArtworkVisualizer
import com.example.ui.components.TempoStatusBadge
import com.example.ui.components.TempoWaveformSeekBar
import com.example.ui.icons.TempoIconRef
import com.example.ui.icons.TempoIcons
import com.example.ui.icons.asPainter
import com.example.ui.motion.CoverBounds
import com.example.ui.motion.LocalMotionConfig
import com.example.ui.motion.tempoPressScale
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.example.data.model.VideoItem
import com.example.playback.VideoPlaybackSnapshot
import com.example.ui.components.AnimatedFavoriteHeartButton
import com.example.ui.components.MiniPlayerSwipeAction
import com.example.ui.components.resolveMiniPlayerSwipe
import com.example.ui.theme.contrastingInk
import kotlinx.coroutines.flow.StateFlow
import com.example.intelligence.AudioContextHint
import com.example.ui.theme.CoverPalette
import com.example.ui.theme.LocalTempoPalette
import com.example.ui.theme.MonoBadgeStyle
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.basicMarquee
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.mutableIntStateOf
import com.example.ui.motion.miniPlayerExpandAlpha
import com.example.ui.motion.nowPlayingControlsAlpha
import com.example.ui.motion.nowPlayingExpandContentAlpha
import com.example.ui.motion.nowPlayingExpandContentOffsetYPx
import com.example.ui.theme.ArtworkPalette
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.roundToInt

/**
 * Dark Mini Player with rounded top corners, joined cleanly onto the top of the bottom tab bar.
 * Supports horizontal swipe left/right to skip next/previous tracks.
 */
@Composable
fun MiniPlayerBar(
    track: Track,
    playback: PlaybackSnapshot,
    positionMsFlow: StateFlow<Long>,
    audioModName: String?,
    onExpand: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit = {},
    onToggleFavorite: () -> Unit = {},
    joinedToBottomBar: Boolean = true,
    isLandscapeDocked: Boolean = false,
    contentAlpha: Float = 1f,
    expandProgressProvider: (() -> Float)? = null,
    coverArtBytes: ByteArray? = null,
    artworkRevision: Int = 0,
    hideCoverArt: Boolean = false,
    onCoverBoundsChanged: ((CoverBounds) -> Unit)? = null,
    onMiniBoundsChanged: ((CoverBounds) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val palette = LocalTempoPalette.current
    val motion = LocalMotionConfig.current
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val positionMs by positionMsFlow.collectAsStateWithLifecycle()
    val progress = if (playback.durationMs > 0L) {
        (positionMs.toFloat() / playback.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    val swipeThresholdPx = remember(density) { with(density) { 64.dp.toPx() } }
    var rawDragOffset by remember(track.uri) { mutableFloatStateOf(0f) }
    var isDragging by remember(track.uri) { mutableStateOf(false) }
    val animatedOffset by animateFloatAsState(
        targetValue = if (isDragging) rawDragOffset else 0f,
        animationSpec = motion.pillSpec(),
        label = "mini_player_swipe_offset"
    )

    val containerShape = when {
        isLandscapeDocked -> RoundedCornerShape(topStart = 0.dp, topEnd = 0.dp)
        joinedToBottomBar -> RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
        else -> RoundedCornerShape(22.dp)
    }
    val darkBg = palette.darkSurface
    val onDark = CoverPalette.ensureContrast(palette.onDarkSurface, darkBg, 4.5)
    val onDarkMuted = CoverPalette.ensureContrast(onDark.copy(alpha = 0.72f), darkBg, 4.5)
    val accentTint = CoverPalette.ensureContrast(
        when {
            playback.isCrossfading -> palette.secondary
            palette.isCleanLight -> Color(0xFFD6DCE8)
            else -> palette.primaryHighlight
        },
        darkBg,
        4.5
    )

    Surface(
        shape = containerShape,
        color = darkBg,
        border = when {
            isLandscapeDocked -> BorderStroke(0.5.dp, Color.White.copy(alpha = 0.14f))
            palette.isLiquidGlass && !joinedToBottomBar -> BorderStroke(1.dp, Color.White.copy(alpha = 0.16f))
            !palette.isCleanLight && !joinedToBottomBar -> BorderStroke(1.dp, Color.White.copy(alpha = 0.10f))
            else -> null
        },
        shadowElevation = if (palette.isCleanLight || isLandscapeDocked) 0.dp else 10.dp,
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (joinedToBottomBar || isLandscapeDocked) Modifier else Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
            )
            .then(
                if (onMiniBoundsChanged != null) {
                    Modifier.onGloballyPositioned { coords ->
                        val pos = coords.positionInRoot()
                        val bounds = CoverBounds(
                            left = pos.x,
                            top = pos.y,
                            width = coords.size.width.toFloat(),
                            height = coords.size.height.toFloat()
                        )
                        if (bounds.isValid) onMiniBoundsChanged(bounds)
                    }
                } else Modifier
            )
            .clip(containerShape)
            .pointerInput(track.uri, swipeThresholdPx) {
                detectHorizontalDragGestures(
                    onDragStart = { isDragging = true },
                    onDragCancel = {
                        isDragging = false
                        rawDragOffset = 0f
                    },
                    onDragEnd = {
                        val action = resolveMiniPlayerSwipe(rawDragOffset, swipeThresholdPx)
                        isDragging = false
                        rawDragOffset = 0f
                        when (action) {
                            MiniPlayerSwipeAction.NEXT -> {
                                motion.tick(haptics)
                                onSkipNext()
                            }
                            MiniPlayerSwipeAction.PREVIOUS -> {
                                motion.tick(haptics)
                                onSkipPrevious()
                            }
                            MiniPlayerSwipeAction.NONE -> Unit
                        }
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        rawDragOffset = (rawDragOffset + dragAmount).coerceIn(-swipeThresholdPx * 1.6f, swipeThresholdPx * 1.6f)
                    }
                )
            }
            .clickable {
                motion.tick(haptics)
                onExpand()
            }
            .testTag("mini_player_bar")
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (isLandscapeDocked) Modifier.navigationBarsPadding() else Modifier)
                .padding(bottom = if (joinedToBottomBar && !isLandscapeDocked) 6.dp else 0.dp)
                .graphicsLayer {
                    val p = expandProgressProvider?.invoke()
                    alpha = if (p != null) miniPlayerExpandAlpha(p) else contentAlpha
                }
        ) {
            val isNarrow = maxWidth < 360.dp
            val coverSize = if (isNarrow) 42.dp else 44.dp
            val hGap = if (isNarrow) 8.dp else 12.dp
            Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        translationX = animatedOffset * 0.42f
                    }
                    .padding(
                        start = if (isNarrow) 10.dp else 14.dp,
                        end = if (isNarrow) 2.dp else 6.dp,
                        top = if (isLandscapeDocked) 7.dp else 10.dp,
                        bottom = if (isLandscapeDocked) 5.dp else 8.dp
                    ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TempoArtwork(
                    artUri = track.albumArtUri,
                    contentDescription = "${track.title} artwork",
                    cornerRadius = 10.dp,
                    artBytes = coverArtBytes,
                    revision = artworkRevision,
                    modifier = Modifier
                        .size(coverSize)
                        .then(
                            if (onCoverBoundsChanged != null) {
                                Modifier.onGloballyPositioned { coords ->
                                    val pos = coords.positionInRoot()
                                    val bounds = CoverBounds(
                                        left = pos.x,
                                        top = pos.y,
                                        width = coords.size.width.toFloat(),
                                        height = coords.size.height.toFloat()
                                    )
                                    if (bounds.isValid) {
                                        onCoverBoundsChanged(bounds)
                                    }
                                }
                            } else Modifier
                        )
                        .graphicsLayer {
                            alpha = if (hideCoverArt) 0f else 1f
                        }
                )

                Spacer(Modifier.width(hGap))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = onDark,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = if (playback.isCrossfading) "Crossfading..." else track.artist,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (playback.isCrossfading) accentTint else onDarkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (audioModName != null && !playback.isCrossfading) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "• $audioModName",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = accentTint,
                                maxLines = 1
                            )
                        }
                    }
                }

                Spacer(Modifier.width(if (isNarrow) 2.dp else 4.dp))

                IconButton(
                    onClick = {
                        motion.tick(haptics)
                        onSkipPrevious()
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("mini_prev_button")
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_np_skip_previous),
                        contentDescription = "Previous track",
                        tint = onDark.copy(alpha = 0.90f),
                        modifier = Modifier.size(22.dp)
                    )
                }

                IconButton(
                    onClick = {
                        motion.tick(haptics)
                        onTogglePlayPause()
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .tempoPressScale(targetScale = 0.90f)
                        .testTag("mini_play_pause_button")
                ) {
                    Icon(
                        painter = painterResource(
                            if (playback.isPlaying) R.drawable.ic_np_pause else R.drawable.ic_np_play_arrow
                        ),
                        contentDescription = if (playback.isPlaying) "Pause" else "Play",
                        tint = onDark,
                        modifier = Modifier.size(26.dp)
                    )
                }

                IconButton(
                    onClick = {
                        motion.tick(haptics)
                        onSkipNext()
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("mini_next_button")
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_np_skip_next),
                        contentDescription = "Next track",
                        tint = onDark.copy(alpha = 0.90f),
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            // Subtle progress hairline along the bottom rim above the tab bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = if (joinedToBottomBar) 4.dp else 0.dp)
                    .height(2.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(onDark.copy(alpha = 0.14f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress)
                        .height(2.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (playback.isCrossfading) palette.secondary else onDark)
                )
            }
            }
        }
    }
}

/**
 * Minimized live video preview bar floating cleanly above the navigation bar
 * with Play/Pause, Close (stops video), and tap-to-expand fullscreen.
 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun MiniVideoPlayerBar(
    video: VideoItem,
    videoSnapshot: VideoPlaybackSnapshot,
    videoPositionMsFlow: StateFlow<Long>,
    videoPlayer: Player?,
    onExpand: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onClose: () -> Unit,
    joinedToBottomBar: Boolean = true,
    isLandscapeDocked: Boolean = false,
    modifier: Modifier = Modifier
) {
    val palette = LocalTempoPalette.current
    val motion = LocalMotionConfig.current
    val haptics = LocalHapticFeedback.current
    val positionMs by videoPositionMsFlow.collectAsStateWithLifecycle()
    val dur = videoSnapshot.durationMs.coerceAtLeast(video.durationMs)
    val progress = if (dur > 0L) (positionMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f) else 0f
    val containerShape = when {
        isLandscapeDocked -> RoundedCornerShape(topStart = 0.dp, topEnd = 0.dp)
        joinedToBottomBar -> RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
        else -> RoundedCornerShape(22.dp)
    }
    val darkBg = palette.darkSurface
    val onDark = CoverPalette.ensureContrast(palette.onDarkSurface, darkBg, 4.5)

    Surface(
        shape = containerShape,
        color = darkBg,
        border = when {
            isLandscapeDocked -> BorderStroke(0.5.dp, Color.White.copy(alpha = 0.14f))
            palette.isLiquidGlass && !joinedToBottomBar -> BorderStroke(1.dp, Color.White.copy(alpha = 0.18f))
            else -> null
        },
        shadowElevation = if (palette.isCleanLight || isLandscapeDocked) 0.dp else 10.dp,
        modifier = modifier
            .fillMaxWidth()
            .then(if (joinedToBottomBar || isLandscapeDocked) Modifier else Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
            .clip(containerShape)
            .clickable {
                motion.tick(haptics)
                onExpand()
            }
            .testTag("mini_video_player_bar")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (isLandscapeDocked) Modifier.navigationBarsPadding() else Modifier)
                .padding(bottom = if (joinedToBottomBar && !isLandscapeDocked) 6.dp else 0.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = 12.dp,
                        end = 4.dp,
                        top = if (isLandscapeDocked) 7.dp else 10.dp,
                        bottom = if (isLandscapeDocked) 5.dp else 8.dp
                    ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .width(64.dp)
                        .height(40.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    if (videoPlayer != null) {
                        AndroidView(
                            factory = { ctx ->
                                PlayerView(ctx).apply {
                                    useController = false
                                    player = videoPlayer
                                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                }
                            },
                            update = { pv ->
                                if (pv.player !== videoPlayer) pv.player = videoPlayer
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    } else if (!video.thumbnailUri.isNullOrBlank()) {
                        AsyncImage(
                            model = video.thumbnailUri,
                            contentDescription = video.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            painter = painterResource(R.drawable.ic_ui_videocam),
                            contentDescription = null,
                            tint = onDark.copy(alpha = 0.8f),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = video.title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = onDark,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.basicMarquee(iterations = 2)
                    )
                    Text(
                        text = if (videoSnapshot.isPlaying) {
                            "Playing video • ${formatDuration(positionMs)}"
                        } else {
                            "Video paused • ${video.folderName}"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = CoverPalette.ensureContrast(onDark.copy(alpha = 0.72f), darkBg, 4.5),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(Modifier.width(4.dp))

                IconButton(
                    onClick = {
                        motion.tick(haptics)
                        onTogglePlayPause()
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .tempoPressScale(targetScale = 0.90f)
                        .testTag("mini_video_play_pause_button")
                ) {
                    Icon(
                        painter = painterResource(if (videoSnapshot.isPlaying) R.drawable.ic_ui_pause else R.drawable.ic_ui_play_arrow),
                        contentDescription = if (videoSnapshot.isPlaying) "Pause video" else "Play video",
                        tint = onDark,
                        modifier = Modifier.size(24.dp)
                    )
                }

                IconButton(
                    onClick = {
                        motion.tick(haptics)
                        onClose()
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("mini_video_close_button")
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_ui_close),
                        contentDescription = "Close video",
                        tint = onDark.copy(alpha = 0.80f),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (isLandscapeDocked) 0.dp else 16.dp)
                    .padding(bottom = if (joinedToBottomBar && !isLandscapeDocked) 6.dp else 0.dp)
                    .height(2.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(onDark.copy(alpha = 0.14f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress)
                        .height(2.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(onDark)
                )
            }
        }
    }
}

/**
 * Full-screen Apple Music-style Now Playing experience with breathing artwork,
 * drifting ambient color mesh, swipe-down rubber-band dismissal, horizontal
 * swipe track skipping, liquid scrub bar, Equalizer, and Audio Mod studio trigger.
 */
@Composable
fun NowPlayingScreen(
    track: Track,
    playback: PlaybackSnapshot,
    positionMsFlow: StateFlow<Long>,
    audioEnergyFlow: StateFlow<Float>,
    visualizerBandsFlow: StateFlow<FloatArray>? = null,
    crossfadeProgressFlow: StateFlow<Float>,
    audioModEnabled: Boolean,
    audioModLabel: String,
    equalizerEnabled: Boolean = false,
    visualizerStrength: Float = 1.0f,
    crossfadeSeconds: Int,
    seekBarStyle: SeekBarStyle = SeekBarStyle.NORMAL,
    waveformPeaks: FloatArray? = null,
    contextHint: AudioContextHint? = null,
    contextSuggestionsEnabled: Boolean = false,
    dismissedContextPresetId: String? = null,
    onApplyContextHint: () -> Unit = {},
    onDismissContextHint: () -> Unit = {},
    onCollapse: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeek: (Long) -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleFavorite: () -> Unit,
    onAddToPlaylist: () -> Unit = {},
    isFavorite: Boolean = track.isFavorite,
    coverArtBytes: ByteArray? = null,
    artworkRevision: Int = 0,
    isCoverFetching: Boolean = false,
    skipEmbeddedArt: Boolean = false,
    hasSeenMissingCoverPrompt: Boolean = true,
    onFindCoverArt: () -> Unit = {},
    onRefetchCoverArt: () -> Unit = {},
    onRejectCoverArt: () -> Unit = {},
    onClearCoverArt: () -> Unit = {},
    onDismissMissingCoverPrompt: () -> Unit = {},
    lyrics: com.example.data.lyrics.TrackLyrics? = null,
    isLyricsLoading: Boolean = false,
    showLyricsView: Boolean = false,
    hasSeenMissingLyricsPrompt: Boolean = true,
    onToggleLyricsView: () -> Unit = {},
    onClearLyrics: () -> Unit = {},
    onOpenLyricsSearch: () -> Unit = {},
    onRetryLyricsSearch: () -> Unit = {},
    onPickLyricsFile: () -> Unit = {},
    onDismissMissingLyricsPrompt: () -> Unit = {},
    onOpenAudioMod: () -> Unit,
    onOpenEqualizer: () -> Unit = {},
    onOpenQueue: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    expandProgress: Float = 1f,
    expandProgressProvider: (() -> Float)? = null,
    miniCardBounds: CoverBounds? = null,
    sharedArtPalette: ArtworkPalette? = null,
    hideCoverArt: Boolean = false,
    onCoverBoundsChanged: ((CoverBounds) -> Unit)? = null,
    onDragProgressStart: (() -> Unit)? = null,
    onDragProgressDelta: ((Float) -> Unit)? = null,
    onDragProgressEnd: ((Float) -> Unit)? = null
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val palette = LocalTempoPalette.current
    val motion = LocalMotionConfig.current
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val positionMs by positionMsFlow.collectAsStateWithLifecycle()
    val crossfadeProgress by crossfadeProgressFlow.collectAsStateWithLifecycle()
    var overflowMenuOpen by remember { mutableStateOf(false) }

    val fallbackArtPalette = remember(palette.primary, palette.secondary) {
        com.example.ui.theme.ArtworkColorExtractor.fallback(palette.primary, palette.secondary)
    }
    var extractedArtPalette by androidx.compose.runtime.remember(track.id) {
        androidx.compose.runtime.mutableStateOf<ArtworkPalette?>(null)
    }
    val effectiveEmbeddedArtUri = if (skipEmbeddedArt) null else track.albumArtUri
    val canUseSharedPalette = sharedArtPalette != null && !skipEmbeddedArt
    androidx.compose.runtime.LaunchedEffect(
        canUseSharedPalette,
        effectiveEmbeddedArtUri,
        coverArtBytes,
        artworkRevision,
        palette.primary,
        palette.secondary
    ) {
        if (canUseSharedPalette) return@LaunchedEffect
        extractedArtPalette = if (coverArtBytes != null && coverArtBytes.isNotEmpty()) {
            com.example.ui.theme.ArtworkColorExtractor.extractFromBytes(
                cacheKey = "tempo_cover_${track.id}_r$artworkRevision",
                bytes = coverArtBytes,
                fallbackPrimary = palette.primary,
                fallbackSecondary = palette.secondary
            )
        } else if (!effectiveEmbeddedArtUri.isNullOrBlank()) {
            com.example.ui.theme.ArtworkColorExtractor.extract(
                context = context,
                artUri = effectiveEmbeddedArtUri,
                fallbackPrimary = palette.primary,
                fallbackSecondary = palette.secondary
            )
        } else {
            fallbackArtPalette
        }
    }
    val artPalette = if (canUseSharedPalette) sharedArtPalette!! else (extractedArtPalette ?: fallbackArtPalette)
    val lightWash = if (palette.isLight) {
        com.example.ui.theme.ArtworkColorExtractor.lightModeTintedWash(artPalette, palette.background)
    } else null
    val colorFadeSpec = remember(motion.coverCrossfadeMs) {
        if (motion.coverCrossfadeMs <= 0) snap()
        else tween<Color>(durationMillis = motion.coverCrossfadeMs, easing = FastOutSlowInEasing)
    }
    val smoothArtPrimary by animateColorAsState(
        targetValue = lightWash?.controlPrimary ?: artPalette.primary,
        animationSpec = colorFadeSpec,
        label = "art_primary"
    )
    val smoothArtSecondary by animateColorAsState(
        targetValue = lightWash?.controlSecondary ?: artPalette.secondary,
        animationSpec = colorFadeSpec,
        label = "art_secondary"
    )
    val smoothArtShadow by animateColorAsState(
        targetValue = artPalette.shadow,
        animationSpec = colorFadeSpec,
        label = "art_shadow"
    )
    val smoothBgTop by animateColorAsState(
        targetValue = lightWash?.topWash ?: artPalette.backdropTop,
        animationSpec = colorFadeSpec,
        label = "art_bg_top"
    )
    val smoothBgMid by animateColorAsState(
        targetValue = lightWash?.midWash ?: androidx.compose.ui.graphics.lerp(artPalette.backdropTop, artPalette.backdropBottom, 0.5f),
        animationSpec = colorFadeSpec,
        label = "art_bg_mid"
    )
    val smoothBgBottom by animateColorAsState(
        targetValue = lightWash?.bottomWash ?: artPalette.backdropBottom,
        animationSpec = colorFadeSpec,
        label = "art_bg_bottom"
    )
    val artForeground = contrastingInk(smoothArtPrimary)

    var dragY by remember { mutableFloatStateOf(0f) }
    val animatedDragY by animateFloatAsState(
        targetValue = dragY,
        animationSpec = motion.sheetSpec(),
        label = "np_drag_y"
    )
    var artSwipeX by remember { mutableFloatStateOf(0f) }
    val animatedArtSwipeX by animateFloatAsState(
        targetValue = artSwipeX,
        animationSpec = motion.artworkSpec(),
        label = "art_swipe_x"
    )
    val interactiveDragEnabled = onDragProgressDelta != null
    val readProgress: () -> Float = {
        (expandProgressProvider?.invoke() ?: expandProgress).coerceIn(0f, 1f)
    }
    val maxRisePx = remember(density) { with(density) { 22.dp.toPx() } }
    val miniRadiusPx = remember(density) { with(density) { 24.dp.toPx() } }
    val rootTopLeft = remember { androidx.compose.runtime.mutableStateOf(Offset.Zero) }
    val latestMiniBounds = androidx.compose.runtime.rememberUpdatedState(miniCardBounds)
    val latestProgressProvider = androidx.compose.runtime.rememberUpdatedState(readProgress)

    val expandContainerShape = remember {
        object : Shape {
            override fun createOutline(
                size: Size,
                layoutDirection: LayoutDirection,
                density: Density
            ): Outline {
                val p = latestProgressProvider.value()
                val mb = latestMiniBounds.value
                if (p >= 0.999f || mb == null || !mb.isValid) {
                    return Outline.Rectangle(androidx.compose.ui.geometry.Rect(0f, 0f, size.width, size.height))
                }
                val origin = rootTopLeft.value
                val fromLeft = mb.left - origin.x
                val fromTop = mb.top - origin.y
                val fromRight = fromLeft + mb.width
                val fromBottom = fromTop + mb.height
                val left = fromLeft + (0f - fromLeft) * p
                val top = fromTop + (0f - fromTop) * p
                val right = fromRight + (size.width - fromRight) * p
                val bottom = fromBottom + (size.height - fromBottom) * p
                val r = (miniRadiusPx * (1f - p)).coerceAtLeast(0f)
                return Outline.Rounded(
                    RoundRect(
                        left = left,
                        top = top,
                        right = right,
                        bottom = bottom,
                        topLeftCornerRadius = CornerRadius(r, r),
                        topRightCornerRadius = CornerRadius(r, r),
                        bottomRightCornerRadius = CornerRadius(0f, 0f),
                        bottomLeftCornerRadius = CornerRadius(0f, 0f)
                    )
                )
            }
        }
    }

    // Phase 4.1: Compute effective composited backdrop colors and WCAG-compliant inks
    val effectiveTopBackdrop = when {
        palette.isCleanLight -> palette.background
        palette.isLight -> CoverPalette.compositeOver(Color.White.copy(alpha = 0.24f), smoothBgTop)
        else -> CoverPalette.compositeOver(Color.Black.copy(alpha = if (palette.isLiquidGlass) 0.16f else 0.14f), smoothBgTop)
    }
    val effectiveBottomBackdrop = when {
        palette.isCleanLight -> palette.background
        palette.isLight -> CoverPalette.compositeOver(Color.White.copy(alpha = 0.42f), smoothBgBottom)
        else -> CoverPalette.compositeOver(Color.Black.copy(alpha = if (palette.isLiquidGlass) 0.42f else 0.46f), smoothBgBottom)
    }
    val preferBrightInk = !palette.isLight
    val baseHeaderLabel = if (preferBrightInk) Color(0xFFEAEBF2) else palette.inkPrimary
    val npHeaderLabelColor = CoverPalette.ensureContrast(baseHeaderLabel, effectiveTopBackdrop, 4.5)
    val npHeaderIconColor = CoverPalette.ensureContrast(if (preferBrightInk) Color.White else palette.inkPrimary, effectiveTopBackdrop, 3.0)
    val npHeaderAccentColor = CoverPalette.ensureContrast(smoothArtPrimary, effectiveTopBackdrop, 4.5)
    val npTitleColor = CoverPalette.ensureContrast(if (preferBrightInk) Color.White else palette.inkPrimary, effectiveBottomBackdrop, 4.5)
    val npArtistColor = CoverPalette.ensureContrast(if (preferBrightInk) Color(0xFFE4E6EE) else palette.inkSecondary, effectiveBottomBackdrop, 4.5)
    val npTimeColor = CoverPalette.ensureContrast(if (preferBrightInk) Color(0xFFD6D9E4) else palette.inkSecondary, effectiveBottomBackdrop, 4.5)
    val npControlIconColor = CoverPalette.ensureContrast(if (preferBrightInk) Color.White else palette.inkPrimary, effectiveBottomBackdrop, 3.0)
    val npControlActiveColor = CoverPalette.ensureContrast(smoothArtPrimary, effectiveBottomBackdrop, 3.0)
    val npSeekAccent = CoverPalette.ensureContrast(smoothArtPrimary, effectiveBottomBackdrop, 3.0)
    val npDockContainer = when {
        palette.isLiquidGlass && palette.isLight -> Color.White.copy(alpha = 0.68f)
        palette.isLiquidGlass -> Color(0xFF1A1C26).copy(alpha = 0.62f)
        palette.isCleanLight -> palette.surfaceRaised
        palette.isLight -> palette.surface.copy(alpha = 0.94f)
        else -> Color(0xFF1A1C26)
    }
    val npDockBorderColor = when {
        palette.isLiquidGlass && palette.isLight -> palette.inkPrimary.copy(alpha = 0.16f)
        palette.isLiquidGlass -> Color.White.copy(alpha = 0.24f)
        palette.isLight -> palette.border
        else -> palette.borderSubtle
    }
    val npDockEffectiveBg = CoverPalette.compositeOver(npDockContainer, effectiveBottomBackdrop)

    BackHandler { onCollapse() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                rootTopLeft.value = coords.positionInRoot()
            }
            .then(
                if (interactiveDragEnabled) {
                    Modifier
                } else {
                    Modifier.offset { IntOffset(0, animatedDragY.roundToInt().coerceAtLeast(0)) }
                }
            )
            .graphicsLayer {
                if (interactiveDragEnabled) {
                    val p = readProgress()
                    clip = p < 0.999f
                    shape = expandContainerShape
                    // Soft fade in the final 12% so container unmounts seamlessly into MiniPlayerBar with zero flash
                    alpha = if (p >= 0.12f) 1f else (p / 0.12f).coerceIn(0f, 1f)
                }
            }
            .pointerInput(interactiveDragEnabled) {
                if (interactiveDragEnabled) {
                    val velocityTracker = VelocityTracker()
                    detectVerticalDragGestures(
                        onDragStart = {
                            velocityTracker.resetTracking()
                            onDragProgressStart?.invoke()
                        },
                        onDragEnd = {
                            val vy = velocityTracker.calculateVelocity().y
                            onDragProgressEnd?.invoke(vy)
                        },
                        onDragCancel = {
                            onDragProgressEnd?.invoke(0f)
                        },
                        onVerticalDrag = { change, dragAmount ->
                            velocityTracker.addPosition(change.uptimeMillis, change.position)
                            onDragProgressDelta?.invoke(dragAmount)
                        }
                    )
                } else {
                    detectVerticalDragGestures(
                        onDragEnd = {
                            if (dragY > 180f) {
                                onCollapse()
                            }
                            dragY = 0f
                        },
                        onDragCancel = { dragY = 0f },
                        onVerticalDrag = { _, dragAmount ->
                            val next = dragY + dragAmount
                            dragY = if (next >= 0f) next else next * 0.15f // Rubber band up
                        }
                    )
                }
            }
    ) {
        if (palette.isCleanLight) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(palette.background)
            )
        } else {
            // Full-bleed artwork-derived gradient base
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = if (palette.isLight) {
                                listOf(smoothBgTop, smoothBgMid, smoothBgBottom)
                            } else {
                                listOf(smoothBgTop, smoothBgBottom, smoothBgBottom.copy(alpha = 0.96f))
                            }
                        )
                    )
            )

            // Real blurred album artwork of the currently playing track (Android 9+ compatible)
            artPalette.blurredBackdrop?.let { blurred ->
                Image(
                    bitmap = blurred,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alpha = if (palette.isLight) 0.48f else if (artPalette.isMonochrome) 0.28f else if (palette.isLiquidGlass) 0.72f else 0.68f,
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Readability veil tinted softly so cover colors and moving blobs stay vivid on Dark, Light, and Glass
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = if (palette.isLight) {
                                listOf(
                                    Color.White.copy(alpha = 0.20f),
                                    Color.White.copy(alpha = 0.28f),
                                    Color.White.copy(alpha = 0.48f)
                                )
                            } else if (artPalette.isMonochrome) {
                                listOf(
                                    Color.Black.copy(alpha = 0.45f),
                                    Color.Black.copy(alpha = 0.68f),
                                    Color.Black.copy(alpha = 0.88f)
                                )
                            } else if (palette.isLiquidGlass) {
                                listOf(
                                    Color.Black.copy(alpha = 0.14f),
                                    Color.Black.copy(alpha = 0.24f),
                                    Color.Black.copy(alpha = 0.44f)
                                )
                            } else {
                                listOf(
                                    Color.Black.copy(alpha = 0.12f),
                                    Color.Black.copy(alpha = 0.22f),
                                    Color.Black.copy(alpha = 0.48f)
                                )
                            }
                        )
                    )
            )

            // Moving Aurora blobs on Dark, Light, and Glass themes (never on Clean Light)
            val auroraColors = remember(artPalette.auroraColors, smoothArtPrimary, smoothArtSecondary, playback.isCrossfading, palette.secondary) {
                when {
                    playback.isCrossfading -> CoverPalette.around(palette.secondary)
                    artPalette.auroraColors.isNotEmpty() -> artPalette.auroraColors
                    else -> listOf(smoothArtPrimary, smoothArtSecondary) + CoverPalette.around(smoothArtPrimary)
                }
            }
            AuroraBackground(
                colors = auroraColors,
                motionEnabled = motion.enableAmbientMesh,
                alpha = when {
                    palette.isLight -> 0.46f
                    artPalette.isMonochrome -> 0.42f
                    palette.isLiquidGlass -> 0.82f
                    else -> 0.88f
                },
                veilStrength = if (palette.isLight) 0.10f else 0.45f,
                modifier = Modifier.fillMaxSize()
            )
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            val isLandscapeTwoPane = maxWidth >= 600.dp && maxWidth > maxHeight * 1.15f
            val isShortPortrait = !isLandscapeTwoPane && maxHeight < 580.dp
            val contentMaxWidth = if (isLandscapeTwoPane) 1120.dp else 560.dp
            // Portrait phone: visualizer box spans ~78% of screen width (so inner circular cover is ~55%);
            // scale down smoothly only when height requires it.
            val portraitHeroBoxSize = minOf(
                maxWidth * 0.78f,
                (maxWidth - 48.dp).coerceAtLeast(180.dp),
                (maxHeight * 0.46f).coerceAtLeast(180.dp)
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = contentMaxWidth)
                    .align(Alignment.Center)
                    .padding(horizontal = if (isLandscapeTwoPane) 28.dp else 24.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
            // Grabber handle
            Box(
                modifier = Modifier
                    .graphicsLayer {
                        val p = if (interactiveDragEnabled) readProgress() else 1f
                        alpha = if (interactiveDragEnabled) nowPlayingExpandContentAlpha(p) else 1f
                        translationY = if (interactiveDragEnabled) nowPlayingExpandContentOffsetYPx(p, maxRisePx * 0.6f) else 0f
                    }
                    .width(42.dp)
                    .height(5.dp)
                    .clip(CircleShape)
                    .background(npHeaderIconColor.copy(alpha = 0.42f))
            )

            // Top Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        val p = if (interactiveDragEnabled) readProgress() else 1f
                        alpha = if (interactiveDragEnabled) nowPlayingExpandContentAlpha(p) else 1f
                        translationY = if (interactiveDragEnabled) nowPlayingExpandContentOffsetYPx(p, maxRisePx * 0.7f) else 0f
                    }
                    .padding(top = 6.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(
                    onClick = onCollapse,
                    modifier = Modifier.testTag("now_playing_collapse_button")
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_ui_keyboard_arrow_down),
                        contentDescription = "Collapse player",
                        tint = npHeaderIconColor,
                        modifier = Modifier.size(30.dp)
                    )
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 4.dp)
                ) {
                    Text(
                        text = if (playback.isCrossfading) "BLENDING DECKS" else "NOW PLAYING",
                        style = MonoBadgeStyle,
                        color = if (playback.isCrossfading) {
                            CoverPalette.ensureContrast(smoothArtSecondary, effectiveTopBackdrop, 4.5)
                        } else npHeaderLabelColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (audioModEnabled) {
                        Text(
                            text = audioModLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = npHeaderAccentColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else if (crossfadeSeconds > 0) {
                        Text(
                            text = "Crossfade ${crossfadeSeconds}s",
                            style = MaterialTheme.typography.labelSmall,
                            color = npHeaderLabelColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = {
                            motion.tick(haptics)
                            onAddToPlaylist()
                        },
                        modifier = Modifier.testTag("now_playing_add_to_playlist_button")
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_ui_add),
                            contentDescription = "Add to playlist",
                            tint = npHeaderIconColor,
                            modifier = Modifier.size(23.dp)
                        )
                    }
                    IconButton(
                        onClick = onToggleLyricsView,
                        modifier = Modifier.testTag("now_playing_lyrics_toggle_button")
                    ) {
                        Icon(
                            painter = painterResource(if (showLyricsView) R.drawable.ic_ui_text_fields_filled else R.drawable.ic_ui_text_fields),
                            contentDescription = if (showLyricsView) "Show cover" else "Show lyrics",
                            tint = if (showLyricsView) npHeaderAccentColor else npHeaderIconColor,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    AnimatedFavoriteHeartButton(
                        isFavorite = isFavorite,
                        onToggle = onToggleFavorite,
                        activeTint = npHeaderAccentColor,
                        inactiveTint = npHeaderIconColor,
                        iconSize = 24.dp,
                        modifier = Modifier.testTag("now_playing_fav_button")
                    )
                    Box {
                        IconButton(
                            onClick = { overflowMenuOpen = true },
                            modifier = Modifier.testTag("now_playing_overflow_button")
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_ui_more_vert),
                                contentDescription = "More track options",
                                tint = npHeaderIconColor,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        DropdownMenu(
                            expanded = overflowMenuOpen,
                            onDismissRequest = { overflowMenuOpen = false },
                            shape = RoundedCornerShape(18.dp),
                            containerColor = if (palette.isLiquidGlass) Color(0xFF141418).copy(alpha = 0.90f) else palette.sheetSurface,
                            border = if (palette.isLiquidGlass) BorderStroke(1.dp, palette.cardBorderBrush()) else null
                        ) {
                            DropdownMenuItem(
                                text = { Text(androidx.compose.ui.res.stringResource(com.example.R.string.action_cover_look_again), color = palette.inkPrimary) },
                                leadingIcon = { Icon(painterResource(R.drawable.ic_ui_image), null, tint = smoothArtPrimary) },
                                onClick = {
                                    overflowMenuOpen = false
                                    onRefetchCoverArt()
                                },
                                modifier = Modifier.testTag("cover_look_again_menu_item")
                            )
                            if (coverArtBytes != null || !effectiveEmbeddedArtUri.isNullOrBlank()) {
                                DropdownMenuItem(
                                    text = { Text(androidx.compose.ui.res.stringResource(com.example.R.string.action_cover_is_wrong), color = palette.inkPrimary) },
                                    leadingIcon = { Icon(painterResource(R.drawable.ic_ui_close), null, tint = palette.error) },
                                    onClick = {
                                        overflowMenuOpen = false
                                        onRejectCoverArt()
                                    },
                                    modifier = Modifier.testTag("cover_wrong_menu_item")
                                )
                            }
                            if (coverArtBytes != null) {
                                DropdownMenuItem(
                                    text = { Text("Clear fetched cover", color = palette.inkPrimary) },
                                    leadingIcon = { Icon(painterResource(R.drawable.ic_ui_delete_outline), null, tint = palette.inkSecondary) },
                                    onClick = {
                                        overflowMenuOpen = false
                                        onClearCoverArt()
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Refetch lyrics", color = palette.inkPrimary) },
                                leadingIcon = { Icon(painterResource(R.drawable.ic_ui_refresh), null, tint = smoothArtPrimary) },
                                onClick = {
                                    overflowMenuOpen = false
                                    onRetryLyricsSearch()
                                }
                            )
                            if (lyrics != null) {
                                DropdownMenuItem(
                                    text = { Text("Clear lyrics", color = palette.inkPrimary) },
                                    leadingIcon = { Icon(painterResource(R.drawable.ic_ui_delete_outline), null, tint = palette.inkSecondary) },
                                    onClick = {
                                        overflowMenuOpen = false
                                        onClearLyrics()
                                    }
                                )
                            }
                        }
                    }
                }
            }

            if (!isLandscapeTwoPane && !isShortPortrait) {
                Spacer(Modifier.weight(0.5f))
            }

            val heroPane: @Composable (Modifier) -> Unit = { paneModifier ->
                Column(
                    modifier = paneModifier,
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    if (showLyricsView) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (isLandscapeTwoPane) Modifier.fillMaxHeight()
                                    else if (isShortPortrait) Modifier.heightIn(min = 220.dp, max = 320.dp)
                                    else Modifier.weight(1f)
                                )
                        ) {
                            NowPlayingLyricsCard(
                                lyrics = lyrics,
                                isLoading = isLyricsLoading,
                                positionMs = positionMs,
                                accentColor = smoothArtPrimary,
                                onSeek = onSeek,
                                onClose = onToggleLyricsView,
                                onClearLyrics = onClearLyrics,
                                onOpenSearchDialog = onOpenLyricsSearch,
                                onRetrySearch = onRetryLyricsSearch,
                                hasSeenMissingLyricsPrompt = hasSeenMissingLyricsPrompt,
                                onPickLyricsFile = onPickLyricsFile,
                                onDismissMissingLyricsPrompt = onDismissMissingLyricsPrompt,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    } else {
                // One-time inline Missing Cover banner (Find / X)
                val showMissingCoverBanner = track.albumArtUri.isNullOrBlank() &&
                    (coverArtBytes == null || coverArtBytes.isEmpty()) &&
                    !hasSeenMissingCoverPrompt
                AnimatedVisibility(
                    visible = showMissingCoverBanner,
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = smoothArtPrimary.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, smoothArtPrimary.copy(alpha = 0.40f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                            .testTag("missing_cover_prompt_banner")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_ui_image),
                                contentDescription = null,
                                tint = smoothArtPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Missing cover art?",
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.inkPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            if (isCoverFetching) {
                                CircularProgressIndicator(
                                    color = smoothArtPrimary,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                            } else {
                                androidx.compose.material3.TextButton(
                                    onClick = {
                                        onDismissMissingCoverPrompt()
                                        onFindCoverArt()
                                    },
                                    modifier = Modifier.testTag("missing_cover_find_button")
                                ) {
                                    Text("Find", color = smoothArtPrimary, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            IconButton(
                                onClick = onDismissMissingCoverPrompt,
                                modifier = Modifier.testTag("missing_cover_dismiss_button")
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_ui_close),
                                    contentDescription = "Dismiss cover art prompt",
                                    tint = palette.inkMuted,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                // Circular Artwork with live FFT Radial Bar Visualizer & swipe-to-skip gesture
                Box(
                    modifier = Modifier
                        .then(
                            if (isLandscapeTwoPane) {
                                Modifier
                                    .fillMaxHeight(0.92f)
                                    .aspectRatio(1f, matchHeightConstraintsFirst = true)
                            } else {
                                Modifier.size(portraitHeroBoxSize)
                            }
                        )
                        .pointerInput(track.id) {
                            detectHorizontalDragGestures(
                                onDragEnd = {
                                    when {
                                        artSwipeX < -120f -> {
                                            motion.tick(haptics)
                                            onSkipNext()
                                        }
                                        artSwipeX > 120f -> {
                                            motion.tick(haptics)
                                            onSkipPrevious()
                                        }
                                    }
                                    artSwipeX = 0f
                                },
                                onDragCancel = { artSwipeX = 0f },
                                onHorizontalDrag = { _, delta ->
                                    artSwipeX = (artSwipeX + delta).coerceIn(-180f, 180f)
                                }
                            )
                        }
                        .graphicsLayer {
                            val p = if (interactiveDragEnabled) readProgress() else 1f
                            val expandAlpha = if (interactiveDragEnabled) nowPlayingExpandContentAlpha(p) else 1f
                            val rise = if (interactiveDragEnabled) nowPlayingExpandContentOffsetYPx(p, maxRisePx) else 0f
                            translationX = animatedArtSwipeX * 0.45f
                            translationY = rise
                            rotationZ = if (motion.enableSpringPhysics) animatedArtSwipeX * 0.02f else 0f
                            alpha = expandAlpha * (1f - (kotlin.math.abs(animatedArtSwipeX) / 520f).coerceIn(0f, 0.35f))
                        },
                    contentAlignment = Alignment.Center
                ) {
                    TempoRadialArtworkVisualizer(
                        artUri = effectiveEmbeddedArtUri,
                        contentDescription = "${track.title} cover art",
                        isPlaying = playback.isPlaying,
                        audioModEnabled = audioModEnabled,
                        isCrossfading = playback.isCrossfading,
                        trackUri = track.uri,
                        durationMs = playback.durationMs.coerceAtLeast(track.durationMs),
                        positionMsFlow = positionMsFlow,
                        audioEnergyFlow = audioEnergyFlow,
                        visualizerStrength = visualizerStrength,
                        visualizerBandsFlow = visualizerBandsFlow,
                        artworkPrimary = smoothArtPrimary,
                        artworkSecondary = smoothArtSecondary,
                        artworkShadow = smoothArtShadow,
                        coverArtBytes = coverArtBytes,
                        artworkRevision = artworkRevision,
                        contentZoom = artPalette.contentZoom,
                        isVisible = !showLyricsView,
                        hideCoverArt = hideCoverArt,
                        onCoverBoundsChanged = onCoverBoundsChanged,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                    }
                }
            }

            val controlsPane: @Composable (Modifier) -> Unit = { paneModifier ->
                Column(
                    modifier = paneModifier.graphicsLayer {
                        val p = if (interactiveDragEnabled) readProgress() else 1f
                        alpha = if (interactiveDragEnabled) nowPlayingExpandContentAlpha(p) else 1f
                        translationY = if (interactiveDragEnabled) nowPlayingExpandContentOffsetYPx(p, maxRisePx) else 0f
                    },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {

            // Crossfade pill animation
            AnimatedVisibility(
                visible = playback.isCrossfading,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                TempoStatusBadge(
                    label = "Equal-Power Crossfade ${(crossfadeProgress * 100).roundToInt()}%",
                    accentColor = smoothArtSecondary,
                    containerColor = smoothArtSecondary.copy(alpha = 0.22f),
                    modifier = Modifier.padding(bottom = 10.dp)
                )
            }

            // Dismissible context-aware Audio Mod suggestion (never auto-applied)
            val suggestedId = contextHint?.suggestedPresetId
            val suggestionReason = contextHint?.suggestionReason
            val showContextBanner = contextSuggestionsEnabled &&
                !showLyricsView &&
                !playback.isCrossfading &&
                !suggestedId.isNullOrBlank() &&
                !suggestionReason.isNullOrBlank() &&
                suggestedId != dismissedContextPresetId
            AnimatedVisibility(
                visible = showContextBanner,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                if (suggestionReason != null) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = smoothArtPrimary.copy(alpha = 0.18f),
                        border = BorderStroke(1.dp, smoothArtPrimary.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(onClick = onApplyContextHint)
                            .testTag("np_context_suggestion_card")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_ui_auto_awesome),
                                contentDescription = null,
                                tint = smoothArtPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = suggestionReason,
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.inkPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Tap to apply Audio Mod • ${contextHint.outputLabel}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.inkSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = onDismissContextHint,
                                modifier = Modifier.testTag("np_dismiss_context_hint")
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_ui_close),
                                    contentDescription = "Dismiss suggestion",
                                    tint = palette.inkMuted,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Track Info
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.Start
            ) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.headlineMedium,
                    color = npTitleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "${track.artist} — ${track.album}",
                    style = MaterialTheme.typography.bodyLarge,
                    color = npArtistColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(Modifier.height(10.dp))

            // Seek bar: Waveform when selected and cached peaks are ready; normal bar with glassy thumb otherwise
            if (seekBarStyle == SeekBarStyle.WAVEFORM && waveformPeaks != null) {
                TempoWaveformSeekBar(
                    peaks = waveformPeaks,
                    positionMs = positionMs,
                    durationMs = playback.durationMs,
                    onSeek = onSeek,
                    activeColor = npSeekAccent,
                    elapsedColor = npTimeColor,
                    remainingColor = npTimeColor
                )
            } else {
                TempoLiquidScrubber(
                    positionMs = positionMs,
                    durationMs = playback.durationMs,
                    onSeek = onSeek,
                    activeColor = npSeekAccent,
                    secondaryColor = CoverPalette.ensureContrast(smoothArtSecondary, effectiveBottomBackdrop, 3.0),
                    showGlassThumb = palette.isLiquidGlass,
                    elapsedColor = npTimeColor,
                    remainingColor = npTimeColor
                )
            }

            Spacer(Modifier.height(22.dp))

            // Primary Transport Controls (Phase 3: restored previous playback icons + circular glass play button)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = {
                        motion.tick(haptics)
                        onToggleShuffle()
                    },
                    modifier = Modifier.testTag("np_shuffle_button")
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_np_shuffle),
                        contentDescription = "Shuffle",
                        tint = if (playback.shuffleEnabled) npControlActiveColor else npControlIconColor.copy(alpha = 0.85f),
                        modifier = Modifier.size(23.dp)
                    )
                }

                IconButton(
                    onClick = {
                        motion.tick(haptics)
                        onSkipPrevious()
                    },
                    modifier = Modifier
                        .size(56.dp)
                        .testTag("np_prev_button")
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_np_skip_previous),
                        contentDescription = "Previous track",
                        tint = npControlIconColor,
                        modifier = Modifier.size(36.dp)
                    )
                }

                if (palette.isLiquidGlass) {
                    val glassPlayFill = if (palette.isLight) {
                        Color.White.copy(alpha = 0.65f)
                    } else {
                        Color.White.copy(alpha = 0.14f)
                    }
                    val glassPlayEffectiveBg = CoverPalette.compositeOver(glassPlayFill, effectiveBottomBackdrop)
                    val glassPlayIconTint = CoverPalette.ensureContrast(
                        if (palette.isLight) Color(0xFF101218) else Color.White,
                        glassPlayEffectiveBg,
                        3.0
                    )
                    Surface(
                        shape = CircleShape,
                        color = glassPlayFill,
                        border = BorderStroke(
                            width = 1.5.dp,
                            brush = Brush.linearGradient(
                                colors = if (palette.isLight) {
                                    listOf(
                                        Color.White,
                                        palette.inkPrimary.copy(alpha = 0.22f),
                                        Color.White.copy(alpha = 0.85f)
                                    )
                                } else {
                                    listOf(
                                        Color.White.copy(alpha = 0.78f),
                                        Color.White.copy(alpha = 0.16f),
                                        Color.Transparent,
                                        Color.White.copy(alpha = 0.52f)
                                    )
                                }
                            )
                        ),
                        shadowElevation = 0.dp,
                        modifier = Modifier
                            .size(72.dp)
                            .tempoPressScale(targetScale = 0.92f)
                            .clip(CircleShape)
                            .clickable {
                                motion.confirm(haptics)
                                onTogglePlayPause()
                            }
                            .testTag("np_play_pause_button")
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            Color.White.copy(alpha = if (palette.isLight) 0.35f else 0.22f),
                                            Color.White.copy(alpha = 0.04f),
                                            Color.White.copy(alpha = 0.10f)
                                        )
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                painter = painterResource(if (playback.isPlaying) R.drawable.ic_np_pause else R.drawable.ic_np_play_arrow),
                                contentDescription = if (playback.isPlaying) "Pause" else "Play",
                                tint = glassPlayIconTint,
                                modifier = Modifier.size(38.dp)
                            )
                        }
                    }
                } else {
                    val solidPlayFill = if (palette.isLight) palette.darkSurface else npControlActiveColor
                    val solidPlayIconTint = contrastingInk(solidPlayFill)
                    Surface(
                        shape = CircleShape,
                        color = solidPlayFill,
                        shadowElevation = 0.dp,
                        modifier = Modifier
                            .size(72.dp)
                            .tempoPressScale(targetScale = 0.92f)
                            .clip(CircleShape)
                            .clickable {
                                motion.confirm(haptics)
                                onTogglePlayPause()
                            }
                            .testTag("np_play_pause_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                painter = painterResource(if (playback.isPlaying) R.drawable.ic_np_pause else R.drawable.ic_np_play_arrow),
                                contentDescription = if (playback.isPlaying) "Pause" else "Play",
                                tint = solidPlayIconTint,
                                modifier = Modifier.size(38.dp)
                            )
                        }
                    }
                }

                IconButton(
                    onClick = {
                        motion.tick(haptics)
                        onSkipNext()
                    },
                    modifier = Modifier
                        .size(56.dp)
                        .testTag("np_next_button")
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_np_skip_next),
                        contentDescription = "Next track",
                        tint = npControlIconColor,
                        modifier = Modifier.size(36.dp)
                    )
                }

                IconButton(
                    onClick = {
                        motion.tick(haptics)
                        onCycleRepeat()
                    },
                    modifier = Modifier.testTag("np_repeat_button")
                ) {
                    Icon(
                        painter = painterResource(
                            when (playback.repeatMode) {
                                RepeatMode.ONE -> R.drawable.ic_np_repeat_one
                                RepeatMode.ALL, RepeatMode.OFF -> R.drawable.ic_np_repeat
                            }
                        ),
                        contentDescription = "Repeat mode",
                        tint = if (playback.repeatMode != RepeatMode.OFF) npControlActiveColor else npControlIconColor.copy(alpha = 0.85f),
                        modifier = Modifier.size(23.dp)
                    )
                }
            }

            Spacer(Modifier.height(28.dp))

            // Bottom Studio Action Bar (glass sheen border only on Liquid Glass; solid clean dock otherwise)
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = npDockContainer,
                border = if (palette.isLiquidGlass) {
                    BorderStroke(
                        1.dp,
                        if (audioModEnabled || equalizerEnabled) npControlActiveColor.copy(alpha = 0.65f) else npDockBorderColor
                    )
                } else {
                    BorderStroke(
                        1.dp,
                        if (audioModEnabled || equalizerEnabled) npControlActiveColor.copy(alpha = 0.45f) else npDockBorderColor
                    )
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StudioPillAction(
                        icon = TempoIconRef.Vector(TempoIcons.AudioModWave),
                        label = if (audioModEnabled) audioModLabel else "Audio Mod",
                        active = audioModEnabled,
                        accentColor = npControlActiveColor,
                        inactiveBackdrop = npDockEffectiveBg,
                        onClick = onOpenAudioMod,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("np_audio_mod_button")
                    )

                    StudioPillAction(
                        icon = TempoIconRef.Res(if (equalizerEnabled) R.drawable.ic_ui_equalizer_filled else R.drawable.ic_ui_equalizer),
                        label = "Equalizer",
                        active = equalizerEnabled,
                        accentColor = npControlActiveColor,
                        inactiveBackdrop = npDockEffectiveBg,
                        onClick = onOpenEqualizer,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("np_equalizer_button")
                    )

                    val timerActive = playback.sleepTimerRemainingMs != null || playback.sleepTimerEndOfTrack
                    val timerLabel = when {
                        playback.sleepTimerEndOfTrack -> "Track end"
                        playback.sleepTimerRemainingMs != null -> formatDuration(playback.sleepTimerRemainingMs)
                        else -> "Sleep"
                    }
                    StudioPillAction(
                        icon = TempoIconRef.Res(if (timerActive) R.drawable.ic_ui_bedtime_filled else R.drawable.ic_ui_bedtime),
                        label = timerLabel,
                        active = timerActive,
                        accentColor = npControlActiveColor,
                        inactiveBackdrop = npDockEffectiveBg,
                        onClick = onOpenSleepTimer,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("np_sleep_timer_button")
                    )

                    StudioPillAction(
                        icon = TempoIconRef.Res(R.drawable.ic_ui_queue_music),
                        label = "Up Next",
                        active = false,
                        accentColor = npControlActiveColor,
                        inactiveBackdrop = npDockEffectiveBg,
                        onClick = onOpenQueue,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("np_queue_button")
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
                }
            }

            if (isLandscapeTwoPane) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(28.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    heroPane(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                    controlsPane(
                        Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                    )
                }
            } else if (isShortPortrait) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    heroPane(Modifier.fillMaxWidth())
                    controlsPane(Modifier.fillMaxWidth())
                }
            } else {
                heroPane(
                    Modifier
                        .fillMaxWidth()
                        .then(if (showLyricsView) Modifier.weight(10f) else Modifier)
                )
                Spacer(Modifier.weight(0.6f))
                controlsPane(Modifier.fillMaxWidth())
            }
        }
        }
    }
}

@Composable
private fun StudioPillAction(
    icon: TempoIconRef,
    label: String,
    active: Boolean,
    accentColor: Color = LocalTempoPalette.current.primary,
    inactiveBackdrop: Color = LocalTempoPalette.current.background,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalTempoPalette.current
    val bg by animateColorAsState(
        targetValue = if (active) accentColor.copy(alpha = 0.22f) else Color.Transparent,
        label = "studio_pill_bg"
    )
    val effectiveBg = CoverPalette.compositeOver(bg, inactiveBackdrop)
    val preferredTint = if (active) {
        accentColor
    } else if (palette.isLight) {
        palette.inkPrimary
    } else {
        Color.White
    }
    val contentTint by animateColorAsState(
        targetValue = CoverPalette.ensureContrast(preferredTint, effectiveBg, 4.5),
        label = "studio_pill_tint"
    )
    Column(
        modifier = modifier
            .heightIn(min = 54.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            painter = icon.asPainter(),
            contentDescription = label,
            tint = contentTint,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.sp,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium
            ),
            color = contentTint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
