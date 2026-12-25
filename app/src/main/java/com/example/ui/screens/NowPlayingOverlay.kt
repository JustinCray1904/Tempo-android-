package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.DeleteOutline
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
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.data.model.RepeatMode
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
import com.example.ui.icons.TempoIcons
import com.example.ui.motion.LocalMotionConfig
import com.example.ui.motion.tempoPressScale
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Videocam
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
import com.example.ui.theme.contrastingInk
import kotlinx.coroutines.flow.StateFlow
import com.example.intelligence.AudioContextHint
import com.example.ui.theme.CoverPalette
import com.example.ui.theme.LocalTempoPalette
import com.example.ui.theme.MonoBadgeStyle
import kotlin.math.roundToInt

/**
 * Floating frosted Mini Player pill anchored cleanly above the bottom navigation bar.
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
    coverArtBytes: ByteArray? = null,
    artworkRevision: Int = 0,
    modifier: Modifier = Modifier
) {
    val palette = LocalTempoPalette.current
    val motion = LocalMotionConfig.current
    val haptics = LocalHapticFeedback.current
    val positionMs by positionMsFlow.collectAsStateWithLifecycle()
    val progress = if (playback.durationMs > 0L) {
        (positionMs.toFloat() / playback.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    val accentBorder = when {
        playback.isCrossfading -> palette.secondary
        audioModName != null -> palette.primary
        else -> null
    }
    val elevation = if (motion.enableSpringPhysics) 18.dp else 6.dp

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = palette.glassBar,
        border = BorderStroke(1.dp, palette.cardBorderBrush(accentBorder)),
        shadowElevation = elevation,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .shadow(
                elevation = elevation,
                shape = RoundedCornerShape(18.dp),
                ambientColor = Color.Black.copy(alpha = 0.58f),
                spotColor = Color.Black.copy(alpha = 0.68f)
            )
            .tempoPressScale(targetScale = 0.98f)
            .clip(RoundedCornerShape(18.dp))
            .clickable {
                motion.tick(haptics)
                onExpand()
            }
            .testTag("mini_player_bar")
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(contentAlignment = Alignment.Center) {
                    TempoArtwork(
                        artUri = track.albumArtUri,
                        contentDescription = "${track.title} artwork",
                        cornerRadius = 11.dp,
                        artBytes = coverArtBytes,
                        revision = artworkRevision,
                        modifier = Modifier.size(44.dp)
                    )
                    if (playback.isPlaying) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(Color.Black.copy(alpha = 0.45f)),
                            contentAlignment = Alignment.Center
                        ) {
                            AnimatedEqualizerBars(isPlaying = true, color = palette.primaryHighlight)
                        }
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.inkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = if (playback.isCrossfading) "Crossfading..." else track.artist,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (playback.isCrossfading) palette.secondary else palette.inkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (audioModName != null && !playback.isCrossfading) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "• $audioModName",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.primary,
                                maxLines = 1
                            )
                        }
                    }
                }

                IconButton(
                    onClick = {
                        motion.tick(haptics)
                        onTogglePlayPause()
                    },
                    modifier = Modifier.testTag("mini_play_pause_button")
                ) {
                    Icon(
                        imageVector = if (playback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (playback.isPlaying) "Pause" else "Play",
                        tint = palette.inkPrimary,
                        modifier = Modifier.size(28.dp)
                    )
                }
                IconButton(
                    onClick = {
                        motion.tick(haptics)
                        onSkipNext()
                    },
                    modifier = Modifier.testTag("mini_next_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = "Next track",
                        tint = palette.inkPrimary,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }

            // Slim progress line hugging the bottom rim
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(palette.inkPrimary.copy(alpha = 0.08f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress)
                        .height(2.dp)
                        .background(if (playback.isCrossfading) palette.secondary else palette.primary)
                )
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
    modifier: Modifier = Modifier
) {
    val palette = LocalTempoPalette.current
    val motion = LocalMotionConfig.current
    val haptics = LocalHapticFeedback.current
    val positionMs by videoPositionMsFlow.collectAsStateWithLifecycle()
    val dur = videoSnapshot.durationMs.coerceAtLeast(video.durationMs)
    val progress = if (dur > 0L) (positionMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f) else 0f
    val elevation = if (motion.enableSpringPhysics) 18.dp else 6.dp

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = palette.glassBar,
        border = BorderStroke(1.dp, palette.cardBorderBrush(palette.secondary)),
        shadowElevation = elevation,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .shadow(
                elevation = elevation,
                shape = RoundedCornerShape(18.dp),
                ambientColor = Color.Black.copy(alpha = 0.58f),
                spotColor = Color.Black.copy(alpha = 0.68f)
            )
            .tempoPressScale(targetScale = 0.98f)
            .clip(RoundedCornerShape(18.dp))
            .clickable {
                motion.tick(haptics)
                onExpand()
            }
            .testTag("mini_video_player_bar")
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .width(74.dp)
                        .height(44.dp)
                        .clip(RoundedCornerShape(10.dp))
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
                            imageVector = Icons.Rounded.Videocam,
                            contentDescription = null,
                            tint = palette.secondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = video.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.inkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (videoSnapshot.isPlaying) {
                            "Playing video • ${formatDuration(positionMs)}"
                        } else {
                            "Video paused • ${video.folderName}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.secondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(
                    onClick = {
                        motion.tick(haptics)
                        onTogglePlayPause()
                    },
                    modifier = Modifier.testTag("mini_video_play_pause_button")
                ) {
                    Icon(
                        imageVector = if (videoSnapshot.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (videoSnapshot.isPlaying) "Pause video" else "Play video",
                        tint = palette.inkPrimary,
                        modifier = Modifier.size(28.dp)
                    )
                }

                IconButton(
                    onClick = {
                        motion.tick(haptics)
                        onClose()
                    },
                    modifier = Modifier.testTag("mini_video_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close video",
                        tint = palette.inkSecondary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(palette.inkPrimary.copy(alpha = 0.08f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress)
                        .height(2.dp)
                        .background(palette.secondary)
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
    onOpenSleepTimer: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val palette = LocalTempoPalette.current
    val motion = LocalMotionConfig.current
    val haptics = LocalHapticFeedback.current
    val positionMs by positionMsFlow.collectAsStateWithLifecycle()
    val crossfadeProgress by crossfadeProgressFlow.collectAsStateWithLifecycle()
    var overflowMenuOpen by remember { mutableStateOf(false) }

    var artPalette by androidx.compose.runtime.remember(track.id) {
        androidx.compose.runtime.mutableStateOf(
            com.example.ui.theme.ArtworkColorExtractor.fallback(palette.primary, palette.secondary)
        )
    }
    val effectiveEmbeddedArtUri = if (skipEmbeddedArt) null else track.albumArtUri
    androidx.compose.runtime.LaunchedEffect(effectiveEmbeddedArtUri, coverArtBytes, artworkRevision, palette.primary, palette.secondary) {
        artPalette = if (coverArtBytes != null && coverArtBytes.isNotEmpty()) {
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
            com.example.ui.theme.ArtworkColorExtractor.fallback(palette.primary, palette.secondary)
        }
    }
    val lightWash = if (palette.isLight) {
        com.example.ui.theme.ArtworkColorExtractor.lightModeTintedWash(artPalette, palette.background)
    } else null
    val smoothArtPrimary by animateColorAsState(
        targetValue = lightWash?.controlPrimary ?: artPalette.primary,
        label = "art_primary"
    )
    val smoothArtSecondary by animateColorAsState(
        targetValue = lightWash?.controlSecondary ?: artPalette.secondary,
        label = "art_secondary"
    )
    val smoothArtShadow by animateColorAsState(targetValue = artPalette.shadow, label = "art_shadow")
    val smoothBgTop by animateColorAsState(
        targetValue = lightWash?.topWash ?: artPalette.backdropTop,
        label = "art_bg_top"
    )
    val smoothBgMid by animateColorAsState(
        targetValue = lightWash?.midWash ?: androidx.compose.ui.graphics.lerp(artPalette.backdropTop, artPalette.backdropBottom, 0.5f),
        label = "art_bg_mid"
    )
    val smoothBgBottom by animateColorAsState(
        targetValue = lightWash?.bottomWash ?: artPalette.backdropBottom,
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

    BackHandler { onCollapse() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .offset { IntOffset(0, animatedDragY.roundToInt().coerceAtLeast(0)) }
            .pointerInput(Unit) {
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
    ) {
        // Full-bleed artwork-derived gradient base (replaces hardcoded glass lilac backdrop)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = if (palette.isLight) {
                            listOf(
                                smoothBgTop,
                                smoothBgMid,
                                smoothBgBottom
                            )
                        } else {
                            listOf(
                                smoothBgTop,
                                smoothBgBottom,
                                Color.Black
                            )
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
                alpha = if (palette.isLight) 0.42f else if (artPalette.isMonochrome) 0.25f else if (palette.isLiquidGlass) 0.72f else 0.56f,
                modifier = Modifier.fillMaxSize()
            )
        }

        // Readability veil tinted softly by the artwork palette so text stays crisp
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = if (palette.isLight) {
                            listOf(
                                Color.White.copy(alpha = 0.14f),
                                Color.White.copy(alpha = 0.22f),
                                Color.White.copy(alpha = 0.48f)
                            )
                        } else if (artPalette.isMonochrome) {
                            listOf(
                                Color.Black.copy(alpha = 0.55f),
                                Color.Black.copy(alpha = 0.82f),
                                Color.Black
                            )
                        } else if (palette.isLiquidGlass) {
                            listOf(
                                Color.Black.copy(alpha = 0.16f),
                                Color.Black.copy(alpha = 0.28f),
                                Color.Black.copy(alpha = 0.52f)
                            )
                        } else {
                            listOf(
                                Color.Black.copy(alpha = 0.26f),
                                Color.Black.copy(alpha = 0.38f),
                                Color.Black.copy(alpha = 0.68f)
                            )
                        }
                    )
                )
        )

        // Liquid Aurora backdrop on dark / Liquid Glass themes (light theme intentionally unchanged)
        if (palette.isLight) {
            AmbientMeshBackdrop(
                isPlaying = playback.isPlaying,
                primaryGlow = smoothArtPrimary,
                secondaryGlow = if (playback.isCrossfading) palette.secondary else smoothArtSecondary,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            val auroraColors = remember(artPalette.auroraColors, smoothArtPrimary, playback.isCrossfading, palette.secondary) {
                when {
                    playback.isCrossfading -> CoverPalette.around(palette.secondary)
                    artPalette.auroraColors.isNotEmpty() -> artPalette.auroraColors
                    else -> CoverPalette.around(smoothArtPrimary)
                }
            }
            AuroraBackground(
                colors = auroraColors,
                motionEnabled = motion.enableAmbientMesh,
                alpha = if (artPalette.isMonochrome) 0.42f else if (palette.isLiquidGlass) 0.80f else 0.68f,
                veilStrength = 1f,
                modifier = Modifier.fillMaxSize()
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 560.dp)
                .align(Alignment.Center)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Grabber handle
            Box(
                modifier = Modifier
                    .width(42.dp)
                    .height(5.dp)
                    .clip(CircleShape)
                    .background(palette.inkPrimary.copy(alpha = 0.25f))
            )

            // Top Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(
                    onClick = onCollapse,
                    modifier = Modifier.testTag("now_playing_collapse_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Collapse player",
                        tint = palette.inkPrimary,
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
                        color = if (playback.isCrossfading) smoothArtSecondary else palette.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (audioModEnabled) {
                        Text(
                            text = audioModLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = smoothArtPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else if (crossfadeSeconds > 0) {
                        Text(
                            text = "Crossfade ${crossfadeSeconds}s",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.inkSecondary,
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
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Add to playlist",
                            tint = palette.inkSecondary,
                            modifier = Modifier.size(23.dp)
                        )
                    }
                    IconButton(
                        onClick = onToggleLyricsView,
                        modifier = Modifier.testTag("now_playing_lyrics_toggle_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.TextFields,
                            contentDescription = if (showLyricsView) "Show cover" else "Show lyrics",
                            tint = if (showLyricsView) smoothArtPrimary else palette.inkSecondary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    AnimatedFavoriteHeartButton(
                        isFavorite = isFavorite,
                        onToggle = onToggleFavorite,
                        activeTint = smoothArtPrimary,
                        inactiveTint = palette.inkSecondary,
                        iconSize = 24.dp,
                        modifier = Modifier.testTag("now_playing_fav_button")
                    )
                    Box {
                        IconButton(
                            onClick = { overflowMenuOpen = true },
                            modifier = Modifier.testTag("now_playing_overflow_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = "More track options",
                                tint = palette.inkSecondary,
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
                                leadingIcon = { Icon(Icons.Rounded.Image, null, tint = smoothArtPrimary) },
                                onClick = {
                                    overflowMenuOpen = false
                                    onRefetchCoverArt()
                                },
                                modifier = Modifier.testTag("cover_look_again_menu_item")
                            )
                            if (coverArtBytes != null || !effectiveEmbeddedArtUri.isNullOrBlank()) {
                                DropdownMenuItem(
                                    text = { Text(androidx.compose.ui.res.stringResource(com.example.R.string.action_cover_is_wrong), color = palette.inkPrimary) },
                                    leadingIcon = { Icon(Icons.Rounded.Close, null, tint = palette.error) },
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
                                    leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null, tint = palette.inkSecondary) },
                                    onClick = {
                                        overflowMenuOpen = false
                                        onClearCoverArt()
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Refetch lyrics", color = palette.inkPrimary) },
                                leadingIcon = { Icon(Icons.Rounded.Refresh, null, tint = smoothArtPrimary) },
                                onClick = {
                                    overflowMenuOpen = false
                                    onRetryLyricsSearch()
                                }
                            )
                            if (lyrics != null) {
                                DropdownMenuItem(
                                    text = { Text("Clear lyrics", color = palette.inkPrimary) },
                                    leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null, tint = palette.inkSecondary) },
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

            Spacer(Modifier.weight(0.5f))

            if (showLyricsView) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(10f)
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
                                imageVector = Icons.Rounded.Image,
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
                                    imageVector = Icons.Rounded.Close,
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
                        .fillMaxWidth()
                        .aspectRatio(1f)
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
                            translationX = animatedArtSwipeX * 0.45f
                            rotationZ = if (motion.enableSpringPhysics) animatedArtSwipeX * 0.02f else 0f
                            alpha = 1f - (kotlin.math.abs(animatedArtSwipeX) / 520f).coerceIn(0f, 0.35f)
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
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            Spacer(Modifier.weight(0.6f))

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
                                imageVector = Icons.Rounded.AutoAwesome,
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
                                    imageVector = Icons.Rounded.Close,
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
                    color = palette.inkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "${track.artist} — ${track.album}",
                    style = MaterialTheme.typography.bodyLarge,
                    color = palette.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(Modifier.height(10.dp))

            // Liquid scrub bar (always driven by playing song's artwork colors)
            TempoLiquidScrubber(
                positionMs = positionMs,
                durationMs = playback.durationMs,
                onSeek = onSeek,
                activeColor = smoothArtPrimary,
                secondaryColor = smoothArtSecondary
            )

            Spacer(Modifier.height(14.dp))

            // Primary Transport Controls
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
                        imageVector = Icons.Rounded.Shuffle,
                        contentDescription = "Shuffle",
                        tint = if (playback.shuffleEnabled) smoothArtPrimary else palette.inkSecondary,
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
                        imageVector = Icons.Rounded.SkipPrevious,
                        contentDescription = "Previous track",
                        tint = palette.inkPrimary,
                        modifier = Modifier.size(36.dp)
                    )
                }

                val glassPlayButton = palette.isLiquidGlass
                Surface(
                    shape = CircleShape,
                    color = if (glassPlayButton) Color.White.copy(alpha = 0.14f) else smoothArtPrimary,
                    border = if (glassPlayButton) {
                        BorderStroke(
                            width = 1.5.dp,
                            brush = Brush.linearGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = 0.72f),
                                    Color.White.copy(alpha = 0.14f),
                                    Color.Transparent,
                                    Color.White.copy(alpha = 0.48f)
                                )
                            )
                        )
                    } else null,
                    shadowElevation = if (motion.enableSpringPhysics) (if (glassPlayButton) 12.dp else 14.dp) else 0.dp,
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
                        modifier = if (glassPlayButton) {
                            Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            Color.White.copy(alpha = 0.22f),
                                            Color.White.copy(alpha = 0.04f),
                                            Color.White.copy(alpha = 0.10f)
                                        )
                                    )
                                )
                        } else Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (playback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (playback.isPlaying) "Pause" else "Play",
                            tint = if (glassPlayButton) Color.White else artForeground,
                            modifier = Modifier.size(38.dp)
                        )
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
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = "Next track",
                        tint = palette.inkPrimary,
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
                        imageVector = if (playback.repeatMode == RepeatMode.ONE) {
                            Icons.Rounded.RepeatOne
                        } else Icons.Rounded.Repeat,
                        contentDescription = "Repeat mode",
                        tint = if (playback.repeatMode != RepeatMode.OFF) smoothArtPrimary else palette.inkSecondary,
                        modifier = Modifier.size(23.dp)
                    )
                }
            }

            Spacer(Modifier.height(18.dp))

            // Bottom Studio Action Bar: Audio Mod / Equalizer / Sleep Timer / Up Next Queue
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = if (palette.isLiquidGlass) palette.surface else palette.surfaceHigh.copy(alpha = 0.72f),
                border = BorderStroke(
                    1.dp,
                    palette.cardBorderBrush(
                        if (audioModEnabled || equalizerEnabled) smoothArtPrimary else null
                    )
                ),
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
                        icon = TempoIcons.AudioModWave,
                        label = if (audioModEnabled) audioModLabel else "Audio Mod",
                        active = audioModEnabled,
                        accentColor = smoothArtPrimary,
                        onClick = onOpenAudioMod,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("np_audio_mod_button")
                    )

                    StudioPillAction(
                        icon = Icons.Rounded.Equalizer,
                        label = "Equalizer",
                        active = equalizerEnabled,
                        accentColor = smoothArtPrimary,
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
                        icon = Icons.Rounded.Bedtime,
                        label = timerLabel,
                        active = timerActive,
                        accentColor = smoothArtPrimary,
                        onClick = onOpenSleepTimer,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("np_sleep_timer_button")
                    )

                    StudioPillAction(
                        icon = Icons.Rounded.QueueMusic,
                        label = "Up Next",
                        active = false,
                        accentColor = smoothArtPrimary,
                        onClick = onOpenQueue,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("np_queue_button")
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun StudioPillAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean,
    accentColor: Color = LocalTempoPalette.current.primary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalTempoPalette.current
    val bg by animateColorAsState(
        targetValue = if (active) accentColor.copy(alpha = 0.22f) else Color.Transparent,
        label = "studio_pill_bg"
    )
    val contentTint by animateColorAsState(
        targetValue = if (active) accentColor else palette.inkSecondary,
        label = "studio_pill_tint"
    )
    Column(
        modifier = modifier
            .height(54.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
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
