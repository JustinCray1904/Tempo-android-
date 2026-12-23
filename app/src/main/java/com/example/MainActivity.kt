package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.QueueMusic
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.model.MainTab
import com.example.data.model.TempoThemeMode
import com.example.ui.TempoViewModel
import com.example.ui.components.TempoAppBackdrop
import com.example.ui.motion.LocalMotionConfig
import com.example.ui.screens.AudioModSheet
import com.example.ui.screens.MiniPlayerBar
import com.example.ui.screens.MusicScreen
import com.example.ui.screens.NowPlayingScreen
import com.example.ui.screens.PlaylistsScreen
import com.example.ui.screens.QueueSheet
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SleepTimerSheet
import com.example.ui.screens.VideoPlayerScreen
import com.example.ui.screens.VideosScreen
import com.example.ui.theme.LocalTempoPalette
import com.example.ui.theme.TempoTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import android.content.Intent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import com.example.data.local.AppPreferences
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.playback.PlaybackEngineBridge
import com.example.ui.screens.TempoOnboardingScreen
import com.example.ui.screens.TempoSplashScreen
import com.example.ui.theme.ArtworkColorExtractor
import com.example.ui.theme.ArtworkPalette
import androidx.compose.ui.graphics.Color as ComposeColor

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        setContent {
            TempoApp()
        }
    }
}

