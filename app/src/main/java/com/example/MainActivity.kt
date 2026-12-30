package com.example

import android.Manifest
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.database.ContentObserver
import android.graphics.Color
import android.graphics.RenderEffect
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.annotation.DrawableRes
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.local.AppPreferences
import com.example.data.model.Album
import com.example.data.model.Artist
import com.example.data.model.MainTab
import com.example.data.model.TempoThemeMode
import com.example.data.model.Track
import com.example.playback.AudioRouteMonitor
import com.example.playback.PlaybackEngineBridge
import com.example.ui.TempoViewModel
import com.example.ui.components.AudioRouteOverlay
import com.example.ui.components.CollectionDrawerSheet
import com.example.ui.components.EqualizerSheet
import com.example.ui.components.TempoAppBackdrop
import com.example.ui.components.TempoArtwork
import com.example.ui.motion.CoverBounds
import com.example.ui.motion.LocalMotionConfig
import com.example.ui.motion.dragDeltaToExpandProgress
import com.example.ui.motion.resolveExpandRelease
import com.example.ui.screens.AddToPlaylistSheet
import com.example.ui.screens.AudioModSheet
import com.example.ui.screens.MiniPlayerBar
import com.example.ui.screens.MiniVideoPlayerBar
import com.example.ui.screens.MusicScreen
import com.example.ui.screens.NowPlayingScreen
import com.example.ui.screens.PlaylistsScreen
import com.example.ui.screens.QueueSheet
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SleepTimerSheet
import com.example.ui.screens.TempoOnboardingScreen
import com.example.ui.screens.TempoSplashScreen
import com.example.ui.screens.VideoPlayerScreen
import com.example.ui.screens.VideosScreen
import com.example.ui.theme.ArtworkColorExtractor
import com.example.ui.theme.ArtworkPalette
import com.example.ui.theme.CoverPalette
import com.example.ui.theme.LocalTempoPalette
import com.example.ui.theme.TempoTheme
import com.example.ui.theme.ThemeRevealOverlay
import com.example.ui.theme.ThemeRevealState
import com.example.ui.theme.captureThemeSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.Color as ComposeColor

class MainActivity : ComponentActivity() {
    private val _inPipMode = MutableStateFlow(false)
    private val inPipModeFlow: StateFlow<Boolean> = _inPipMode.asStateFlow()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        coil.Coil.setImageLoader(
            coil.ImageLoader.Builder(this)
                .components {
                    add(com.example.data.artwork.TempoCoverFetcher.Factory(this@MainActivity))
                }
                .build()
        )
        setContent {
            val inPipMode by inPipModeFlow.collectAsStateWithLifecycle()
            TempoApp(inPipMode = inPipMode)
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        _inPipMode.value = isInPictureInPictureMode
    }
}

