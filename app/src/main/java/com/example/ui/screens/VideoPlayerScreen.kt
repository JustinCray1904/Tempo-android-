package com.example.ui.screens

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.net.Uri
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.BrightnessMedium
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.data.model.VideoItem
import com.example.data.model.formatDuration
import com.example.playback.VideoPlaybackSnapshot
import com.example.playback.VideoTrackOption
import com.example.ui.components.TempoLiquidScrubber
import com.example.ui.components.TempoModalBottomSheet
import com.example.ui.theme.LocalTempoPalette
import com.example.ui.theme.MonoBadgeStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class VideoAspectFit(val label: String, val resizeMode: Int) {
    FIT("Fit", AspectRatioFrameLayout.RESIZE_MODE_FIT),
    FILL("Fill", AspectRatioFrameLayout.RESIZE_MODE_FILL),
    ZOOM("Crop", AspectRatioFrameLayout.RESIZE_MODE_ZOOM),
    WIDE("16:9", AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH),
    CLASSIC("4:3", AspectRatioFrameLayout.RESIZE_MODE_FIXED_HEIGHT)
}

private enum class ActiveDragGesture { NONE, BRIGHTNESS, VOLUME, SEEK }

fun applyVideoKeepScreenOn(window: android.view.Window?, isPlaying: Boolean) {
    window?.let { win ->
        if (isPlaying) {
            win.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            win.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerScreen(
    video: VideoItem,
    snapshot: VideoPlaybackSnapshot,
    positionMsFlow: StateFlow<Long>,
    videoPlayer: Player?,
    inPipMode: Boolean = false,
    hasPrevious: Boolean = false,
    hasNext: Boolean = false,
    onPreviousVideo: () -> Unit = {},
    onNextVideo: () -> Unit = {},
    onTogglePlayPause: () -> Unit,
    onSeek: (Long) -> Unit,
    onSeekRelative: (Long) -> Unit,
    onSpeedChange: (Float) -> Unit,
    onSetRepeatOne: (Boolean) -> Unit,
    onSelectAudioTrack: (VideoTrackOption) -> Unit,
    onSelectSubtitleTrack: (VideoTrackOption?) -> Unit,
    onLoadExternalSubtitle: (Uri) -> Unit = {},
    onEnterPip: () -> Unit,
    onMinimize: () -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val audioManager = remember(context) { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxVolume = remember(audioManager) { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }

    val palette = LocalTempoPalette.current
    val accent = palette.secondary
    val cinemaInk = Color(0xFFF7F7FA)
    val cinemaInkSecondary = Color(0xFFC2C6D1)

    val positionMs by positionMsFlow.collectAsStateWithLifecycle()

    var controlsVisible by remember { mutableStateOf(true) }
    var isLocked by remember { mutableStateOf(false) }
    var aspectMode by remember { mutableStateOf(VideoAspectFit.FIT) }
    var landscape by remember { mutableStateOf(false) }
    var skipFeedback by remember { mutableStateOf<String?>(null) }
    var showTracksSheet by remember { mutableStateOf(false) }

    // Live swipe gesture HUD states
    var activeGesture by remember { mutableStateOf(ActiveDragGesture.NONE) }
    var brightnessLevel by remember {
        mutableFloatStateOf(
            activity?.window?.attributes?.screenBrightness?.takeIf { it >= 0f } ?: 0.5f
        )
    }
    var volumePercent by remember {
        mutableIntStateOf((audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) * 100) / maxVolume)
    }
    var seekPreviewMs by remember { mutableLongStateOf(0L) }
    var seekDeltaMs by remember { mutableLongStateOf(0L) }

    val speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
    val externalSubtitlePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onLoadExternalSubtitle(uri)
            showTracksSheet = false
        }
    }

    fun restoreWindowDefaults() {
        val act = activity ?: return
        act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        act.window?.let { win ->
            val lp = win.attributes
            if (lp.screenBrightness != WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE) {
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                win.attributes = lp
            }
            applyVideoKeepScreenOn(win, isPlaying = false)
        }
    }

    DisposableEffect(snapshot.isPlaying) {
        applyVideoKeepScreenOn(activity?.window, snapshot.isPlaying)
        onDispose {
            applyVideoKeepScreenOn(activity?.window, isPlaying = false)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            restoreWindowDefaults()
        }
    }

    LaunchedEffect(inPipMode) {
        if (inPipMode) {
            activity?.window?.let { win ->
                val lp = win.attributes
                if (lp.screenBrightness != WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE) {
                    lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                    win.attributes = lp
                }
            }
        }
    }

    LaunchedEffect(controlsVisible, snapshot.isPlaying, isLocked, showTracksSheet) {
        if (controlsVisible && snapshot.isPlaying && !showTracksSheet) {
            delay(3600L)
            controlsVisible = false
        }
    }

    LaunchedEffect(skipFeedback) {
        if (skipFeedback != null) {
            delay(750L)
            skipFeedback = null
        }
    }

    BackHandler(enabled = !inPipMode) {
        restoreWindowDefaults()
        onMinimize()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        if (videoPlayer != null) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        player = videoPlayer
                        resizeMode = aspectMode.resizeMode
                        setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                    }
                },
                update = { view ->
                    if (view.player !== videoPlayer) view.player = videoPlayer
                    if (view.resizeMode != aspectMode.resizeMode) view.resizeMode = aspectMode.resizeMode
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        if (!inPipMode) {
            // Tap / double-tap & VLC brightness / volume / horizontal seek gesture surface
            var dragStartX by remember { mutableFloatStateOf(0f) }
            var dragAccumY by remember { mutableFloatStateOf(0f) }
            var dragAccumX by remember { mutableFloatStateOf(0f) }
            var dragStartBrightness by remember { mutableFloatStateOf(brightnessLevel) }
            var dragStartVolume by remember { mutableFloatStateOf(audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat()) }
            var dragStartPosMs by remember { mutableLongStateOf(positionMs) }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(isLocked) {
                        detectTapGestures(
                            onTap = { controlsVisible = !controlsVisible },
                            onDoubleTap = { offset ->
                                if (isLocked) return@detectTapGestures
                                if (offset.x < size.width / 2f) {
                                    onSeekRelative(-10_000L)
                                    skipFeedback = "-10s"
                                } else {
                                    onSeekRelative(10_000L)
                                    skipFeedback = "+10s"
                                }
                            }
                        )
                    }
                    .pointerInput(isLocked, snapshot.durationMs) {
                        detectDragGestures(
                            onDragStart = { start ->
                                if (isLocked) return@detectDragGestures
                                dragStartX = start.x
                                dragAccumY = 0f
                                dragAccumX = 0f
                                dragStartBrightness = activity?.window?.attributes?.screenBrightness?.takeIf { it >= 0f } ?: brightnessLevel
                                dragStartVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat()
                                dragStartPosMs = positionMs
                                activeGesture = ActiveDragGesture.NONE
                            },
                            onDrag = { change, dragAmount ->
                                if (isLocked) return@detectDragGestures
                                change.consume()
                                dragAccumX += dragAmount.x
                                dragAccumY += dragAmount.y

                                if (activeGesture == ActiveDragGesture.NONE) {
                                    if (abs(dragAccumX) > 22f && abs(dragAccumX) > abs(dragAccumY) * 1.25f) {
                                        activeGesture = ActiveDragGesture.SEEK
                                    } else if (abs(dragAccumY) > 22f) {
                                        activeGesture = if (dragStartX < size.width / 2f) {
                                            ActiveDragGesture.BRIGHTNESS
                                        } else {
                                            ActiveDragGesture.VOLUME
                                        }
                                    }
                                }

                                when (activeGesture) {
                                    ActiveDragGesture.BRIGHTNESS -> {
                                        val delta = -dragAccumY / (size.height.coerceAtLeast(300) * 0.65f)
                                        val next = (dragStartBrightness + delta).coerceIn(0.04f, 1.0f)
                                        brightnessLevel = next
                                        activity?.window?.let { win ->
                                            val lp = win.attributes
                                            lp.screenBrightness = next
                                            win.attributes = lp
                                        }
                                    }
                                    ActiveDragGesture.VOLUME -> {
                                        val deltaVol = (-dragAccumY / (size.height.coerceAtLeast(300) * 0.65f)) * maxVolume
                                        val nextVol = (dragStartVolume + deltaVol).coerceIn(0f, maxVolume.toFloat())
                                        val intVol = nextVol.roundToInt()
                                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, intVol, 0)
                                        volumePercent = (intVol * 100) / maxVolume
                                    }
                                    ActiveDragGesture.SEEK -> {
                                        val spanMs = 90_000f
                                        val deltaMs = ((dragAccumX / size.width.coerceAtLeast(300)) * spanMs).toLong()
                                        val maxDur = snapshot.durationMs.coerceAtLeast(video.durationMs).coerceAtLeast(0L)
                                        val target = if (maxDur > 0L) (dragStartPosMs + deltaMs).coerceIn(0L, maxDur)
                                        else (dragStartPosMs + deltaMs).coerceAtLeast(0L)
                                        seekPreviewMs = target
                                        seekDeltaMs = target - dragStartPosMs
                                    }
                                    ActiveDragGesture.NONE -> Unit
                                }
                            },
                            onDragEnd = {
                                if (activeGesture == ActiveDragGesture.SEEK) {
                                    onSeek(seekPreviewMs)
                                }
                                activeGesture = ActiveDragGesture.NONE
                            },
                            onDragCancel = {
                                activeGesture = ActiveDragGesture.NONE
                            }
                        )
                    }
            )

            // Double-tap skip pill
            AnimatedVisibility(
                visible = skipFeedback != null && activeGesture == ActiveDragGesture.NONE,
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

            // Edge-anchored & bottom-anchored Gesture HUDs (never covering video center)
            val hudShape = RoundedCornerShape(18.dp)
            val hudColor = if (palette.isLiquidGlass) Color(0xFF141418).copy(alpha = 0.80f) else Color.Black.copy(alpha = 0.80f)
            val hudBorder = if (palette.isLiquidGlass) BorderStroke(1.dp, palette.cardBorderBrush()) else BorderStroke(1.dp, Color.White.copy(alpha = 0.18f))

            // Volume HUD -> anchored on left edge
            AnimatedVisibility(
                visible = activeGesture == ActiveDragGesture.VOLUME,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .safeDrawingPadding()
                    .padding(start = 18.dp)
                    .testTag("video_volume_hud")
            ) {
                Surface(shape = hudShape, color = hudColor, border = hudBorder) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(Icons.Rounded.VolumeUp, "Volume", tint = accent, modifier = Modifier.size(24.dp))
                        Spacer(Modifier.height(6.dp))
                        Text("$volumePercent%", style = MaterialTheme.typography.labelLarge, color = cinemaInk)
                        Spacer(Modifier.height(6.dp))
                        GestureProgressBar(volumePercent / 100f, accent, width = 76.dp)
                    }
                }
            }

            // Brightness HUD -> anchored on right edge
            AnimatedVisibility(
                visible = activeGesture == ActiveDragGesture.BRIGHTNESS,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .safeDrawingPadding()
                    .padding(end = 18.dp)
                    .testTag("video_brightness_hud")
            ) {
                Surface(shape = hudShape, color = hudColor, border = hudBorder) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(Icons.Rounded.BrightnessMedium, "Brightness", tint = accent, modifier = Modifier.size(24.dp))
                        Spacer(Modifier.height(6.dp))
                        Text("${(brightnessLevel * 100).roundToInt()}%", style = MaterialTheme.typography.labelLarge, color = cinemaInk)
                        Spacer(Modifier.height(6.dp))
                        GestureProgressBar(brightnessLevel, accent, width = 76.dp)
                    }
                }
            }

            // Seek HUD -> positioned cleanly above the bottom control bar
            AnimatedVisibility(
                visible = activeGesture == ActiveDragGesture.SEEK,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .safeDrawingPadding()
                    .padding(bottom = 148.dp)
                    .testTag("video_seek_hud")
            ) {
                Surface(shape = hudShape, color = hudColor, border = hudBorder) {
                    Column(
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        val sign = if (seekDeltaMs >= 0L) "+" else "-"
                        Text(formatDuration(seekPreviewMs), style = MaterialTheme.typography.titleLarge, color = cinemaInk)
                        Text("$sign${formatDuration(abs(seekDeltaMs))}", style = MaterialTheme.typography.labelMedium, color = accent)
                    }
                }
            }

            // Controls Overlay
            AnimatedVisibility(
                visible = controlsVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.fillMaxSize()
            ) {
                if (isLocked) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .safeDrawingPadding()
                            .padding(20.dp)
                    ) {
                        Surface(
                            onClick = { isLocked = false },
                            shape = RoundedCornerShape(999.dp),
                            color = Color.Black.copy(alpha = 0.78f),
                            border = BorderStroke(1.dp, accent.copy(alpha = 0.65f)),
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .testTag("video_unlock_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.Lock, null, tint = accent, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Screen Locked • Tap to unlock", style = MaterialTheme.typography.labelLarge, color = cinemaInk)
                            }
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        Color.Black.copy(alpha = 0.80f),
                                        Color.Transparent,
                                        Color.Black.copy(alpha = 0.88f)
                                    )
                                )
                            )
                            .safeDrawingPadding()
                    ) {
                        // Top bar: Minimize (Mini Player), Title, PiP, Tracks, Close
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp, vertical = 8.dp)
                                .align(Alignment.TopCenter),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = {
                                    restoreWindowDefaults()
                                    onMinimize()
                                },
                                modifier = Modifier.testTag("video_minimize_button")
                            ) {
                                Icon(Icons.Rounded.KeyboardArrowDown, "Minimize to mini player", tint = cinemaInk, modifier = Modifier.size(30.dp))
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = video.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = cinemaInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${video.qualityBadge} • ${aspectMode.label}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = accent
                                )
                            }
                            IconButton(
                                onClick = onEnterPip,
                                modifier = Modifier.testTag("video_pip_button")
                            ) {
                                Icon(Icons.Rounded.PictureInPictureAlt, "Picture-in-Picture", tint = cinemaInk)
                            }
                            IconButton(
                                onClick = { showTracksSheet = true },
                                modifier = Modifier.testTag("video_tracks_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Subtitles,
                                    contentDescription = "Audio and subtitles",
                                    tint = if (snapshot.subtitleTracks.any { it.isSelected }) accent else cinemaInk
                                )
                            }
                            IconButton(
                                onClick = {
                                    restoreWindowDefaults()
                                    onClose()
                                },
                                modifier = Modifier.testTag("video_close_button")
                            ) {
                                Icon(Icons.Rounded.Close, "Stop and close video", tint = cinemaInk)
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
                                modifier = Modifier.size(48.dp).testTag("video_prev_button")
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
                            val glassPlayButton = palette.isLiquidGlass
                            Surface(
                                shape = CircleShape,
                                color = if (glassPlayButton) Color.White.copy(alpha = 0.14f) else accent,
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
                                shadowElevation = if (glassPlayButton) 12.dp else 0.dp,
                                modifier = Modifier
                                    .size(68.dp)
                                    .clip(CircleShape)
                                    .clickable(onClick = onTogglePlayPause)
                                    .testTag("video_play_pause_button")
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
                                        imageVector = if (snapshot.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = if (snapshot.isPlaying) "Pause" else "Play",
                                        tint = if (glassPlayButton) Color.White else palette.onSecondary,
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
                                modifier = Modifier.size(48.dp).testTag("video_next_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SkipNext,
                                    contentDescription = "Next video",
                                    tint = if (hasNext) cinemaInk else cinemaInk.copy(alpha = 0.35f),
                                    modifier = Modifier.size(30.dp)
                                )
                            }
                        }

                        // Bottom scrubber & unified VLC/Glass utility bar
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.BottomCenter)
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                        ) {
                            TempoLiquidScrubber(
                                positionMs = positionMs,
                                durationMs = snapshot.durationMs,
                                onSeek = onSeek,
                                activeColor = accent,
                                secondaryColor = accent
                            )
                            Spacer(Modifier.height(8.dp))
                            val subtitleActive = snapshot.subtitleTracks.any { it.isSelected }
                            val dockContainerColor = if (palette.isLiquidGlass) {
                                Color(0xFF141418).copy(alpha = 0.72f)
                            } else {
                                Color.Black.copy(alpha = 0.56f)
                            }
                            val dockBorder = if (palette.isLiquidGlass) {
                                BorderStroke(1.dp, palette.cardBorderBrush())
                            } else {
                                BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
                            }
                            Surface(
                                shape = RoundedCornerShape(22.dp),
                                color = dockContainerColor,
                                border = dockBorder,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("video_bottom_control_bar")
                            ) {
                                Box(
                                    modifier = if (palette.isLiquidGlass) {
                                        Modifier
                                            .fillMaxWidth()
                                            .background(
                                                Brush.verticalGradient(
                                                    colors = listOf(
                                                        Color.White.copy(alpha = 0.08f),
                                                        Color.Transparent
                                                    )
                                                )
                                            )
                                    } else {
                                        Modifier.fillMaxWidth()
                                    }
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState())
                                            .padding(horizontal = 8.dp, vertical = 4.dp),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        IconButton(
                                            onClick = { isLocked = true },
                                            modifier = Modifier.testTag("video_lock_button")
                                        ) {
                                            Icon(Icons.Rounded.LockOpen, "Lock controls", tint = cinemaInk)
                                        }
                                        Surface(
                                            onClick = {
                                                val entries = VideoAspectFit.entries
                                                aspectMode = entries[(entries.indexOf(aspectMode) + 1) % entries.size]
                                            },
                                            shape = RoundedCornerShape(999.dp),
                                            color = Color.White.copy(alpha = if (palette.isLiquidGlass) 0.10f else 0.08f),
                                            modifier = Modifier.testTag("video_aspect_button")
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(Icons.Rounded.AspectRatio, null, tint = accent, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(5.dp))
                                                Text(aspectMode.label, style = MonoBadgeStyle, color = cinemaInk)
                                            }
                                        }
                                        IconButton(
                                            onClick = {
                                                landscape = !landscape
                                                activity?.requestedOrientation = if (landscape) {
                                                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                                } else {
                                                    ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                                                }
                                            }
                                        ) {
                                            Icon(
                                                Icons.Rounded.ScreenRotation,
                                                contentDescription = "Rotate screen",
                                                tint = if (landscape) accent else cinemaInk
                                            )
                                        }
                                        IconButton(
                                            onClick = { onSetRepeatOne(!snapshot.repeatOne) },
                                            modifier = Modifier.testTag("video_loop_button")
                                        ) {
                                            Icon(
                                                imageVector = if (snapshot.repeatOne) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                                                contentDescription = "Loop video",
                                                tint = if (snapshot.repeatOne) accent else cinemaInk
                                            )
                                        }
                                        Surface(
                                            onClick = { showTracksSheet = true },
                                            shape = RoundedCornerShape(999.dp),
                                            color = if (subtitleActive) {
                                                accent.copy(alpha = 0.24f)
                                            } else {
                                                Color.White.copy(alpha = if (palette.isLiquidGlass) 0.10f else 0.08f)
                                            },
                                            modifier = Modifier.testTag("video_cc_button")
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.ClosedCaption,
                                                    contentDescription = "Subtitles",
                                                    tint = if (subtitleActive) accent else cinemaInk,
                                                    modifier = Modifier.size(17.dp)
                                                )
                                                Spacer(Modifier.width(4.dp))
                                                Text(
                                                    text = "CC",
                                                    style = MonoBadgeStyle,
                                                    color = if (subtitleActive) accent else cinemaInk
                                                )
                                            }
                                        }
                                        speeds.forEach { sp ->
                                            val selected = abs(snapshot.speed - sp) < 0.05f
                                            Surface(
                                                shape = RoundedCornerShape(999.dp),
                                                color = if (selected) {
                                                    accent.copy(alpha = 0.25f)
                                                } else {
                                                    Color.White.copy(alpha = if (palette.isLiquidGlass) 0.09f else 0.06f)
                                                },
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(999.dp))
                                                    .clickable { onSpeedChange(sp) }
                                            ) {
                                                Text(
                                                    text = if (sp == 1f) "1×" else "${sp}×",
                                                    style = MonoBadgeStyle,
                                                    color = if (selected) accent else cinemaInkSecondary,
                                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showTracksSheet) {
        VideoTracksSelectorSheet(
            audioTracks = snapshot.audioTracks,
            subtitleTracks = snapshot.subtitleTracks,
            externalSubtitleLabel = snapshot.externalSubtitleLabel,
            onSelectAudio = {
                onSelectAudioTrack(it)
                showTracksSheet = false
            },
            onSelectSubtitle = {
                onSelectSubtitleTrack(it)
                showTracksSheet = false
            },
            onPickExternalSubtitle = {
                externalSubtitlePicker.launch(
                    arrayOf("application/x-subrip", "text/vtt", "application/ttml+xml", "text/plain", "*/*")
                )
            },
            onDismiss = { showTracksSheet = false }
        )
    }
}

