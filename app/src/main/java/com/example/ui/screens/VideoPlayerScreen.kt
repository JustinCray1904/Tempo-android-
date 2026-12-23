package com.example.ui.screens

import android.app.Activity
import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.VideoItem
import com.example.playback.PlaybackEngineBridge
import com.example.playback.PlaybackSnapshot
import com.example.ui.components.TempoLiquidScrubber
import com.example.ui.theme.LocalTempoPalette
import com.example.ui.theme.MonoBadgeStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow

@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerScreen(
    video: VideoItem,
    playback: PlaybackSnapshot,
    positionMsFlow: StateFlow<Long>,
    hasPrevious: Boolean = false,
    hasNext: Boolean = false,
    onPreviousVideo: () -> Unit = {},
    onNextVideo: () -> Unit = {},
    onTogglePlayPause: () -> Unit,
    onSeek: (Long) -> Unit,
    onSeekRelative: (Long) -> Unit,
    onSpeedChange: (Float) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val palette = LocalTempoPalette.current
    val accent = palette.secondary
    val cinemaInk = Color(0xFFF7F7FA)
    val cinemaInkSecondary = Color(0xFFC2C6D1)
    var controlsVisible by remember { mutableStateOf(true) }
    var fillScreen by remember { mutableStateOf(false) }
    var landscape by remember { mutableStateOf(false) }
    var loopVideo by remember { mutableStateOf(false) }
    var skipFeedback by remember { mutableStateOf<String?>(null) }

    val speeds = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)

    // Sync loop mode directly with active video player through service bridge
    LaunchedEffect(loopVideo, video.id) {
        PlaybackEngineBridge.setVideoRepeatOne(loopVideo)
    }

    // Cleanly restore orientation & repeat mode when leaving video player
    DisposableEffect(Unit) {
        onDispose {
            PlaybackEngineBridge.setVideoRepeatOne(false)
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    LaunchedEffect(controlsVisible, playback.isPlaying) {
        if (controlsVisible && playback.isPlaying) {
            delay(3500L)
            controlsVisible = false
        }
    }

    LaunchedEffect(skipFeedback) {
        if (skipFeedback != null) {
            delay(650L)
            skipFeedback = null
        }
    }

    BackHandler {
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        onClose()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        val player = PlaybackEngineBridge.activePlayerRef
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    this.player = player
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                }
            },
            update = { view ->
                view.player = PlaybackEngineBridge.activePlayerRef
                view.resizeMode = if (fillScreen) {
                    AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                } else {
                    AspectRatioFrameLayout.RESIZE_MODE_FIT
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        // Tap / double-tap gesture overlay for sleek controls & ±10s seek
        Row(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { controlsVisible = !controlsVisible },
                            onDoubleTap = {
                                onSeekRelative(-10_000L)
                                skipFeedback = "-10s"
                            }
                        )
                    }
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { controlsVisible = !controlsVisible },
                            onDoubleTap = {
                                onSeekRelative(10_000L)
                                skipFeedback = "+10s"
                            }
                        )
                    }
            )
        }

        // Double-tap skip pill
        AnimatedVisibility(
            visible = skipFeedback != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = Color.Black.copy(alpha = 0.78f)
            ) {
                Text(
                    text = skipFeedback.orEmpty(),
                    style = MaterialTheme.typography.titleLarge,
                    color = accent,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                )
            }
        }

        // Fade controls overlay
        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.Black.copy(alpha = 0.78f),
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.86f)
                            )
                        )
                    )
                    .safeDrawingPadding()
            ) {
                // Top bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                        .align(Alignment.TopCenter),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                            onClose()
                        },
                        modifier = Modifier.testTag("video_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = cinemaInk)
                    }
                    Spacer(Modifier.width(4.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = video.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = cinemaInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Audio Mod off for video",
                            style = MaterialTheme.typography.labelSmall,
                            color = accent
                        )
                    }
                    IconButton(
                        onClick = { loopVideo = !loopVideo },
                        modifier = Modifier.testTag("video_loop_button")
                    ) {
                        Icon(
                            imageVector = if (loopVideo) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                            contentDescription = if (loopVideo) "Looping video" else "Loop video",
                            tint = if (loopVideo) accent else cinemaInk
                        )
                    }
                    IconButton(onClick = { fillScreen = !fillScreen }) {
                        Icon(
                            Icons.Rounded.AspectRatio,
                            contentDescription = "Toggle aspect ratio",
                            tint = if (fillScreen) accent else cinemaInk
                        )
                    }
                    IconButton(onClick = {
                        landscape = !landscape
                        activity?.requestedOrientation = if (landscape) {
                            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                        } else {
                            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                        }
                    }) {
                        Icon(
                            Icons.Rounded.ScreenRotation,
                            contentDescription = "Rotate screen",
                            tint = if (landscape) accent else cinemaInk
                        )
                    }
                }

                // Center transport controls
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    IconButton(
                        onClick = onPreviousVideo,
                        enabled = hasPrevious,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("video_prev_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipPrevious,
                            contentDescription = "Previous video",
                            tint = if (hasPrevious) cinemaInk else cinemaInk.copy(alpha = 0.35f),
                            modifier = Modifier.size(30.dp)
                        )
                    }
                    IconButton(
                        onClick = { onSeekRelative(-10_000L) },
                        modifier = Modifier.size(52.dp)
                    ) {
                        Icon(Icons.Rounded.Replay10, "Back 10 seconds", tint = cinemaInk, modifier = Modifier.size(32.dp))
                    }
                    Surface(
                        shape = CircleShape,
                        color = accent,
                        modifier = Modifier
                            .size(68.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onTogglePlayPause)
                            .testTag("video_play_pause_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (playback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (playback.isPlaying) "Pause" else "Play",
                                tint = palette.onSecondary,
                                modifier = Modifier.size(38.dp)
                            )
                        }
                    }
                    IconButton(
                        onClick = { onSeekRelative(10_000L) },
                        modifier = Modifier.size(52.dp)
                    ) {
                        Icon(Icons.Rounded.Forward10, "Forward 10 seconds", tint = cinemaInk, modifier = Modifier.size(32.dp))
                    }
                    IconButton(
                        onClick = onNextVideo,
                        enabled = hasNext,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("video_next_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = "Next video",
                            tint = if (hasNext) cinemaInk else cinemaInk.copy(alpha = 0.35f),
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }

                // Bottom scrubber & speed strip
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 20.dp, vertical = 14.dp)
                ) {
                    val positionMs by positionMsFlow.collectAsStateWithLifecycle()
                    TempoLiquidScrubber(
                        positionMs = positionMs,
                        durationMs = playback.durationMs,
                        onSeek = onSeek,
                        activeColor = accent
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(top = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Speed", style = MaterialTheme.typography.labelSmall, color = cinemaInkSecondary)
                        speeds.forEach { sp ->
                            val selected = kotlin.math.abs(playback.videoSpeed - sp) < 0.05f
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (selected) accent.copy(alpha = 0.24f) else Color.Black.copy(alpha = 0.48f),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable { onSpeedChange(sp) }
                            ) {
                                Text(
                                    text = if (sp == 1f) "1×" else "${sp}×",
                                    style = MonoBadgeStyle,
                                    color = if (selected) accent else cinemaInkSecondary,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