@Composable
private fun TempoApp(
    inPipMode: Boolean = false,
    viewModel: TempoViewModel = viewModel()
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val musicSubTab by viewModel.musicSubTab.collectAsStateWithLifecycle()
    val videoSubTab by viewModel.videoSubTab.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val isScanning by viewModel.isScanning.collectAsStateWithLifecycle()
    val tracks by viewModel.filteredTracks.collectAsStateWithLifecycle()
    val allTracks by viewModel.allTracks.collectAsStateWithLifecycle()
    val albums by viewModel.albums.collectAsStateWithLifecycle()
    val artists by viewModel.artists.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val videos by viewModel.videos.collectAsStateWithLifecycle()
    val videoPlaylists by viewModel.videoPlaylists.collectAsStateWithLifecycle()
    val savedAudioFolders by viewModel.savedAudioFolders.collectAsStateWithLifecycle()
    val savedVideoFolders by viewModel.savedVideoFolders.collectAsStateWithLifecycle()
    val isLibraryLoaded by viewModel.isLibraryLoaded.collectAsStateWithLifecycle()
    val playback by viewModel.playback.collectAsStateWithLifecycle()
    val videoSnapshot by viewModel.videoSnapshot.collectAsStateWithLifecycle()
    val videoExpanded by viewModel.videoExpanded.collectAsStateWithLifecycle()
    val nowPlayingExpanded by viewModel.nowPlayingExpanded.collectAsStateWithLifecycle()
    val showAudioModSheet by viewModel.showAudioModSheet.collectAsStateWithLifecycle()
    val showEqualizerSheet by viewModel.showEqualizerSheet.collectAsStateWithLifecycle()
    val showQueueSheet by viewModel.showQueueSheet.collectAsStateWithLifecycle()
    val showSleepTimerSheet by viewModel.showSleepTimerSheet.collectAsStateWithLifecycle()
    val pendingCustomBgPreviewUri by viewModel.pendingCustomBgPreviewUri.collectAsStateWithLifecycle()
    val audioModState by viewModel.audioModState.collectAsStateWithLifecycle()
    val customMods by viewModel.customAudioMods.collectAsStateWithLifecycle()
    val cacheSizeBytes by viewModel.cacheSizeBytes.collectAsStateWithLifecycle()
    val preferencesLoaded by viewModel.preferencesLoaded.collectAsStateWithLifecycle()
    val showTutorialOverlay by viewModel.showTutorialOverlay.collectAsStateWithLifecycle()
    val stackedTracks by viewModel.filteredStackedTracks.collectAsStateWithLifecycle()
    val selectedMood by viewModel.selectedMoodFilter.collectAsStateWithLifecycle()
    val mostPlayed by viewModel.mostPlayedEntry.collectAsStateWithLifecycle()
    val mostPlayedTracks by viewModel.mostPlayedTracks.collectAsStateWithLifecycle()
    val recentlyPlayedTracks by viewModel.recentlyPlayedTracks.collectAsStateWithLifecycle()
    val forgottenGems by viewModel.forgottenGems.collectAsStateWithLifecycle()
    val scannerStatusText by viewModel.scannerStatusText.collectAsStateWithLifecycle()
    val audioContextHint by viewModel.audioContextHint.collectAsStateWithLifecycle()
    val dismissedContextPresetId by viewModel.dismissedContextPresetId.collectAsStateWithLifecycle()
    val pendingImportOverwrite by viewModel.pendingImportOverwrite.collectAsStateWithLifecycle()
    val pendingSaveOverwrite by viewModel.pendingSaveOverwrite.collectAsStateWithLifecycle()
    val partialVideoPermission by viewModel.partialVideoPermission.collectAsStateWithLifecycle()
    val currentLyrics by viewModel.currentLyrics.collectAsStateWithLifecycle()
    val isLyricsLoading by viewModel.isLyricsLoading.collectAsStateWithLifecycle()
    val currentCoverBytes by viewModel.currentCoverBytes.collectAsStateWithLifecycle()
    val currentWaveformPeaks by viewModel.currentWaveformPeaks.collectAsStateWithLifecycle()
    val waveformPrefetchProgress by viewModel.waveformPrefetchProgress.collectAsStateWithLifecycle()
    val artworkRevisions by viewModel.artworkRevisions.collectAsStateWithLifecycle()
    val pendingDeleteVideoConsent by viewModel.pendingDeleteVideoConsent.collectAsStateWithLifecycle()
    val isCoverFetching by viewModel.isCoverFetching.collectAsStateWithLifecycle()
    val skippedEmbeddedHashes by viewModel.skippedEmbeddedHashes.collectAsStateWithLifecycle()
    val showYoutubeFallbackDialog by viewModel.showYoutubeFallbackDialog.collectAsStateWithLifecycle()
    val showLyricsView by viewModel.showLyricsView.collectAsStateWithLifecycle()
    val showLyricsSearchDialog by viewModel.showLyricsSearchDialog.collectAsStateWithLifecycle()
    val audioSortOrder by viewModel.audioSortOrder.collectAsStateWithLifecycle()
    val favorites by viewModel.favorites.collectAsStateWithLifecycle()

    // Live audio route monitor (Bluetooth / Wired / USB) with 400ms debounce and clean teardown
    val audioRouteMonitor = remember(context) {
        AudioRouteMonitor(
            context = context,
            isPlaybackActiveProvider = { PlaybackEngineBridge.state.value.isPlaying },
            onAutoPause = { PlaybackEngineBridge.togglePlayPause() }
        )
    }
    DisposableEffect(audioRouteMonitor) {
        audioRouteMonitor.start()
        onDispose { audioRouteMonitor.stop() }
    }
    val audioRouteEvent by audioRouteMonitor.currentEvent.collectAsStateWithLifecycle()

    val activeVideo = videoSnapshot.activeVideo
    val currentInPip by rememberUpdatedState(inPipMode)

    // Pause video on background unless entering Picture-in-Picture
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && !currentInPip) {
                viewModel.pauseVideoIfPlaying()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var splashDecided by remember { mutableStateOf(false) }
    var showSplash by remember { mutableStateOf(false) }
    LaunchedEffect(preferencesLoaded) {
        if (preferencesLoaded && !splashDecided) {
            splashDecided = true
            val alreadyPlaying = playback.currentTrack != null ||
                activeVideo != null ||
                PlaybackEngineBridge.serviceInstance != null
            showSplash = !prefs.hasSeenSplash && !alreadyPlaying
        }
    }

    var animatorScaleTick by remember { mutableIntStateOf(0) }
    DisposableEffect(context, lifecycleOwner) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                animatorScaleTick++
            }
        }
        val uri = Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE)
        runCatching {
            context.contentResolver.registerContentObserver(uri, false, observer)
        }
        val lifeObs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                animatorScaleTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(lifeObs)
        onDispose {
            runCatching { context.contentResolver.unregisterContentObserver(observer) }
            lifecycleOwner.lifecycle.removeObserver(lifeObs)
        }
    }

    val motionConfig = remember(
        prefs.performanceModeEnabled,
        prefs.animationIntensity,
        prefs.ambientGlowEnabled,
        prefs.liveVisualizerEnabled,
        prefs.hapticsEnabled,
        animatorScaleTick
    ) {
        viewModel.currentMotionConfig(prefs)
    }

    // Permissions
    val audioPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }
    val videoPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_VIDEO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

    val audioPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.onAudioPermissionResult(granted)
    }

    val videoPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val fullGranted = results[videoPermission] == true
        val partialGranted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            results[Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED] == true
        viewModel.onVideoPermissionResult(
            granted = fullGranted,
            isPartial = !fullGranted && partialGranted
        )
    }

    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* Notification permission is optional */ }

    // Quietly reconcile cached Room tables in background on launch without blocking UI or popping spam toasts
    LaunchedEffect(Unit) {
        val audioGranted = ContextCompat.checkSelfPermission(context, audioPermission) == PackageManager.PERMISSION_GRANTED
        val videoFullGranted = ContextCompat.checkSelfPermission(context, videoPermission) == PackageManager.PERMISSION_GRANTED
        val videoPartialGranted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED
        viewModel.quietSyncOnStartup(
            audioGranted = audioGranted,
            videoGrantedOrPartial = videoFullGranted || videoPartialGranted,
            videoPartialOnly = !videoFullGranted && videoPartialGranted
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val notifOk = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!notifOk) {
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    // Zero-permission SAF pickers & .tempmod I/O
    val importAudioFilesLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.importAudioFiles(uris)
    }

    val importAudioFolderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) viewModel.importAudioFolder(uri)
    }

    val importVideoFolderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) viewModel.importVideoFolder(uri)
    }

    val photoPickerVideosLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.importVideos(uris)
    }

    val browseVideoFilesLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.importVideos(uris)
    }

    val customBgPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) viewModel.previewCustomBackground(uri)
    }

    var pendingExportJson by remember { mutableStateOf<String?>(null) }
    val exportTempModLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val json = pendingExportJson
        pendingExportJson = null
        if (uri != null && json != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(json.toByteArray(Charsets.UTF_8))
                        }
                    }.isSuccess
                }
                snackbarHostState.showSnackbar(
                    if (ok) "Exported .tempmod preset." else "Could not export preset."
                )
            }
        }
    }

    val importTempModLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.importTempModFromUri(uri)
    }

    val importLyricsFileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.importLyricsFromUri(uri)
    }

    val pickVideoSubtitlesLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            if (videoSnapshot.activeVideo != null) {
                viewModel.loadVideoExternalSubtitle(uri)
            } else {
                scope.launch {
                    snackbarHostState.showSnackbar("Open a video first to attach an external .srt or .vtt subtitle.")
                }
            }
        }
    }

    val deleteVideoConsentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        viewModel.onDeleteVideoConsentResult(result.resultCode == android.app.Activity.RESULT_OK)
    }

    LaunchedEffect(pendingDeleteVideoConsent) {
        val pending = pendingDeleteVideoConsent ?: return@LaunchedEffect
        runCatching {
            deleteVideoConsentLauncher.launch(IntentSenderRequest.Builder(pending.first).build())
        }.onFailure {
            viewModel.onDeleteVideoConsentResult(false)
        }
    }

    val requestAudioScan: () -> Unit = {
        val granted = ContextCompat.checkSelfPermission(context, audioPermission) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            viewModel.rescanDeviceMusic()
        } else {
            audioPermLauncher.launch(audioPermission)
        }
    }

    val requestVideoScan: () -> Unit = {
        val fullGranted = ContextCompat.checkSelfPermission(context, videoPermission) == PackageManager.PERMISSION_GRANTED
        if (fullGranted) {
            viewModel.onVideoPermissionResult(granted = true, isPartial = false)
        } else {
            val req = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                arrayOf(videoPermission, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
            } else {
                arrayOf(videoPermission)
            }
            videoPermLauncher.launch(req)
        }
    }

    // Toast / Snackbar & playback error feedback
    LaunchedEffect(Unit) {
        viewModel.toastMessage.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    LaunchedEffect(playback.errorMessage) {
        val err = playback.errorMessage
        if (err != null) {
            snackbarHostState.showSnackbar(err)
            PlaybackEngineBridge.clearError()
        }
    }

    LaunchedEffect(videoSnapshot.errorMessage) {
        val err = videoSnapshot.errorMessage
        if (err != null) {
            snackbarHostState.showSnackbar(err)
            viewModel.clearVideoError()
        }
    }

    val systemDark = isSystemInDarkTheme()
    val effectiveIsLight = prefs.themeMode == TempoThemeMode.LIGHT ||
        (prefs.themeMode == TempoThemeMode.SYSTEM && !systemDark)

    val rootView = LocalView.current
    val themeRevealAnim = remember { Animatable(1f) }
    var themeRevealState by remember { mutableStateOf<ThemeRevealState?>(null) }
    val appScope = rememberCoroutineScope()
    var themeRevealJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    LaunchedEffect(effectiveIsLight) {
        val activity = context as? ComponentActivity ?: return@LaunchedEffect
        if (effectiveIsLight) {
            activity.enableEdgeToEdge(
                statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
                navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
            )
        } else {
            activity.enableEdgeToEdge(
                statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
                navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
            )
        }
    }

    val handleThemeSwitch: (TempoThemeMode, Offset?) -> Unit = { newMode, origin ->
        if (newMode != prefs.themeMode) {
            val useCrossfade = motionConfig.performanceModeEnabled
            val shouldAnimate = !motionConfig.systemReduced && (useCrossfade || motionConfig.enableSpringPhysics)
            if (!shouldAnimate) {
                themeRevealJob?.cancel()
                themeRevealState = null
                viewModel.setThemeMode(newMode)
            } else {
                val snapshot = captureThemeSnapshot(rootView)
                if (snapshot == null) {
                    viewModel.setThemeMode(newMode)
                } else {
                    themeRevealJob?.cancel()
                    val revealOrigin = origin ?: Offset(rootView.width * 0.5f, rootView.height * 0.35f)
                    themeRevealState = ThemeRevealState(
                        bitmap = snapshot,
                        origin = revealOrigin,
                        useCrossfade = useCrossfade
                    )
                    viewModel.setThemeMode(newMode)
                    themeRevealJob = appScope.launch {
                        themeRevealAnim.snapTo(0f)
                        val dur = if (useCrossfade) 150 else 350
                        themeRevealAnim.animateTo(
                            targetValue = 1f,
                            animationSpec = tween(durationMillis = dur, easing = FastOutSlowInEasing)
                        )
                        themeRevealState = null
                    }
                }
            }
        }
    }

    // Extract artwork palette BEFORE TempoTheme so Glass & whole-app palette use pure artwork colors (zero purple stops)
    val baseAccentPrimary = ComposeColor(
        if (effectiveIsLight) prefs.accentColor.lightPrimaryHex else prefs.accentColor.darkPrimaryHex
    )
    val baseAccentSecondary = ComposeColor(prefs.accentColor.darkHighlightHex)

    val currentTrackHash = playback.currentTrack?.let { viewModel.hashForTrack(it) }
    val currentArtworkRevision = currentTrackHash?.let { artworkRevisions[it] ?: 0 } ?: 0

    var globalArtPalette by remember { mutableStateOf<ArtworkPalette?>(null) }
    LaunchedEffect(
        playback.currentTrack?.albumArtUri,
        currentCoverBytes,
        currentArtworkRevision,
        prefs.customBackgroundUri,
        baseAccentPrimary,
        baseAccentSecondary
    ) {
        val artUri = playback.currentTrack?.albumArtUri
        globalArtPalette = when {
            prefs.customBackgroundUri != null -> null
            currentCoverBytes != null && currentCoverBytes!!.isNotEmpty() -> {
                ArtworkColorExtractor.extractFromBytes(
                    cacheKey = "cover_${currentTrackHash ?: "current"}_r$currentArtworkRevision",
                    bytes = currentCoverBytes,
                    fallbackPrimary = baseAccentPrimary,
                    fallbackSecondary = baseAccentSecondary
                )
            }
            !artUri.isNullOrBlank() -> {
                ArtworkColorExtractor.extract(
                    context = context,
                    artUri = artUri,
                    fallbackPrimary = baseAccentPrimary,
                    fallbackSecondary = baseAccentSecondary
                )
            }
            else -> null
        }
    }

    TempoTheme(
        themeMode = prefs.themeMode,
        accentColor = prefs.accentColor,
        artworkPalette = if (prefs.customBackgroundUri == null) globalArtPalette else null,
        hasCustomBackground = !prefs.customBackgroundUri.isNullOrBlank(),
        motionConfig = motionConfig
    ) {
        val palette = LocalTempoPalette.current
        val motion = LocalMotionConfig.current
        val haptics = LocalHapticFeedback.current
        val activeModLabel = if (audioModState.params.enabled) {
            audioModState.activePresetName
        } else null

        var customBgBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
        LaunchedEffect(prefs.customBackgroundUri, prefs.customBackgroundBlur) {
            customBgBitmap = if (!prefs.customBackgroundUri.isNullOrBlank()) {
                ArtworkColorExtractor.loadBlurredBackground(
                    context = context,
                    imageUri = prefs.customBackgroundUri,
                    blurRadius = prefs.customBackgroundBlur,
                    minBlur = AppPreferences.MIN_CUSTOM_BG_BLUR
                )
            } else {
                null
            }
        }

        var nowPlayingPlaylistTrack by remember { mutableStateOf<Track?>(null) }
        var selectedAlbumDrawer by remember { mutableStateOf<Album?>(null) }
        var selectedArtistDrawer by remember { mutableStateOf<Artist?>(null) }
        val glassDrawerOpen = palette.isLiquidGlass && (
            showAudioModSheet ||
                showEqualizerSheet ||
                showQueueSheet ||
                showSleepTimerSheet ||
                nowPlayingPlaylistTrack != null ||
                selectedAlbumDrawer != null ||
                selectedArtistDrawer != null
            )
        val drawerBlurModifier = if (glassDrawerOpen && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Modifier.graphicsLayer {
                renderEffect = RenderEffect
                    .createBlurEffect(26f, 26f, Shader.TileMode.CLAMP)
                    .asComposeRenderEffect()
            }
        } else {
            Modifier
        }

        val expandAnim = remember { Animatable(if (nowPlayingExpanded) 1f else 0f) }
        var isDraggingNowPlaying by remember { mutableStateOf(false) }
        var expandSnapNonce by remember { mutableIntStateOf(0) }
        var miniPlayerBounds by remember { mutableStateOf<CoverBounds?>(null) }
        val coroutineScope = rememberCoroutineScope()
        val density = LocalDensity.current

        val nowPlayingAvailable = playback.currentTrack != null && activeVideo == null && !inPipMode
        LaunchedEffect(nowPlayingExpanded, nowPlayingAvailable, expandSnapNonce, motion.systemReduced, motion.performanceModeEnabled, motion.enableSpringPhysics) {
            if (isDraggingNowPlaying) return@LaunchedEffect
            val target = if (nowPlayingExpanded && nowPlayingAvailable) 1f else 0f
            if (motion.systemReduced) {
                expandAnim.snapTo(target)
            } else {
                val durationMs = if (motion.performanceModeEnabled || !motion.enableSpringPhysics) {
                    motion.tabTransitionDurationMs.coerceIn(120, 240)
                } else {
                    320
                }
                expandAnim.animateTo(
                    targetValue = target,
                    animationSpec = tween(durationMillis = durationMs, easing = FastOutSlowInEasing)
                )
            }
        }
        val isExpandedOrAnimating by remember {
            derivedStateOf { expandAnim.value > 0.005f }
        }
        val isFullyExpanded by remember {
            derivedStateOf { expandAnim.value >= 0.99f }
        }
        val nowPlayingOverlayVisible = nowPlayingAvailable && (nowPlayingExpanded || isExpandedOrAnimating)
        val videoOverlayVisible = activeVideo != null && (videoExpanded || inPipMode)
        val isMainUiOccluded = (nowPlayingOverlayVisible && isFullyExpanded) || videoOverlayVisible

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .then(drawerBlurModifier)
        ) {
            val dragTravelPx = remember(maxHeight, density) {
                with(density) { (maxHeight * 0.58f).toPx().coerceAtLeast(240f) }
            }
            TempoAppBackdrop(
                modifier = Modifier.fillMaxSize(),
                artworkPalette = if (prefs.customBackgroundUri == null) globalArtPalette else null,
                customBgBitmap = customBgBitmap,
                isActive = !isMainUiOccluded
            )

            val useRail = maxWidth >= 700.dp
            val showMusicMini = playback.currentTrack != null && activeVideo == null
            val showVideoMini = activeVideo != null && !videoExpanded && !inPipMode
            val showMiniBar = showMusicMini || showVideoMini
            val listBottomPadding = when {
                useRail && showMiniBar -> 84.dp
                useRail -> 24.dp
                showMiniBar -> 174.dp
                else -> 100.dp
            }

            androidx.compose.runtime.CompositionLocalProvider(
                com.example.ui.components.LocalTempoAnimationsActive provides !isMainUiOccluded
            ) {
            Row(modifier = Modifier.fillMaxSize()) {
                if (useRail && !inPipMode) {
                    TempoNavigationRail(
                        selectedTab = selectedTab,
                        onSelectTab = {
                            motion.tick(haptics)
                            viewModel.selectTab(it)
                        }
                    )
                }

                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    // Main tab content
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .statusBarsPadding()
                    ) {
                        AnimatedContent(
                            targetState = selectedTab,
                            transitionSpec = {
                                when {
                                    motion.systemReduced ->
                                        EnterTransition.None togetherWith ExitTransition.None
                                    motion.performanceModeEnabled || !motion.enableSpringPhysics ->
                                        fadeIn(tween(motion.tabTransitionDurationMs.coerceAtLeast(60))) togetherWith
                                            fadeOut(tween((motion.tabTransitionDurationMs * 0.8f).roundToInt().coerceAtLeast(40)))
                                    else -> {
                                        val dir = if (targetState.ordinal >= initialState.ordinal) 1 else -1
                                        val ms = motion.tabTransitionDurationMs
                                        (slideInHorizontally(tween(ms, easing = FastOutSlowInEasing)) { it / 8 * dir } +
                                            fadeIn(tween(ms, easing = FastOutSlowInEasing))) togetherWith
                                            (slideOutHorizontally(tween(ms, easing = FastOutSlowInEasing)) { -it / 8 * dir } +
                                                fadeOut(tween((ms / 2).coerceAtLeast(1), easing = FastOutSlowInEasing)))
                                    }
                                }
                            },
                            label = "main_tab_transition"
                        ) { tab ->
                            when (tab) {
                                MainTab.MUSIC -> MusicScreen(
                                    subTab = musicSubTab,
                                    tracks = tracks,
                                    stackedTracks = stackedTracks,
                                    albums = albums,
                                    artists = artists,
                                    playlists = playlists,
                                    currentTrackUri = playback.currentTrack?.uri,
                                    isPlaying = playback.isPlaying,
                                    isScanning = isScanning,
                                    isLibraryLoaded = isLibraryLoaded,
                                    searchQuery = searchQuery,
                                    audioModActive = audioModState.params.enabled,
                                    bottomContentPadding = listBottomPadding,
                                    selectedMood = selectedMood,
                                    sortOrder = audioSortOrder,
                                    mostPlayed = mostPlayed,
                                    mostPlayedTracks = mostPlayedTracks,
                                    recentlyPlayedTracks = recentlyPlayedTracks,
                                    forgottenGems = forgottenGems,
                                    artworkRevisions = artworkRevisions,
                                    hashForTrack = viewModel::hashForTrack,
                                    songsScrollIndex = prefs.songsScrollIndex,
                                    songsScrollOffset = prefs.songsScrollOffset,
                                    albumsScrollIndex = prefs.albumsScrollIndex,
                                    albumsScrollOffset = prefs.albumsScrollOffset,
                                    artistsScrollIndex = prefs.artistsScrollIndex,
                                    artistsScrollOffset = prefs.artistsScrollOffset,
                                    onSaveSongsScroll = viewModel::saveSongsScroll,
                                    onSaveAlbumsScroll = viewModel::saveAlbumsScroll,
                                    onSaveArtistsScroll = viewModel::saveArtistsScroll,
                                    onSelectSubTab = viewModel::selectMusicSubTab,
                                    onSelectMood = viewModel::selectMoodFilter,
                                    onSelectSortOrder = viewModel::setAudioSortOrder,
                                    onSearchChange = viewModel::updateSearchQuery,
                                    onScanMusic = requestAudioScan,
                                    onImportFiles = { importAudioFilesLauncher.launch(arrayOf("audio/*")) },
                                    onImportFolder = { importAudioFolderLauncher.launch(null) },
                                    onPlayTracks = viewModel::playTrackList,
                                    onTrueShuffle = { list -> viewModel.playWithTrueShuffle(list) },
                                    onDjFlow = { list -> viewModel.playDjFlow(list) },
                                    onStartRadio = viewModel::startVibeRadio,
                                    onEnqueueNext = viewModel::enqueueNext,
                                    onToggleFavorite = viewModel::toggleFavorite,
                                    onAddTrackToPlaylist = viewModel::addTrackToPlaylist,
                                    onCreatePlaylistWithTrack = { name, track ->
                                        viewModel.createPlaylist(name, listOf(track))
                                    },
                                    onDeleteTrack = viewModel::deleteTrack,
                                    onShareTrack = { track ->
                                        scope.launch {
                                            val shareUri = viewModel.prepareShareUri(track)
                                            if (shareUri != null) {
                                                val intent = Intent(Intent.ACTION_SEND).apply {
                                                    type = track.mimeType.ifBlank { "audio/*" }
                                                    putExtra(Intent.EXTRA_STREAM, shareUri)
                                                    putExtra(Intent.EXTRA_SUBJECT, track.title)
                                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                }
                                                runCatching {
                                                    context.startActivity(Intent.createChooser(intent, "Share ${track.title}"))
                                                }.onFailure {
                                                    snackbarHostState.showSnackbar("No app found to share this audio file.")
                                                }
                                            } else {
                                                snackbarHostState.showSnackbar("Could not prepare \"${track.title}\" for sharing.")
                                            }
                                        }
                                    },
                                    onLoadTrackDetails = viewModel::loadTrackDetails,
                                    onOpenAudioMod = { viewModel.setShowAudioModSheet(true) },
                                    onOpenAlbumDrawer = { album -> selectedAlbumDrawer = album },
                                    onOpenArtistDrawer = { artist -> selectedArtistDrawer = artist }
                                )

                                MainTab.VIDEOS -> VideosScreen(
                                    subTab = videoSubTab,
                                    videos = videos,
                                    videoPlaylists = videoPlaylists,
                                    bottomContentPadding = listBottomPadding,
                                    isPartialVideoPermission = partialVideoPermission,
                                    isLibraryLoaded = isLibraryLoaded,
                                    videosScrollIndex = prefs.videosScrollIndex,
                                    videosScrollOffset = prefs.videosScrollOffset,
                                    favoriteVideoIds = prefs.favoriteVideoIds,
                                    onSaveVideosScroll = viewModel::saveVideosScroll,
                                    onSelectSubTab = viewModel::selectVideoSubTab,
                                    onPickVideoFolder = { importVideoFolderLauncher.launch(null) },
                                    onPickVideosPhotoPicker = {
                                        photoPickerVideosLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                        )
                                    },
                                    onPickVideosFiles = { browseVideoFilesLauncher.launch(arrayOf("video/*")) },
                                    onScanVideos = requestVideoScan,
                                    onLoadThumbnailUri = viewModel::loadVideoThumbnailUri,
                                    onPlayVideo = { video, resume -> viewModel.playVideo(video, resume) },
                                    onDeleteVideo = viewModel::deleteVideo,
                                    onDeleteVideoFile = viewModel::deleteVideoFile,
                                    onToggleFavoriteVideo = viewModel::toggleFavoriteVideo,
                                    onShareVideo = { video ->
                                        val uri = runCatching { Uri.parse(video.uri) }.getOrNull()
                                        if (uri != null) {
                                            val intent = Intent(Intent.ACTION_SEND).apply {
                                                type = "video/*"
                                                putExtra(Intent.EXTRA_STREAM, uri)
                                                putExtra(Intent.EXTRA_SUBJECT, video.title)
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            runCatching {
                                                context.startActivity(Intent.createChooser(intent, "Share ${video.title}"))
                                            }.onFailure {
                                                scope.launch {
                                                    snackbarHostState.showSnackbar("No app found to share this video.")
                                                }
                                            }
                                        }
                                    },
                                    onPickSubtitles = {
                                        pickVideoSubtitlesLauncher.launch(
                                            arrayOf("text/plain", "application/x-subrip", "text/vtt", "application/octet-stream", "*/*")
                                        )
                                    },
                                    onCreateVideoPlaylist = viewModel::createVideoPlaylist,
                                    onRenameVideoPlaylist = viewModel::renameVideoPlaylist,
                                    onDeleteVideoPlaylist = viewModel::deleteVideoPlaylist,
                                    onAddVideosToPlaylist = viewModel::addVideosToPlaylist,
                                    onRemoveVideoFromPlaylist = viewModel::removeVideoFromPlaylist
                                )

                                MainTab.PLAYLISTS -> PlaylistsScreen(
                                    playlists = playlists,
                                    allTracks = allTracks,
                                    currentTrackUri = playback.currentTrack?.uri,
                                    isPlaying = playback.isPlaying,
                                    artworkRevisions = artworkRevisions,
                                    hashForTrack = viewModel::hashForTrack,
                                    bottomContentPadding = listBottomPadding,
                                    onCreatePlaylist = { name -> viewModel.createPlaylist(name) },
                                    onRenamePlaylist = viewModel::renamePlaylist,
                                    onDeletePlaylist = viewModel::deletePlaylist,
                                    onRemoveTrackFromPlaylist = viewModel::removeTrackFromPlaylist,
                                    onMoveTrackInPlaylist = viewModel::moveTrackInPlaylist,
                                    onAddTracksToPlaylist = viewModel::addTracksToPlaylist,
                                    onSetPlaylistCover = viewModel::setPlaylistCover,
                                    onClearPlaylistCover = viewModel::clearPlaylistCover,
                                    onToggleFavorite = viewModel::toggleFavorite,
                                    onEnqueueNext = viewModel::enqueueNext,
                                    onPlayTracks = { list, idx -> viewModel.playTrackList(list, idx) },
                                    onTrueShuffle = { list -> viewModel.playWithTrueShuffle(list) }
                                )

                                MainTab.SETTINGS -> SettingsScreen(
                                    prefs = prefs,
                                    cacheSizeBytes = cacheSizeBytes,
                                    trackCount = allTracks.size,
                                    videoCount = videos.size,
                                    bottomContentPadding = listBottomPadding,
                                    equalizer = prefs.equalizer,
                                    visualizerStrength = prefs.visualizerStrength,
                                    savedAudioFolders = savedAudioFolders,
                                    savedVideoFolders = savedVideoFolders,
                                    onSetThemeMode = { mode -> handleThemeSwitch(mode, null) },
                                    onSetThemeModeWithOrigin = handleThemeSwitch,
                                    onSetAccentColor = viewModel::setAccentColor,
                                    onSetPerformanceMode = viewModel::setPerformanceMode,
                                    onSetAnimationIntensity = viewModel::setAnimationIntensity,
                                    onSetAmbientGlow = viewModel::setAmbientGlow,
                                    onSetLiveVisualizer = viewModel::setLiveVisualizer,
                                    onSetVisualizerStrength = viewModel::setVisualizerStrength,
                                    onSetHaptics = viewModel::setHaptics,
                                    onSetCrossfadeSeconds = viewModel::setCrossfadeSeconds,
                                    onSetSeekBarStyle = viewModel::setSeekBarStyle,
                                    waveformPrefetchProgress = waveformPrefetchProgress,
                                    onSetWaveformPrefetchEnabled = viewModel::setWaveformPrefetchEnabled,
                                    onSetPeakLimiter = viewModel::setPeakLimiter,
                                    onSetResumeLastPosition = viewModel::setResumeLastPosition,
                                    onSetAudioModStayOn = viewModel::setAudioModStayOn,
                                    onResetAudioMod = viewModel::resetAudioMod,
                                    onOpenEqualizer = { viewModel.setShowEqualizerSheet(true) },
                                    onRescanMusic = requestAudioScan,
                                    onImportMusicFolder = { importAudioFolderLauncher.launch(null) },
                                    onRemoveAudioFolder = viewModel::removeSavedAudioFolder,
                                    onImportMusicFiles = { importAudioFilesLauncher.launch(arrayOf("audio/*")) },
                                    onAddVideoFolder = { importVideoFolderLauncher.launch(null) },
                                    onRemoveVideoFolder = viewModel::removeSavedVideoFolder,
                                    onAddVideos = {
                                        photoPickerVideosLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                        )
                                    },
                                    onClearCache = viewModel::clearCache,
                                    onClearFetchedLyrics = viewModel::clearAllFetchedLyrics,
                                    onClearFetchedCovers = viewModel::clearAllFetchedCovers,
                                    onSetYoutubeCoverFallback = viewModel::setYoutubeCoverFallback,
                                    onReplayTutorial = viewModel::replayTutorial,
                                    onSetLoudnessNormalization = viewModel::setLoudnessNormalization,
                                    onSetContextAwareAudioMod = viewModel::setContextAwareAudioMod,
                                    onSetSmartCrossfade = viewModel::setSmartCrossfade,
                                    onSetTrueShuffle = viewModel::setTrueShuffle,
                                    onSetDjFlow = viewModel::setDjFlow,
                                    onPickCustomBackground = {
                                        customBgPickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    },
                                    onClearCustomBackground = viewModel::clearCustomBackgroundImage,
                                    onSetCustomBackgroundBlur = viewModel::setCustomBackgroundBlur,
                                    scannerStatusText = scannerStatusText,
                                    audioOutputLabel = audioContextHint.outputLabel
                                )
                            }
                        }
                    }

                    // Bottom gradient fade scrim
                    if (!useRail && !inPipMode) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(if (showMiniBar) 174.dp else 108.dp)
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            ComposeColor.Transparent,
                                            palette.background.copy(alpha = if (palette.isLiquidGlass) 0.45f else 0.72f),
                                            palette.background.copy(alpha = if (palette.isLiquidGlass) 0.80f else 0.94f)
                                        )
                                    )
                                )
                        )
                    }

                    // Joined Dark Mini Player (Music OR Minimized Live Video) + Bottom Nav Bar
                    if (!inPipMode) {
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                        ) {
                            AnimatedVisibility(
                                visible = showVideoMini,
                                enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                                exit = slideOutVertically(targetOffsetY = { it }) + fadeOut()
                            ) {
                                activeVideo?.let { vid ->
                                    MiniVideoPlayerBar(
                                        video = vid,
                                        videoSnapshot = videoSnapshot,
                                        videoPositionMsFlow = viewModel.videoPositionMs,
                                        videoPlayer = if (!videoExpanded) viewModel.getVideoExoPlayer() else null,
                                        onExpand = viewModel::expandVideoPlayer,
                                        onTogglePlayPause = viewModel::toggleVideoPlayPause,
                                        onClose = viewModel::closeVideoPlayer,
                                        joinedToBottomBar = !useRail,
                                        isLandscapeDocked = useRail
                                    )
                                }
                            }

                            AnimatedVisibility(
                                visible = showMusicMini,
                                enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                                exit = slideOutVertically(targetOffsetY = { it }) + fadeOut()
                            ) {
                                playback.currentTrack?.let { track ->
                                    MiniPlayerBar(
                                        track = track,
                                        playback = playback,
                                        positionMsFlow = viewModel.positionMs,
                                        audioModName = activeModLabel,
                                        coverArtBytes = currentCoverBytes,
                                        artworkRevision = currentArtworkRevision,
                                        expandProgressProvider = { expandAnim.value },
                                        onMiniBoundsChanged = { bounds ->
                                            if (expandAnim.value <= 0.02f || miniPlayerBounds == null) {
                                                miniPlayerBounds = bounds
                                            }
                                        },
                                        onExpand = { viewModel.setNowPlayingExpanded(true) },
                                        onTogglePlayPause = viewModel::togglePlayPause,
                                        onSkipNext = viewModel::skipNext,
                                        onSkipPrevious = viewModel::skipPrevious,
                                        onToggleFavorite = { viewModel.toggleFavorite(track) },
                                        joinedToBottomBar = !useRail,
                                        isLandscapeDocked = useRail
                                    )
                                }
                            }

                            if (!useRail) {
                                TempoBottomNavigationBar(
                                    selectedTab = selectedTab,
                                    joinedToMiniPlayer = showMiniBar,
                                    onSelectTab = {
                                        motion.tick(haptics)
                                        viewModel.selectTab(it)
                                    }
                                )
                            }
                        }
                    }

                    // Snackbar notifications
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = if (showMiniBar) 152.dp else 88.dp, start = 16.dp, end = 16.dp)
                    ) { data ->
                        Snackbar(
                            snackbarData = data,
                            containerColor = palette.surfaceRaised,
                            contentColor = palette.inkPrimary,
                            shape = RoundedCornerShape(14.dp)
                        )
                    }
                }
            }
            }

            // Hoisted Album & Artist drawers sit above Mini Player, bottom tab bar, and snackbars
            selectedAlbumDrawer?.let { album ->
                val coverTrackHash = album.tracks.firstOrNull()?.let(viewModel::hashForTrack)
                CollectionDrawerSheet(
                    typeLabel = "Album",
                    metaSummary = "${album.trackCount} ${if (album.trackCount == 1) "song" else "songs"}",
                    title = album.title,
                    subtitle = album.artist,
                    coverArtUri = album.albumArtUri,
                    coverTrackHash = coverTrackHash,
                    coverRevision = coverTrackHash?.let { artworkRevisions[it] ?: 0 } ?: 0,
                    tracks = album.tracks,
                    currentTrackUri = playback.currentTrack?.uri,
                    isPlaying = playback.isPlaying,
                    bottomContentPadding = 24.dp,
                    drawerTestTag = "album_drawer",
                    onDismiss = { selectedAlbumDrawer = null },
                    onPlayTrack = { list, idx -> viewModel.playTrackList(list, idx) },
                    onShufflePlay = { list -> if (list.isNotEmpty()) viewModel.playWithTrueShuffle(list) },
                    actionIcons = {
                        IconButton(onClick = { album.tracks.firstOrNull()?.let { nowPlayingPlaylistTrack = it } }) {
                            Icon(
                                painter = painterResource(R.drawable.ic_ui_playlist_add),
                                contentDescription = "Add album track to playlist",
                                tint = palette.inkPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        IconButton(onClick = { album.tracks.firstOrNull()?.let(viewModel::startVibeRadio) }) {
                            Icon(
                                painter = painterResource(R.drawable.ic_ui_radio),
                                contentDescription = "Start album radio",
                                tint = palette.inkPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    },
                    onToggleFavorite = viewModel::toggleFavorite,
                    onAddToPlaylist = { track -> nowPlayingPlaylistTrack = track },
                    onEnqueueNext = viewModel::enqueueNext,
                    onShareTrack = { track ->
                        scope.launch {
                            val shareUri = viewModel.prepareShareUri(track)
                            if (shareUri != null) {
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = track.mimeType.ifBlank { "audio/*" }
                                    putExtra(Intent.EXTRA_STREAM, shareUri)
                                    putExtra(Intent.EXTRA_SUBJECT, track.title)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                runCatching {
                                    context.startActivity(Intent.createChooser(intent, "Share ${track.title}"))
                                }.onFailure {
                                    snackbarHostState.showSnackbar("No app found to share this audio file.")
                                }
                            } else {
                                snackbarHostState.showSnackbar("Could not prepare \"${track.title}\" for sharing.")
                            }
                        }
                    }
                )
            }

            selectedArtistDrawer?.let { artist ->
                val coverTrackHash = artist.tracks.firstOrNull()?.let(viewModel::hashForTrack)
                CollectionDrawerSheet(
                    typeLabel = "Artist",
                    metaSummary = "${artist.albumCount} ${if (artist.albumCount == 1) "album" else "albums"} • ${artist.trackCount} ${if (artist.trackCount == 1) "song" else "songs"}",
                    title = artist.name,
                    subtitle = "",
                    coverArtUri = artist.albumArtUri,
                    coverTrackHash = coverTrackHash,
                    coverRevision = coverTrackHash?.let { artworkRevisions[it] ?: 0 } ?: 0,
                    tracks = artist.tracks,
                    currentTrackUri = playback.currentTrack?.uri,
                    isPlaying = playback.isPlaying,
                    bottomContentPadding = 24.dp,
                    drawerTestTag = "artist_drawer",
                    onDismiss = { selectedArtistDrawer = null },
                    onPlayTrack = { list, idx -> viewModel.playTrackList(list, idx) },
                    onShufflePlay = { list -> if (list.isNotEmpty()) viewModel.playWithTrueShuffle(list) },
                    actionIcons = {
                        IconButton(onClick = { artist.tracks.firstOrNull()?.let { nowPlayingPlaylistTrack = it } }) {
                            Icon(
                                painter = painterResource(R.drawable.ic_ui_playlist_add),
                                contentDescription = "Add artist track to playlist",
                                tint = palette.inkPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        IconButton(onClick = { artist.tracks.firstOrNull()?.let(viewModel::startVibeRadio) }) {
                            Icon(
                                painter = painterResource(R.drawable.ic_ui_radio),
                                contentDescription = "Start artist radio",
                                tint = palette.inkPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    },
                    onToggleFavorite = viewModel::toggleFavorite,
                    onAddToPlaylist = { track -> nowPlayingPlaylistTrack = track },
                    onEnqueueNext = viewModel::enqueueNext,
                    onShareTrack = { track ->
                        scope.launch {
                            val shareUri = viewModel.prepareShareUri(track)
                            if (shareUri != null) {
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = track.mimeType.ifBlank { "audio/*" }
                                    putExtra(Intent.EXTRA_STREAM, shareUri)
                                    putExtra(Intent.EXTRA_SUBJECT, track.title)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                runCatching {
                                    context.startActivity(Intent.createChooser(intent, "Share ${track.title}"))
                                }.onFailure {
                                    snackbarHostState.showSnackbar("No app found to share this audio file.")
                                }
                            } else {
                                snackbarHostState.showSnackbar("Could not prepare \"${track.title}\" for sharing.")
                            }
                        }
                    }
                )
            }

            // Full-Screen Now Playing Overlay (Music) with GPU container-expand transition
            if (nowPlayingOverlayVisible) {
                playback.currentTrack?.let { track ->
                    Box(modifier = Modifier.fillMaxSize()) {
                        NowPlayingScreen(
                            track = track,
                            playback = playback,
                            positionMsFlow = viewModel.positionMs,
                            audioEnergyFlow = viewModel.audioEnergy,
                            visualizerBandsFlow = viewModel.visualizerBands,
                            crossfadeProgressFlow = viewModel.crossfadeProgress,
                            audioModEnabled = audioModState.params.enabled,
                            audioModLabel = audioModState.activePresetName,
                            equalizerEnabled = prefs.equalizer.enabled,
                            visualizerStrength = prefs.visualizerStrength,
                            crossfadeSeconds = prefs.crossfadeSeconds,
                            seekBarStyle = prefs.seekBarStyle,
                            waveformPeaks = currentWaveformPeaks,
                            contextHint = audioContextHint,
                            contextSuggestionsEnabled = prefs.contextAwareAudioModEnabled,
                            dismissedContextPresetId = dismissedContextPresetId,
                            onApplyContextHint = viewModel::applyContextSuggestion,
                            onDismissContextHint = viewModel::dismissContextSuggestion,
                            onCollapse = { viewModel.setNowPlayingExpanded(false) },
                            onTogglePlayPause = viewModel::togglePlayPause,
                            onSeek = viewModel::seekTo,
                            onSkipNext = viewModel::skipNext,
                            onSkipPrevious = viewModel::skipPrevious,
                            onToggleShuffle = viewModel::toggleShuffle,
                            onCycleRepeat = viewModel::cycleRepeatMode,
                            onToggleFavorite = { viewModel.toggleFavorite(track) },
                            onAddToPlaylist = { nowPlayingPlaylistTrack = track },
                            isFavorite = favorites.contains(track.uri),
                            coverArtBytes = currentCoverBytes,
                            artworkRevision = currentArtworkRevision,
                            isCoverFetching = isCoverFetching,
                            skipEmbeddedArt = skippedEmbeddedHashes.contains(viewModel.hashForTrack(track)),
                            hasSeenMissingCoverPrompt = prefs.hasSeenMissingCoverPrompt,
                            onFindCoverArt = { viewModel.fetchCoverArtForCurrentTrack(forceRefresh = false) },
                            onRefetchCoverArt = { viewModel.fetchCoverArtForCurrentTrack(forceRefresh = true) },
                            onRejectCoverArt = viewModel::rejectCurrentCover,
                            onClearCoverArt = viewModel::clearCoverArtForCurrentTrack,
                            onDismissMissingCoverPrompt = viewModel::markSeenMissingCoverPrompt,
                            lyrics = currentLyrics,
                            isLyricsLoading = isLyricsLoading,
                            showLyricsView = showLyricsView,
                            hasSeenMissingLyricsPrompt = prefs.hasSeenMissingLyricsPrompt,
                            onToggleLyricsView = viewModel::toggleLyricsView,
                            onClearLyrics = viewModel::clearCurrentLyrics,
                            onOpenLyricsSearch = { viewModel.setShowLyricsSearchDialog(true) },
                            onRetryLyricsSearch = {
                                viewModel.loadLyricsForTrack(
                                    track = track,
                                    forceRefresh = true,
                                    allowNetwork = true
                                )
                            },
                            onPickLyricsFile = {
                                importLyricsFileLauncher.launch(arrayOf("text/plain", "application/octet-stream", "*/*"))
                            },
                            onDismissMissingLyricsPrompt = viewModel::markSeenMissingLyricsPrompt,
                            onOpenAudioMod = { viewModel.setShowAudioModSheet(true) },
                            onOpenEqualizer = { viewModel.setShowEqualizerSheet(true) },
                            onOpenQueue = { viewModel.setShowQueueSheet(true) },
                            onOpenSleepTimer = { viewModel.setShowSleepTimerSheet(true) },
                            expandProgressProvider = { expandAnim.value },
                            miniCardBounds = miniPlayerBounds,
                            sharedArtPalette = if (prefs.customBackgroundUri == null) globalArtPalette else null,
                            onDragProgressStart = {
                                isDraggingNowPlaying = true
                            },
                            onDragProgressDelta = { deltaY ->
                                val next = dragDeltaToExpandProgress(
                                    currentProgress = expandAnim.value,
                                    deltaY = deltaY,
                                    travelDistancePx = dragTravelPx
                                )
                                coroutineScope.launch { expandAnim.snapTo(next) }
                            },
                            onDragProgressEnd = { velocityY ->
                                val shouldStayExpanded = resolveExpandRelease(
                                    progress = expandAnim.value,
                                    velocityY = velocityY,
                                    wasExpanded = nowPlayingExpanded
                                )
                                isDraggingNowPlaying = false
                                viewModel.setNowPlayingExpanded(shouldStayExpanded)
                                expandSnapNonce++
                            }
                        )
                    }
                }
            }

            // Fullscreen VLC-Style Standalone Video Player (Zero notifications, PiP, Minimize to Mini Bar)
            AnimatedVisibility(
                visible = activeVideo != null && (videoExpanded || inPipMode),
                enter = fadeIn(tween(220)),
                exit = fadeOut(tween(180))
            ) {
                activeVideo?.let { video ->
                    val currentIdx = videos.indexOfFirst { it.id == video.id }
                    VideoPlayerScreen(
                        video = video,
                        snapshot = videoSnapshot,
                        positionMsFlow = viewModel.videoPositionMs,
                        videoPlayer = if (videoExpanded || inPipMode) viewModel.getVideoExoPlayer() else null,
                        inPipMode = inPipMode,
                        hasPrevious = currentIdx > 0,
                        hasNext = currentIdx >= 0 && currentIdx < videos.lastIndex,
                        onPreviousVideo = {
                            if (currentIdx > 0) viewModel.playVideo(videos[currentIdx - 1])
                        },
                        onNextVideo = {
                            if (currentIdx in 0 until videos.lastIndex) viewModel.playVideo(videos[currentIdx + 1])
                        },
                        onTogglePlayPause = viewModel::toggleVideoPlayPause,
                        onSeek = viewModel::seekVideoTo,
                        onSeekRelative = viewModel::seekVideoRelative,
                        onSpeedChange = viewModel::setVideoSpeed,
                        onSetRepeatOne = viewModel::setVideoRepeatOne,
                        onSelectAudioTrack = viewModel::selectVideoAudioTrack,
                        onSelectSubtitleTrack = viewModel::selectVideoSubtitleTrack,
                        onLoadExternalSubtitle = viewModel::loadVideoExternalSubtitle,
                        onEnterPip = {
                            val act = context as? MainActivity
                            if (act != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                val aspect = if (video.width > 0 && video.height > 0) {
                                    val raw = video.width.toFloat() / video.height.toFloat()
                                    when {
                                        raw > 2.39f -> Rational(239, 100)
                                        raw < 0.42f -> Rational(100, 239)
                                        else -> Rational(video.width, video.height)
                                    }
                                } else {
                                    Rational(16, 9)
                                }
                                runCatching {
                                    act.enterPictureInPictureMode(
                                        PictureInPictureParams.Builder()
                                            .setAspectRatio(aspect)
                                            .build()
                                    )
                                }
                            }
                        },
                        onMinimize = viewModel::minimizeVideoPlayer,
                        onClose = viewModel::closeVideoPlayer
                    )
                }
            }

            val sheetAccent = CoverPalette.ensureContrast(
                globalArtPalette?.primary ?: palette.primary,
                palette.sheetSurface,
                4.5
            )

            // Modal Audio Mod Studio (Music Only)
            if (showAudioModSheet && activeVideo == null) {
                AudioModSheet(
                    state = audioModState,
                    customMods = customMods,
                    stayOn = prefs.audioModStayOn,
                    audioEnergyFlow = viewModel.audioEnergy,
                    isPlaying = playback.isPlaying,
                    accentOverride = sheetAccent,
                    onDismiss = { viewModel.setShowAudioModSheet(false) },
                    onSetEnabled = viewModel::setAudioModEnabled,
                    onSetStayOn = viewModel::setAudioModStayOn,
                    onApplyPreset = viewModel::applyPreset,
                    onUpdateParams = viewModel::updateAudioModParams,
                    onSaveCustomMod = { modName -> viewModel.saveCustomMod(modName) },
                    onDeleteCustomMod = viewModel::deleteCustomMod,
                    onImportTempMod = { importTempModLauncher.launch(arrayOf("*/*")) },
                    onExportTempMod = { preset ->
                        val json = if (preset != null) viewModel.exportTempModJson(preset)
                        else viewModel.exportCurrentTempModJson()
                        val fileName = (preset?.name ?: audioModState.activePresetName.removeSuffix(" (unsaved)"))
                            .replace(Regex("[^a-zA-Z0-9_-]"), "_")
                            .ifBlank { "tempo_mod" } + ".tempmod"
                        pendingExportJson = json
                        exportTempModLauncher.launch(fileName)
                    },
                    onReset = viewModel::resetAudioMod
                )
            }

            // Modal 5-Band Real-Time Equalizer Sheet (Music Only)
            if (showEqualizerSheet && activeVideo == null) {
                EqualizerSheet(
                    equalizer = prefs.equalizer,
                    accentOverride = sheetAccent,
                    onUpdateEqualizer = viewModel::updateEqualizer,
                    onDismiss = { viewModel.setShowEqualizerSheet(false) }
                )
            }

            // Up Next Queue Sheet with + Add Songs button
            if (showQueueSheet) {
                QueueSheet(
                    queue = playback.queue,
                    currentIndex = playback.currentIndex,
                    isPlaying = playback.isPlaying,
                    allLibraryTracks = allTracks,
                    accentOverride = sheetAccent,
                    onDismiss = { viewModel.setShowQueueSheet(false) },
                    onJumpToIndex = viewModel::jumpToQueueIndex,
                    onMoveItem = viewModel::moveQueueItem,
                    onRemoveIndex = viewModel::removeFromQueue,
                    onAddTracksToQueue = viewModel::addTracksToQueue,
                    onClearQueue = viewModel::clearQueue,
                    onSaveAsPlaylist = { name -> viewModel.createPlaylist(name, playback.queue) }
                )
            }

            // Sleep Timer Sheet
            if (showSleepTimerSheet) {
                SleepTimerSheet(
                    remainingMs = playback.sleepTimerRemainingMs,
                    endOfTrack = playback.sleepTimerEndOfTrack,
                    accentOverride = sheetAccent,
                    onDismiss = { viewModel.setShowSleepTimerSheet(false) },
                    onSelectMinutes = viewModel::startSleepTimerMinutes,
                    onSelectEndOfTrack = viewModel::startSleepTimerEndOfTrack,
                    onCancel = viewModel::cancelSleepTimer
                )
            }

            // Quick Add (+) Playlist Sheet triggered from Now Playing
            nowPlayingPlaylistTrack?.let { targetTrack ->
                AddToPlaylistSheet(
                    track = targetTrack,
                    playlists = playlists,
                    onDismiss = { nowPlayingPlaylistTrack = null },
                    onPickPlaylist = { playlistId ->
                        viewModel.addTrackToPlaylist(playlistId, targetTrack)
                        nowPlayingPlaylistTrack = null
                    },
                    onCreateNew = { name ->
                        viewModel.createPlaylist(name, listOf(targetTrack))
                        nowPlayingPlaylistTrack = null
                    }
                )
            }

            // Custom Background Live Preview Popup with 0dp–60dp Blur Slider
            pendingCustomBgPreviewUri?.let { previewUri ->
                CustomBackgroundPreviewDialog(
                    imageUri = previewUri,
                    initialBlur = prefs.customBackgroundBlur,
                    onDismiss = viewModel::dismissCustomBgPreview,
                    onApply = { finalBlur -> viewModel.confirmCustomBgPreview(previewUri, finalBlur) }
                )
            }

            // Lyrics Search / Retry Query Dialog
            if (showLyricsSearchDialog && playback.currentTrack != null) {
                val currentTrack = playback.currentTrack!!
                com.example.ui.screens.LyricsSearchDialog(
                    initialTitle = currentTrack.title,
                    initialArtist = currentTrack.artist,
                    onDismiss = { viewModel.setShowLyricsSearchDialog(false) },
                    onConfirm = { artist, title ->
                        viewModel.loadLyricsForTrack(
                            track = currentTrack,
                            forceRefresh = true,
                            allowNetwork = true,
                            overrideArtist = artist,
                            overrideTitle = title
                        )
                    }
                )
            }

            // Root-level live Audio Route overlay (Connected card / Disconnected Dynamic Island pill)
            AudioRouteOverlay(
                event = audioRouteEvent,
                onDismiss = audioRouteMonitor::dismiss
            )

            // .tempmod Import Overwrite Confirmation
            pendingImportOverwrite?.let { pending ->
                AlertDialog(
                    onDismissRequest = viewModel::cancelOverwriteImport,
                    containerColor = palette.sheetSurface,
                    title = { Text("Overwrite Preset?", color = palette.inkPrimary) },
                    text = {
                        Text(
                            "A custom mod named \"${pending.name}\" already exists. Replace it with the imported .tempmod file?",
                            color = palette.inkSecondary
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = viewModel::confirmOverwriteImport) {
                            Text("Overwrite", color = palette.error)
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = viewModel::cancelOverwriteImport) {
                            Text("Cancel", color = palette.inkSecondary)
                        }
                    }
                )
            }

            // Custom Mod Save Overwrite Confirmation
            pendingSaveOverwrite?.let { pending ->
                AlertDialog(
                    onDismissRequest = viewModel::cancelOverwriteSaveCustomMod,
                    containerColor = palette.sheetSurface,
                    title = { Text("Overwrite Preset?", color = palette.inkPrimary) },
                    text = {
                        Text(
                            "A custom mod named \"${pending.name}\" already exists. Replace it with your current settings?",
                            color = palette.inkSecondary
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = viewModel::confirmOverwriteSaveCustomMod) {
                            Text("Overwrite", color = palette.error)
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = viewModel::cancelOverwriteSaveCustomMod) {
                            Text("Cancel", color = palette.inkSecondary)
                        }
                    }
                )
            }

            // One-time YouTube cover fallback disclosure
            if (showYoutubeFallbackDialog) {
                AlertDialog(
                    onDismissRequest = viewModel::dismissYoutubeFallbackPrompt,
                    containerColor = palette.sheetSurface,
                    text = {
                        Text(
                            text = androidx.compose.ui.res.stringResource(com.example.R.string.youtube_fallback_dialog_message),
                            color = palette.inkSecondary
                        )
                    },
                    confirmButton = {
                        TextButton(
                            onClick = viewModel::dismissYoutubeFallbackPrompt,
                            modifier = Modifier.testTag("youtube_fallback_dialog_ok_button")
                        ) {
                            Text(
                                text = androidx.compose.ui.res.stringResource(com.example.R.string.action_ok),
                                color = palette.primary
                            )
                        }
                    }
                )
            }

            // First-Launch Tutorial / Onboarding
            val shouldShowOnboarding = !showSplash && preferencesLoaded && (!prefs.hasCompletedOnboarding || showTutorialOverlay)
            AnimatedVisibility(
                visible = shouldShowOnboarding,
                enter = fadeIn(tween(300)),
                exit = fadeOut(tween(260))
            ) {
                TempoOnboardingScreen(
                    themeMode = prefs.themeMode,
                    accentColor = prefs.accentColor,
                    onSelectTheme = viewModel::setThemeMode,
                    onSelectAccent = viewModel::setAccentColor,
                    onFinish = viewModel::completeOnboarding
                )
            }

            // Animated Launch Splash Screen (one-time per install, skipped when playback is active)
            AnimatedVisibility(
                visible = showSplash,
                enter = fadeIn(tween(150)),
                exit = fadeOut(tween(360))
            ) {
                TempoSplashScreen(onFinished = {
                    showSplash = false
                    viewModel.markSeenSplash()
                })
            }

            // True circular screenshot reveal from the tapped theme button (no glowing ring)
            themeRevealState?.let { reveal ->
                ThemeRevealOverlay(
                    state = reveal,
                    progressProvider = { themeRevealAnim.value }
                )
            }
        }
    }
}

@Composable
private fun CustomBackgroundPreviewDialog(
    imageUri: Uri,
    initialBlur: Float,
    onDismiss: () -> Unit,
    onApply: (Float) -> Unit
) {
    val context = LocalContext.current
    val palette = LocalTempoPalette.current
    var blur by remember(imageUri) {
        mutableFloatStateOf(
            initialBlur.coerceIn(AppPreferences.MIN_CUSTOM_BG_BLUR, AppPreferences.MAX_CUSTOM_BG_BLUR)
        )
    }
    var previewBitmap by remember(imageUri) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(imageUri, blur) {
        previewBitmap = ArtworkColorExtractor.loadBlurredBackground(
            context = context,
            imageUri = imageUri.toString(),
            blurRadius = blur,
            minBlur = AppPreferences.MIN_CUSTOM_BG_BLUR
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = palette.sheetSurface,
            border = BorderStroke(1.dp, palette.cardBorderBrush()),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .testTag("custom_bg_preview_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp)
            ) {
                Text(
                    text = "Preview Background",
                    style = MaterialTheme.typography.headlineSmall,
                    color = palette.inkPrimary
                )
                Text(
                    text = "Adjust blur freely (0dp = sharp) before applying",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.inkSecondary
                )
                Spacer(Modifier.height(14.dp))

                // Live preview mockup showing how text & cards look over the chosen image
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(250.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(palette.background)
                        .border(1.dp, palette.border, RoundedCornerShape(18.dp))
                ) {
                    previewBitmap?.let { bmp ->
                        Image(
                            bitmap = bmp,
                            contentDescription = "Background preview",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    // Legibility scrim matching TempoAppBackdrop
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                if (palette.isLight) {
                                    ComposeColor.White.copy(alpha = 0.28f)
                                } else {
                                    ComposeColor.Black.copy(alpha = 0.36f)
                                }
                            )
                    )
                    // Sample card overlay inside preview
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = palette.surfaceRaised,
                        border = BorderStroke(1.dp, palette.cardBorderBrush()),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(12.dp)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = "Tempo Library Preview",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.inkPrimary
                            )
                            Text(
                                text = "Cards and controls stay crisp over your image",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.inkSecondary
                            )
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))

                Text(
                    text = if (blur < 0.5f) "0dp (Sharp / No blur)" else "${blur.roundToInt()}dp blur",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.primary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
                Slider(
                    value = blur,
                    onValueChange = { blur = it },
                    valueRange = AppPreferences.MIN_CUSTOM_BG_BLUR..AppPreferences.MAX_CUSTOM_BG_BLUR,
                    colors = SliderDefaults.colors(
                        thumbColor = palette.inkPrimary,
                        activeTrackColor = palette.primary,
                        inactiveTrackColor = palette.surfaceHigh
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("custom_bg_preview_blur_slider")
                )

                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("custom_bg_preview_cancel_button")
                    ) {
                        Text("Cancel", color = palette.inkSecondary)
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = { onApply(blur) },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.primary,
                            contentColor = palette.onPrimary
                        ),
                        modifier = Modifier.testTag("custom_bg_preview_apply_button")
                    ) {
                        Text("Apply", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun TempoBottomNavigationBar(
    selectedTab: MainTab,
    joinedToMiniPlayer: Boolean = false,
    onSelectTab: (MainTab) -> Unit
) {
    val palette = LocalTempoPalette.current
    val navShape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
    val navBg = when {
        palette.isLiquidGlass -> palette.glassBar
        else -> palette.surface
    }
    val topCornerBackdrop = if (joinedToMiniPlayer) palette.darkSurface else ComposeColor.Transparent

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(topCornerBackdrop)
    ) {
        Surface(
            shape = navShape,
            color = navBg,
            border = if (!joinedToMiniPlayer && !palette.isLight) {
                BorderStroke(1.dp, palette.borderSubtle)
            } else null,
            shadowElevation = if (joinedToMiniPlayer) 0.dp else 10.dp,
            modifier = Modifier
                .fillMaxWidth()
                .clip(navShape)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val effectiveNavBg = if (palette.isLiquidGlass) {
                    CoverPalette.compositeOver(navBg, palette.background)
                } else {
                    navBg
                }
                val activeTintBase = CoverPalette.ensureContrast(
                    palette.primary,
                    effectiveNavBg,
                    4.5
                )
                val inactiveTintBase = CoverPalette.ensureContrast(
                    if (palette.isLight) palette.inkSecondary else ComposeColor(0xFFA7AEC0),
                    effectiveNavBg,
                    4.5
                )
                MainTab.entries.forEach { tab ->
                    val selected = tab == selectedTab
                    val tint by animateColorAsState(
                        targetValue = if (selected) activeTintBase else inactiveTintBase,
                        label = "nav_tint_${tab.name}"
                    )

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(18.dp))
                            .clickable { onSelectTab(tab) }
                            .padding(vertical = 8.dp)
                            .testTag("nav_tab_${tab.name.lowercase()}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                painter = painterResource(tab.iconRes(selected)),
                                contentDescription = tab.label,
                                tint = tint,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = tab.label,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                ),
                                color = tint,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TempoNavigationRail(
    selectedTab: MainTab,
    onSelectTab: (MainTab) -> Unit
) {
    val palette = LocalTempoPalette.current
    val railBg = if (palette.isLiquidGlass) palette.glassBar else palette.surface
    Surface(
        color = railBg,
        modifier = Modifier.fillMaxHeight()
    ) {
        NavigationRail(
            containerColor = ComposeColor.Transparent,
            contentColor = palette.inkPrimary,
            modifier = Modifier
                .fillMaxHeight()
                .statusBarsPadding()
                .windowInsetsPadding(WindowInsets.navigationBars)
        ) {
            Spacer(Modifier.height(16.dp))
            val railActive = CoverPalette.ensureContrast(
                palette.primary,
                railBg,
                4.5
            )
            val railInactive = CoverPalette.ensureContrast(
                if (palette.isLight) palette.inkSecondary else ComposeColor(0xFFA7AEC0),
                railBg,
                4.5
            )
            MainTab.entries.forEach { tab ->
                val selected = tab == selectedTab
                NavigationRailItem(
                    selected = selected,
                    onClick = { onSelectTab(tab) },
                    icon = { Icon(painterResource(tab.iconRes(selected)), contentDescription = tab.label) },
                    label = { Text(tab.label, style = MaterialTheme.typography.labelSmall) },
                    colors = NavigationRailItemDefaults.colors(
                        selectedIconColor = railActive,
                        selectedTextColor = railActive,
                        indicatorColor = palette.primaryContainer,
                        unselectedIconColor = railInactive,
                        unselectedTextColor = railInactive
                    )
                )
            }
        }
    }
}

@DrawableRes
private fun MainTab.iconRes(selected: Boolean): Int = when (this) {
    MainTab.MUSIC -> if (selected) R.drawable.ic_ui_library_music_filled else R.drawable.ic_ui_library_music
    MainTab.VIDEOS -> if (selected) R.drawable.ic_ui_video_library_filled else R.drawable.ic_ui_video_library
    MainTab.PLAYLISTS -> if (selected) R.drawable.ic_ui_queue_music_filled else R.drawable.ic_ui_queue_music
    MainTab.SETTINGS -> if (selected) R.drawable.ic_ui_settings_filled else R.drawable.ic_ui_settings
}