@Composable
private fun GestureProgressBar(
    fraction: Float,
    accent: Color,
    width: androidx.compose.ui.unit.Dp = 120.dp
) {
    Box(
        modifier = Modifier
            .width(width)
            .height(5.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.24f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .fillMaxHeight()
                .clip(CircleShape)
                .background(accent)
        )
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VideoTracksSelectorSheet(
    audioTracks: List<VideoTrackOption>,
    subtitleTracks: List<VideoTrackOption>,
    externalSubtitleLabel: String?,
    onSelectAudio: (VideoTrackOption) -> Unit,
    onSelectSubtitle: (VideoTrackOption?) -> Unit,
    onPickExternalSubtitle: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalTempoPalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    TempoModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        contentColor = palette.inkPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .testTag("video_tracks_sheet")
        ) {
            Text("Audio & Subtitles", style = MaterialTheme.typography.headlineSmall, color = palette.inkPrimary)
            Spacer(Modifier.height(14.dp))

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                item {
                    Text("Audio Tracks", style = MaterialTheme.typography.labelLarge, color = palette.secondary)
                }
                if (audioTracks.isEmpty()) {
                    item {
                        Text("Default audio track", style = MaterialTheme.typography.bodySmall, color = palette.inkMuted)
                    }
                } else {
                    items(audioTracks, key = { "a_${it.groupIndex}_${it.trackIndex}" }) { opt ->
                        TrackOptionRow(
                            label = opt.label,
                            selected = opt.isSelected,
                            accent = palette.secondary,
                            onClick = { onSelectAudio(opt) }
                        )
                    }
                }

                item {
                    Spacer(Modifier.height(10.dp))
                    HorizontalDivider(color = palette.borderSubtle)
                    Spacer(Modifier.height(10.dp))
                    Text("Subtitles", style = MaterialTheme.typography.labelLarge, color = palette.secondary)
                }
                item {
                    val anySelected = subtitleTracks.any { it.isSelected }
                    TrackOptionRow(
                        label = "Off",
                        selected = !anySelected,
                        accent = palette.secondary,
                        onClick = { onSelectSubtitle(null) }
                    )
                }
                items(subtitleTracks, key = { "s_${it.groupIndex}_${it.trackIndex}" }) { opt ->
                    TrackOptionRow(
                        label = opt.label,
                        selected = opt.isSelected,
                        accent = palette.secondary,
                        onClick = { onSelectSubtitle(opt) }
                    )
                }
                item {
                    Spacer(Modifier.height(6.dp))
                    Surface(
                        onClick = onPickExternalSubtitle,
                        shape = RoundedCornerShape(14.dp),
                        color = palette.secondary.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, palette.secondary.copy(alpha = 0.42f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("video_load_external_subtitle_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FileOpen,
                                contentDescription = "Load external subtitle file",
                                tint = palette.secondary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Load external subtitle (.srt / .vtt)",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.inkPrimary
                                )
                                if (!externalSubtitleLabel.isNullOrBlank()) {
                                    Text(
                                        text = "Loaded: $externalSubtitleLabel",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.secondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackOptionRow(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    val palette = LocalTempoPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) accent.copy(alpha = 0.16f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (selected) Icons.Rounded.RadioButtonChecked else Icons.Rounded.RadioButtonUnchecked,
            contentDescription = null,
            tint = if (selected) accent else palette.inkMuted,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = if (selected) palette.inkPrimary else palette.inkSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