@Composable
private fun TempoApp(viewModel: TempoViewModel = viewModel()) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val musicSubTab by viewModel.musicSubTab.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val isScanning by viewModel.isScanning.collectAsStateWithLifecycle()
    val tracks by viewModel.filteredTracks.collectAsStateWithLifecycle()
    val allTracks by viewModel.allTracks.collectAsStateWithLifecycle()
    val albums by viewModel.albums.collectAsStateWithLifecycle()
    val artists by viewModel.artists.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val videos by viewModel.videos.collectAsStateWithLifecycle()
    val playback by viewModel.playback.collectAsStateWithLifecycle()
    val nowPlayingExpanded by viewModel.nowPlayingExpanded.collectAsStateWithLifecycle()
    val showAudioModSheet by viewModel.showAudioModSheet.collectAsStateWithLifecycle()
    val showQueueSheet by viewModel.showQueueSheet.collectAsStateWithLifecycle()
    val showSleepTimerSheet by viewModel.showSleepTimerSheet.collectAsStateWithLifecycle()
    val activeVideo by viewModel.activeVideo.collectAsStateWithLifecycle()
    val audioModState by viewModel.audioModState.collectAsStateWithLifecycle()
    val customMods by viewModel.customAudioMods.collectAsStateWithLifecycle()
    val cacheSizeBytes by viewModel.cacheSizeBytes.collectAsStateWithLifecycle()
    val preferencesLoaded by viewModel.preferencesLoaded.collectAsStateWithLifecycle()
    val showTutorialOverlay by viewModel.showTutorialOverlay.collectAsStateWithLifecycle()
    val stackedTracks by viewModel.filteredStackedTracks.collectAsStateWithLifecycle()
    val selectedMood by viewModel.selectedMoodFilter.collectAsStateWithLifecycle()
    val mostPlayed by viewModel.mostPlayedEntry.collectAsStateWithLifecycle()
    val forgottenGems by viewModel.forgottenGems.collectAsStateWithLifecycle()
    val scannerStatusText by viewModel.scannerStatusText.collectAsStateWithLifecycle()
    val audioContextHint by viewModel.audioContextHint.collectAsStateWithLifecycle()
    val dismissedContextPresetId by viewModel.dismissedContextPresetId.collectAsStateWithLifecycle()
    val pendingImportOverwrite by viewModel.pendingImportOverwrite.collectAsStateWithLifecycle()
    val partialVideoPermission by viewModel.partialVideoPermission.collectAsStateWithLifecycle()

    // Pause active video playback when app enters background
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                PlaybackEngineBridge.pauseVideoIfPlaying()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var showSplash by remember { mutableStateOf(true) }

    val motionConfig = remember(
        prefs.performanceModeEnabled,
        prefs.animationIntensity,
        prefs.ambientGlowEnabled,
        prefs.liveVisualizerEnabled,
        prefs.hapticsEnabled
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

    // Initial check: auto-scan audio & videos if permissions are already granted
    LaunchedEffect(Unit) {
        val granted = ContextCompat.checkSelfPermission(context, audioPermission) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            viewModel.onAudioPermissionResult(true)
        }
        val videoFullGranted = ContextCompat.checkSelfPermission(context, videoPermission) == PackageManager.PERMISSION_GRANTED
        val videoPartialGranted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED
        if (videoFullGranted || videoPartialGranted) {
            viewModel.onVideoPermissionResult(
                granted = videoFullGranted,
                isPartial = !videoFullGranted && videoPartialGranted
            )
        }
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

    // Zero-permission pickers & .tempmod I/O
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
        if (uri != null) viewModel.setCustomBackgroundImage(uri)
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

    // Toast / Snackbar messages & playback error banner
    LaunchedEffect(Unit) {
        viewModel.toastMessage.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    LaunchedEffect(playback.errorMessage) {
        val err = playback.errorMessage
        if (err != null) {
            snackbarHostState.showSnackbar(err)
            com.example.playback.PlaybackEngineBridge.clearError()
        }
    }

    // Sync status & navigation bar icon brightness with active (or System) theme
    val systemDark = isSystemInDarkTheme()
    val effectiveIsLight = prefs.themeMode == TempoThemeMode.LIGHT ||
        (prefs.themeMode == TempoThemeMode.SYSTEM && !systemDark)

    val themeReveal = remember { Animatable(1f) }
    var previousThemeMode by remember { mutableStateOf(prefs.themeMode) }
    LaunchedEffect(prefs.themeMode, effectiveIsLight) {
        if (prefs.themeMode != previousThemeMode) {
            previousThemeMode = prefs.themeMode
            themeReveal.snapTo(0f)
            themeReveal.animateTo(1f, tween(durationMillis = 480, easing = FastOutSlowInEasing))
        }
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

    TempoTheme(
        themeMode = prefs.themeMode,
        accentColor = prefs.accentColor,
        motionConfig = motionConfig
    ) {
        val palette = LocalTempoPalette.current
        val motion = LocalMotionConfig.current
        val haptics = LocalHapticFeedback.current
        val activeModLabel = if (audioModState.params.enabled) {
            audioModState.activePresetName
        } else null

        var globalArtPalette by remember { mutableStateOf<ArtworkPalette?>(null) }
        LaunchedEffect(playback.currentTrack?.albumArtUri, prefs.customBackgroundUri, palette.primary, palette.secondary) {
            val artUri = playback.currentTrack?.albumArtUri
            if (prefs.customBackgroundUri == null && !artUri.isNullOrBlank()) {
                globalArtPalette = ArtworkColorExtractor.extract(
                    context = context,
                    artUri = artUri,
                    fallbackPrimary = palette.primary,
                    fallbackSecondary = palette.secondary
                )
            } else {
                globalArtPalette = null
            }
        }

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

        BoxWithConstraints(
            modifier = Modifier.fillMaxSize()
        ) {
            // Atmospheric backdrop: custom blurred image takes whole-app precedence; otherwise playing artwork colors tint the whole app
            TempoAppBackdrop(
                modifier = Modifier.fillMaxSize(),
                artworkPalette = if (prefs.customBackgroundUri == null) globalArtPalette else null,
                customBgBitmap = customBgBitmap
            )

            val useRail = maxWidth >= 700.dp
            val showMiniPlayer = playback.currentTrack != null && activeVideo == null
            val listBottomPadding = when {
                useRail && showMiniPlayer -> 92.dp
                useRail -> 24.dp
                showMiniPlayer -> 182.dp
                else -> 114.dp
            }

            Row(modifier = Modifier.fillMaxSize()) {
                if (useRail) {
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
                                if (motion.performanceModeEnabled) {
                                    fadeIn(tween(100)) togetherWith fadeOut(tween(80))
                                } else {
                                    val dir = if (targetState.ordinal >= initialState.ordinal) 1 else -1
                                    (slideInHorizontally(tween(motion.tabTransitionDurationMs)) { it / 8 * dir } +
                                        fadeIn(tween(motion.tabTransitionDurationMs))) togetherWith
                                        (slideOutHorizontally(tween(motion.tabTransitionDurationMs)) { -it / 8 * dir } +
                                            fadeOut(tween(motion.tabTransitionDurationMs / 2)))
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
                                    searchQuery = searchQuery,
                                    audioModActive = audioModState.params.enabled,
                                    bottomContentPadding = listBottomPadding,
                                    selectedMood = selectedMood,
                                    mostPlayed = mostPlayed,
                                    forgottenGems = forgottenGems,
                                    onSelectSubTab = viewModel::selectMusicSubTab,
                                    onSelectMood = viewModel::selectMoodFilter,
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
                                    onOpenAudioMod = { viewModel.setShowAudioModSheet(true) }
                                )

                                MainTab.VIDEOS -> VideosScreen(
                                    videos = videos,
                                    bottomContentPadding = listBottomPadding,
                                    isPartialVideoPermission = partialVideoPermission,
                                    onPickVideosPhotoPicker = {
                                        photoPickerVideosLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                        )
                                    },
                                    onPickVideosFiles = { browseVideoFilesLauncher.launch(arrayOf("video/*")) },
                                    onScanVideos = requestVideoScan,
                                    onLoadThumbnailUri = viewModel::loadVideoThumbnailUri,
                                    onPlayVideo = viewModel::playVideo,
                                    onDeleteVideo = viewModel::deleteVideo
                                )

                                MainTab.PLAYLISTS -> PlaylistsScreen(
                                    playlists = playlists,
                                    allTracks = allTracks,
                                    bottomContentPadding = listBottomPadding,
                                    onCreatePlaylist = { name -> viewModel.createPlaylist(name) },
                                    onRenamePlaylist = viewModel::renamePlaylist,
                                    onDeletePlaylist = viewModel::deletePlaylist,
                                    onRemoveTrackFromPlaylist = viewModel::removeTrackFromPlaylist,
                                    onAddTracksToPlaylist = viewModel::addTracksToPlaylist,
                                    onSetPlaylistCover = viewModel::setPlaylistCover,
                                    onClearPlaylistCover = viewModel::clearPlaylistCover,
                                    onToggleFavorite = viewModel::toggleFavorite,
                                    onPlayTracks = viewModel::playTrackList
                                )

                                MainTab.SETTINGS -> SettingsScreen(
                                    prefs = prefs,
                                    cacheSizeBytes = cacheSizeBytes,
                                    trackCount = allTracks.size,
                                    videoCount = videos.size,
                                    bottomContentPadding = listBottomPadding,
                                    onSetThemeMode = viewModel::setThemeMode,
                                    onSetAccentColor = viewModel::setAccentColor,
                                    onSetPerformanceMode = viewModel::setPerformanceMode,
                                    onSetAnimationIntensity = viewModel::setAnimationIntensity,
                                    onSetAmbientGlow = viewModel::setAmbientGlow,
                                    onSetLiveVisualizer = viewModel::setLiveVisualizer,
                                    onSetHaptics = viewModel::setHaptics,
                                    onSetCrossfadeSeconds = viewModel::setCrossfadeSeconds,
                                    onSetPeakLimiter = viewModel::setPeakLimiter,
                                    onSetResumeLastPosition = viewModel::setResumeLastPosition,
                                    onSetAudioModStayOn = viewModel::setAudioModStayOn,
                                    onResetAudioMod = viewModel::resetAudioMod,
                                    onRescanMusic = requestAudioScan,
                                    onImportMusicFolder = { importAudioFolderLauncher.launch(null) },
                                    onImportMusicFiles = { importAudioFilesLauncher.launch(arrayOf("audio/*")) },
                                    onAddVideos = {
                                        photoPickerVideosLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                        )
                                    },
                                    onClearCache = viewModel::clearCache,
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

                    // Bottom gradient fade scrim so scrolled text melts cleanly beneath floating nav & mini player
                    if (!useRail) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(if (showMiniPlayer) 186.dp else 118.dp)
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            ComposeColor.Transparent,
                                            palette.background.copy(alpha = if (palette.isLiquidGlass) 0.55f else 0.78f),
                                            palette.background.copy(alpha = if (palette.isLiquidGlass) 0.88f else 0.96f)
                                        )
                                    )
                                )
                        )
                    }

                    // Bottom Mini Player + Floating Clipped Bottom Navigation Bar stack
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .then(
                                if (useRail) Modifier.windowInsetsPadding(WindowInsets.navigationBars)
                                else Modifier
                            )
                    ) {
                        AnimatedVisibility(
                            visible = showMiniPlayer,
                            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut()
                        ) {
                            playback.currentTrack?.let { track ->
                                MiniPlayerBar(
                                    track = track,
                                    playback = playback,
                                    positionMsFlow = viewModel.positionMs,
                                    audioModName = activeModLabel,
                                    onExpand = { viewModel.setNowPlayingExpanded(true) },
                                    onTogglePlayPause = viewModel::togglePlayPause,
                                    onSkipNext = viewModel::skipNext
                                )
                            }
                        }

                        if (!useRail) {
                            TempoBottomNavigationBar(
                                selectedTab = selectedTab,
                                onSelectTab = {
                                    motion.tick(haptics)
                                    viewModel.selectTab(it)
                                }
                            )
                        }
                    }

                    // Snackbar notifications
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = if (showMiniPlayer) 152.dp else 88.dp, start = 16.dp, end = 16.dp)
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

            // Full-Screen Morphing Now Playing Overlay
            AnimatedVisibility(
                visible = nowPlayingExpanded && playback.currentTrack != null && activeVideo == null,
                enter = slideInVertically(
                    animationSpec = motion.sheetSpec(),
                    initialOffsetY = { it }
                ) + fadeIn(tween(220)),
                exit = slideOutVertically(
                    animationSpec = motion.sheetSpec(),
                    targetOffsetY = { it }
                ) + fadeOut(tween(180))
            ) {
                playback.currentTrack?.let { track ->
                    NowPlayingScreen(
                        track = track,
                        playback = playback,
                        positionMsFlow = viewModel.positionMs,
                        audioEnergyFlow = viewModel.audioEnergy,
                        crossfadeProgressFlow = viewModel.crossfadeProgress,
                        audioModEnabled = audioModState.params.enabled,
                        audioModLabel = audioModState.activePresetName,
                        crossfadeSeconds = prefs.crossfadeSeconds,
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
                        onOpenAudioMod = { viewModel.setShowAudioModSheet(true) },
                        onOpenQueue = { viewModel.setShowQueueSheet(true) },
                        onOpenSleepTimer = { viewModel.setShowSleepTimerSheet(true) }
                    )
                }
            }

            // Full-Bleed Video Player Screen (Audio Mod automatically bypassed)
            AnimatedVisibility(
                visible = activeVideo != null,
                enter = fadeIn(tween(220)),
                exit = fadeOut(tween(180))
            ) {
                activeVideo?.let { video ->
                    val currentIdx = videos.indexOfFirst { it.id == video.id }
                    VideoPlayerScreen(
                        video = video,
                        playback = playback,
                        positionMsFlow = viewModel.positionMs,
                        hasPrevious = currentIdx > 0,
                        hasNext = currentIdx >= 0 && currentIdx < videos.lastIndex,
                        onPreviousVideo = {
                            if (currentIdx > 0) viewModel.playVideo(videos[currentIdx - 1])
                        },
                        onNextVideo = {
                            if (currentIdx in 0 until videos.lastIndex) viewModel.playVideo(videos[currentIdx + 1])
                        },
                        onTogglePlayPause = viewModel::togglePlayPause,
                        onSeek = viewModel::seekTo,
                        onSeekRelative = viewModel::seekRelative,
                        onSpeedChange = viewModel::setVideoSpeed,
                        onClose = viewModel::closeVideoPlayer
                    )
                }
            }

            // Modal Audio Mod Studio (Music Only)
            if (showAudioModSheet && activeVideo == null) {
                AudioModSheet(
                    state = audioModState,
                    customMods = customMods,
                    stayOn = prefs.audioModStayOn,
                    audioEnergyFlow = viewModel.audioEnergy,
                    isPlaying = playback.isPlaying,
                    onDismiss = { viewModel.setShowAudioModSheet(false) },
                    onSetEnabled = viewModel::setAudioModEnabled,
                    onSetStayOn = viewModel::setAudioModStayOn,
                    onApplyPreset = viewModel::applyPreset,
                    onUpdateParams = viewModel::updateAudioModParams,
                    onSaveCustomMod = viewModel::saveCustomMod,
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

            // Up Next Queue Sheet
            if (showQueueSheet) {
                QueueSheet(
                    queue = playback.queue,
                    currentIndex = playback.currentIndex,
                    isPlaying = playback.isPlaying,
                    onDismiss = { viewModel.setShowQueueSheet(false) },
                    onJumpToIndex = viewModel::jumpToQueueIndex,
                    onMoveItem = viewModel::moveQueueItem,
                    onRemoveIndex = viewModel::removeFromQueue,
                    onClearQueue = viewModel::clearQueue,
                    onSaveAsPlaylist = { name -> viewModel.createPlaylist(name, playback.queue) }
                )
            }

            // Sleep Timer Sheet
            if (showSleepTimerSheet) {
                SleepTimerSheet(
                    remainingMs = playback.sleepTimerRemainingMs,
                    endOfTrack = playback.sleepTimerEndOfTrack,
                    onDismiss = { viewModel.setShowSleepTimerSheet(false) },
                    onSelectMinutes = viewModel::startSleepTimerMinutes,
                    onSelectEndOfTrack = viewModel::startSleepTimerEndOfTrack,
                    onCancel = viewModel::cancelSleepTimer
                )
            }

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

            // First-Launch Tutorial / Onboarding (gated on preferencesLoaded so returning users never see a flash)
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

            // Animated Launch Splash Screen
            AnimatedVisibility(
                visible = showSplash,
                enter = fadeIn(tween(150)),
                exit = fadeOut(tween(360))
            ) {
                TempoSplashScreen(onFinished = { showSplash = false })
            }

            // Smooth Sun/Moon circular glow wipe on theme switch
            if (themeReveal.value < 0.999f && motion.enableSpringPhysics) {
                val p = themeReveal.value
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val maxR = kotlin.math.hypot(size.width, size.height) * 1.1f
                    val center = Offset(size.width * 0.85f, size.height * 0.08f)
                    val ringAlpha = (1f - p) * 0.42f
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                palette.primary.copy(alpha = ringAlpha * 0.35f),
                                palette.primary.copy(alpha = ringAlpha),
                                ComposeColor.Transparent
                            ),
                            center = center,
                            radius = (maxR * p).coerceAtLeast(1f)
                        ),
                        center = center,
                        radius = (maxR * p).coerceAtLeast(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun TempoBottomNavigationBar(
    selectedTab: MainTab,
    onSelectTab: (MainTab) -> Unit
) {
    val palette = LocalTempoPalette.current
    val capsuleShape = RoundedCornerShape(28.dp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Surface(
            shape = capsuleShape,
            color = palette.glassBar,
            border = BorderStroke(1.dp, palette.cardBorderBrush()),
            shadowElevation = if (palette.isLight) 10.dp else 14.dp,
            modifier = Modifier
                .fillMaxWidth()
                .clip(capsuleShape)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                MainTab.entries.forEach { tab ->
                    val selected = tab == selectedTab
                    val pillColor by animateColorAsState(
                        targetValue = if (selected) palette.primaryContainer else ComposeColor.Transparent,
                        label = "nav_pill_${tab.name}"
                    )
                    val tint by animateColorAsState(
                        targetValue = if (selected) palette.primary else palette.inkMuted,
                        label = "nav_tint_${tab.name}"
                    )

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(20.dp))
                            .background(pillColor)
                            .clickable { onSelectTab(tab) }
                            .padding(vertical = 8.dp)
                            .testTag("nav_tab_${tab.name.lowercase()}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = tab.icon(selected),
                                contentDescription = tab.label,
                                tint = tint,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = tab.label,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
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
    NavigationRail(
        containerColor = if (palette.isLiquidGlass) palette.glassBar else palette.surface,
        contentColor = palette.inkPrimary,
        modifier = Modifier
            .fillMaxHeight()
            .statusBarsPadding()
            .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        Spacer(Modifier.height(16.dp))
        MainTab.entries.forEach { tab ->
            val selected = tab == selectedTab
            NavigationRailItem(
                selected = selected,
                onClick = { onSelectTab(tab) },
                icon = { Icon(tab.icon(selected), contentDescription = tab.label) },
                label = { Text(tab.label, style = MaterialTheme.typography.labelSmall) },
                colors = NavigationRailItemDefaults.colors(
                    selectedIconColor = palette.primary,
                    selectedTextColor = palette.primary,
                    indicatorColor = palette.primaryContainer,
                    unselectedIconColor = palette.inkMuted,
                    unselectedTextColor = palette.inkMuted
                )
            )
        }
    }
}

private fun MainTab.icon(selected: Boolean): ImageVector = when (this) {
    MainTab.MUSIC -> if (selected) Icons.Rounded.LibraryMusic else Icons.Outlined.LibraryMusic
    MainTab.VIDEOS -> if (selected) Icons.Rounded.VideoLibrary else Icons.Outlined.VideoLibrary
    MainTab.PLAYLISTS -> if (selected) Icons.Rounded.QueueMusic else Icons.Outlined.QueueMusic
    MainTab.SETTINGS -> if (selected) Icons.Rounded.Settings else Icons.Outlined.Settings
}
