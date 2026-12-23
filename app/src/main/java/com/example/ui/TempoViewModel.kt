package com.example.ui

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import coil.Coil
import com.example.data.local.AppPreferences
import com.example.data.model.Album
import com.example.data.model.AnimationIntensity
import com.example.data.model.Artist
import com.example.data.model.AudioModParams
import com.example.data.model.AudioModPreset
import com.example.data.model.BuiltInPresets
import com.example.data.model.MainTab
import com.example.data.model.MusicSubTab
import com.example.data.model.PlaylistSummary
import com.example.data.model.RepeatMode
import com.example.data.model.TempoAccentColor
import com.example.data.model.TempoThemeMode
import com.example.data.media.TrackDetailsInfo
import com.example.data.model.Track
import com.example.data.model.VideoItem
import com.example.data.repository.TempModCodec
import com.example.data.repository.TempoRepository
import com.example.intelligence.AudioContextHint
import com.example.intelligence.AudioContextIntelligence
import com.example.intelligence.HarmonicProfile
import com.example.intelligence.SmartMoodCategory
import com.example.intelligence.SmartQueueEngine
import com.example.intelligence.SmartStatsCodec
import com.example.intelligence.SmartStatsEngine
import com.example.intelligence.SmartStatsSnapshot
import com.example.intelligence.StackedTrack
import com.example.intelligence.TrackListenStats
import com.example.intelligence.TrackMetadataIntelligence
import com.example.playback.PlaybackEngineBridge
import com.example.playback.PlaybackSnapshot
import com.example.playback.TempoPlaybackService
import com.example.ui.motion.MotionConfig
import com.example.ui.motion.resolveMotionConfig
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

data class AudioModUiState(
    val params: AudioModParams = AudioModParams.Neutral,
    val activePresetId: String? = BuiltInPresets.ID_NORMAL,
    val activePresetName: String = "Normal",
    val isDirtyUnsaved: Boolean = false
)

class TempoViewModel(application: Application) : AndroidViewModel(application) {
    private val context: Context = application.applicationContext
    private val repository = TempoRepository(context)

    private var controllerFuture: ListenableFuture<MediaController>? = null

    private val _selectedTab = MutableStateFlow(MainTab.MUSIC)
    val selectedTab: StateFlow<MainTab> = _selectedTab.asStateFlow()

    private val _musicSubTab = MutableStateFlow(MusicSubTab.SONGS)
    val musicSubTab: StateFlow<MusicSubTab> = _musicSubTab.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _mediaStoreTracks = MutableStateFlow<List<Track>>(emptyList())

    private val _hasAudioPermission = MutableStateFlow(false)
    val hasAudioPermission: StateFlow<Boolean> = _hasAudioPermission.asStateFlow()

    private val _nowPlayingExpanded = MutableStateFlow(false)
    val nowPlayingExpanded: StateFlow<Boolean> = _nowPlayingExpanded.asStateFlow()

    private val _showAudioModSheet = MutableStateFlow(false)
    val showAudioModSheet: StateFlow<Boolean> = _showAudioModSheet.asStateFlow()

    private val _showQueueSheet = MutableStateFlow(false)
    val showQueueSheet: StateFlow<Boolean> = _showQueueSheet.asStateFlow()

    private val _showSleepTimerSheet = MutableStateFlow(false)
    val showSleepTimerSheet: StateFlow<Boolean> = _showSleepTimerSheet.asStateFlow()

    private val _activeVideo = MutableStateFlow<VideoItem?>(null)
    val activeVideo: StateFlow<VideoItem?> = _activeVideo.asStateFlow()

    private val _audioModState = MutableStateFlow(AudioModUiState())
    val audioModState: StateFlow<AudioModUiState> = _audioModState.asStateFlow()

    private val _cacheSizeBytes = MutableStateFlow(0L)
    val cacheSizeBytes: StateFlow<Long> = _cacheSizeBytes.asStateFlow()

    private val _preferencesLoaded = MutableStateFlow(false)
    val preferencesLoaded: StateFlow<Boolean> = _preferencesLoaded.asStateFlow()

    private val _showTutorialOverlay = MutableStateFlow(false)
    val showTutorialOverlay: StateFlow<Boolean> = _showTutorialOverlay.asStateFlow()

    private val _selectedMoodFilter = MutableStateFlow(SmartMoodCategory.ALL)
    val selectedMoodFilter: StateFlow<SmartMoodCategory> = _selectedMoodFilter.asStateFlow()

    private val _smartStats = MutableStateFlow(SmartStatsSnapshot())
    val smartStats: StateFlow<SmartStatsSnapshot> = _smartStats.asStateFlow()

    private val _scannerStatusText = MutableStateFlow("")
    val scannerStatusText: StateFlow<String> = _scannerStatusText.asStateFlow()

    private val _audioContextHint = MutableStateFlow(
        AudioContextHint("Speaker", false, false, null, null)
    )
    val audioContextHint: StateFlow<AudioContextHint> = _audioContextHint.asStateFlow()

    private val uriToContentHash = ConcurrentHashMap<String, String>()
    private var backgroundScanJob: Job? = null
    private val recentArtistsPlayed = ArrayDeque<String>()

    private val _toastMessage = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val toastMessage: SharedFlow<String> = _toastMessage.asSharedFlow()

    val playback: StateFlow<PlaybackSnapshot> = PlaybackEngineBridge.state

    val preferences: StateFlow<AppPreferences> = repository.preferences.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = AppPreferences()
    )

    val customAudioMods: StateFlow<List<AudioModPreset>> = repository.customAudioMods.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val playlists: StateFlow<List<PlaylistSummary>> = repository.playlists.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val videos: StateFlow<List<VideoItem>> = repository.videos.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val allTracks: StateFlow<List<Track>> = combine(
        _mediaStoreTracks,
        repository.importedAudioTracks,
        repository.favorites
    ) { scanned, imported, favs ->
        val seenUris = HashSet<String>()
        val merged = mutableListOf<Track>()
        for (t in repository.builtInTestTracks()) {
            if (seenUris.add(t.uri)) merged.add(t.copy(isFavorite = t.uri in favs))
        }
        for (t in scanned) {
            if (seenUris.add(t.uri)) merged.add(t.copy(isFavorite = t.uri in favs))
        }
        for (t in imported) {
            if (seenUris.add(t.uri)) merged.add(t.copy(isFavorite = t.uri in favs))
        }
        merged.sortedBy { it.title.lowercase() }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /**
     * Fuzzy-cleaned, quality-stacked, remix-grouped, mood-classified library.
     */
    val stackedLibrary: StateFlow<List<StackedTrack>> = allTracks
        .combine(_searchQuery) { raw, _ ->
            TrackMetadataIntelligence.organizeLibrary(raw)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val filteredStackedTracks: StateFlow<List<StackedTrack>> = combine(
        stackedLibrary,
        _searchQuery,
        _selectedMoodFilter
    ) { stacked, query, mood ->
        val q = query.trim().lowercase()
        stacked.filter { item ->
            val moodMatch = if (mood == SmartMoodCategory.ALL) true else item.mood == mood
            val queryMatch = q.isEmpty() ||
                item.primary.title.lowercase().contains(q) ||
                item.primary.artist.lowercase().contains(q) ||
                item.primary.album.lowercase().contains(q) ||
                item.relatedRemixes.any { it.title.lowercase().contains(q) }
            moodMatch && queryMatch
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val filteredTracks: StateFlow<List<Track>> = filteredStackedTracks
        .combine(_smartStats) { stacked, _ -> stacked.map { it.primary } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /**
     * #1 Most Played track for the homepage hero card.
     */
    val mostPlayedEntry: StateFlow<Pair<Track, TrackListenStats>?> = combine(
        stackedLibrary,
        _smartStats
    ) { stacked, stats ->
        val tracks = stacked.map { it.primary }
        SmartStatsEngine.mostPlayedTrack(tracks, stats, ::hashForTrack)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /**
     * Surface-Area Decay ("Forgotten Gems" shelf).
     */
    val forgottenGems: StateFlow<List<Track>> = combine(
        stackedLibrary,
        _smartStats
    ) { stacked, stats ->
        val tracks = stacked.map { it.primary }
        SmartStatsEngine.forgottenGems(tracks, stats, ::hashForTrack)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val albums: StateFlow<List<Album>> = filteredTracks.combine(_searchQuery) { tracks, _ ->
        tracks.groupBy { "${it.album}__${it.artist}" }.map { (key, list) ->
            Album(
                key = key,
                title = list.first().album,
                artist = list.first().artist,
                albumArtUri = list.firstOrNull { it.albumArtUri != null }?.albumArtUri,
                tracks = list
            )
        }.sortedBy { it.title.lowercase() }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val artists: StateFlow<List<Artist>> = filteredTracks.combine(_searchQuery) { tracks, _ ->
        tracks.groupBy { it.artist }.map { (name, list) ->
            Artist(
                name = name,
                albumArtUri = list.firstOrNull { it.albumArtUri != null }?.albumArtUri,
                tracks = list
            )
        }.sortedBy { it.name.lowercase() }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        bindPlaybackService()
        restoreInitialPreferences()
        initSmartIntelligence()
        refreshCacheSize()
    }

    private fun bindPlaybackService() {
        val token = SessionToken(context, ComponentName(context, TempoPlaybackService::class.java))
        controllerFuture = MediaController.Builder(context, token).buildAsync().also { future ->
            future.addListener({
                // Service is now running and bound; push initial prefs cleanly
                viewModelScope.launch {
                    val prefs = repository.preferencesRepository.current()
                    PlaybackEngineBridge.setCrossfadeSeconds(prefs.crossfadeSeconds)
                    PlaybackEngineBridge.setShuffleEnabled(prefs.shuffleEnabled)
                    PlaybackEngineBridge.setRepeatMode(prefs.repeatMode)
                    PlaybackEngineBridge.applyAudioMod(_audioModState.value.params)
                }
            }, MoreExecutors.directExecutor())
        }
    }

    private fun restoreInitialPreferences() {
        viewModelScope.launch {
            val prefs = repository.preferencesRepository.current()
            _preferencesLoaded.value = true
            val savedMod = repository.resolveSavedModOnStartup()
            if (savedMod != null) {
                val applied = savedMod.params.copy(
                    tapeMode = true,
                    peakLimiterEnabled = prefs.peakLimiterEnabled
                )
                _audioModState.value = AudioModUiState(
                    params = applied,
                    activePresetId = savedMod.id,
                    activePresetName = savedMod.name,
                    isDirtyUnsaved = false
                )
                PlaybackEngineBridge.applyAudioMod(applied)
            } else {
                // Start cleanly untouched when last session was unsaved or Stay On was off
                _audioModState.value = AudioModUiState(
                    params = AudioModParams(
                        enabled = false,
                        tapeMode = true,
                        peakLimiterEnabled = prefs.peakLimiterEnabled
                    ),
                    activePresetId = BuiltInPresets.ID_NORMAL,
                    activePresetName = "Normal",
                    isDirtyUnsaved = false
                )
            }
        }
    }

    fun currentMotionConfig(prefs: AppPreferences): MotionConfig {
        val sysScale = try {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        } catch (_: Exception) {
            1f
        }
        return resolveMotionConfig(
            performanceModeEnabled = prefs.performanceModeEnabled,
            requestedIntensity = prefs.animationIntensity,
            ambientGlowEnabled = prefs.ambientGlowEnabled,
            liveVisualizerEnabled = prefs.liveVisualizerEnabled,
            hapticsEnabled = prefs.hapticsEnabled,
            systemAnimatorScale = sysScale
        )
    }

    private fun initSmartIntelligence() {
        // Restore persisted content-hash stats, Vibe Graph & audio analysis cache
        viewModelScope.launch {
            val savedJson = repository.preferencesRepository.smartStatsJson.first()
            _smartStats.value = SmartStatsCodec.decode(savedJson)
        }

        // Keep PlaybackEngineBridge flags synced with DataStore prefs
        viewModelScope.launch {
            preferences.collect { p ->
                PlaybackEngineBridge.loudnessNormalizationEnabled = p.loudnessNormalizationEnabled
                PlaybackEngineBridge.smartCrossfadeEnabled = p.smartCrossfadeEnabled
                PlaybackEngineBridge.refreshActiveVolume()
            }
        }

        // Wire real-time per-track normalization gain & tail-silence checks into playback
        PlaybackEngineBridge.trackNormalizationGainProvider = { uri ->
            val track = allTracks.value.firstOrNull { it.uri == uri }
            val hash = track?.let(::hashForTrack)
            val analysis = hash?.let { _smartStats.value.analysisByHash[it] }
            if (analysis != null) AudioContextIntelligence.dbToLinearGain(analysis.gainDbOffset) else 1f
        }
        PlaybackEngineBridge.trackTailQuietProvider = { uri ->
            val track = allTracks.value.firstOrNull { it.uri == uri }
            val hash = track?.let(::hashForTrack)
            hash?.let { _smartStats.value.analysisByHash[it]?.tailIsQuiet } ?: false
        }
        PlaybackEngineBridge.onTrackListenOutcome = { uri, listenedMs, durationMs, isManualSkip ->
            recordListenOutcomeForUri(uri, listenedMs, durationMs, isManualSkip)
        }
        PlaybackEngineBridge.onTrackTransition = { fromUri, toUri ->
            recordVibeEdgeForUris(fromUri, toUri)
        }

        // Refresh audio output context hint when track changes
        viewModelScope.launch {
            playback.collect { snap ->
                val track = snap.currentTrack
                if (track != null) {
                    val mood = TrackMetadataIntelligence.classifyMood(track)
                    _audioContextHint.value = AudioContextIntelligence.inspectAudioContext(context, mood)
                    if (recentArtistsPlayed.lastOrNull() != track.artist) {
                        recentArtistsPlayed.addLast(track.artist)
                        while (recentArtistsPlayed.size > 6) recentArtistsPlayed.removeFirst()
                    }
                } else {
                    _audioContextHint.value = AudioContextIntelligence.inspectAudioContext(context, null)
                }
            }
        }

        // Launch battery-paced background content-hash & audio analysis scanner
        viewModelScope.launch {
            stackedLibrary.collect { library ->
                scheduleBatteryPacedScan(library)
            }
        }
    }

    private fun scheduleBatteryPacedScan(library: List<StackedTrack>) {
        if (library.isEmpty()) {
            _scannerStatusText.value = "Waiting for local music"
            return
        }
        backgroundScanJob?.cancel()
        backgroundScanJob = viewModelScope.launch(Dispatchers.IO) {
            var analyzedCount = 0
            for (item in library) {
                val track = item.primary
                val cachedHash = uriToContentHash[track.uri]
                if (cachedHash != null && _smartStats.value.analysisByHash.containsKey(cachedHash)) {
                    analyzedCount++
                    continue
                }
                val isSmallBuiltin = track.id.startsWith("builtin_test_")
                if (!isSmallBuiltin && !AudioContextIntelligence.canRunHeavyBackgroundScan(context)) {
                    _scannerStatusText.value = AudioContextIntelligence.scannerStatusLabel(context, analyzedCount, library.size)
                    return@launch
                }
                val (hash, entry) = AudioContextIntelligence.analyzeTrackLightweight(context, track, item.mood)
                uriToContentHash[track.uri] = hash
                val nextSnapshot = _smartStats.value.let { snap ->
                    snap.copy(
                        analysisByHash = snap.analysisByHash.toMutableMap().apply { put(hash, entry) }
                    )
                }
                _smartStats.value = nextSnapshot
                analyzedCount++
                _scannerStatusText.value = AudioContextIntelligence.scannerStatusLabel(context, analyzedCount, library.size)
                repository.preferencesRepository.saveSmartStatsJson(SmartStatsCodec.encode(nextSnapshot))
                delay(180L)
            }
            _scannerStatusText.value = AudioContextIntelligence.scannerStatusLabel(context, analyzedCount, library.size)
        }
    }

    fun hashForTrack(track: Track): String {
        return uriToContentHash[track.uri] ?: SmartStatsEngine.fallbackContentHash(track)
    }

    private fun recordListenOutcomeForUri(uri: String, listenedMs: Long, durationMs: Long, isManualSkip: Boolean) {
        val track = allTracks.value.firstOrNull { it.uri == uri } ?: return
        if (durationMs <= 0L) return
        val ratio = (listenedMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        val hash = hashForTrack(track)
        val updated = SmartStatsEngine.recordListenOutcome(
            snapshot = _smartStats.value,
            contentHash = hash,
            listenRatio = ratio,
            manualOutroSkip = isManualSkip
        )
        _smartStats.value = updated
        viewModelScope.launch(Dispatchers.IO) {
            repository.preferencesRepository.saveSmartStatsJson(SmartStatsCodec.encode(updated))
        }
    }

    private fun recordVibeEdgeForUris(fromUri: String, toUri: String) {
        val fromTrack = allTracks.value.firstOrNull { it.uri == fromUri } ?: return
        val toTrack = allTracks.value.firstOrNull { it.uri == toUri } ?: return
        val updated = SmartStatsEngine.recordVibeTransition(
            snapshot = _smartStats.value,
            fromHash = hashForTrack(fromTrack),
            toHash = hashForTrack(toTrack)
        )
        _smartStats.value = updated
        viewModelScope.launch(Dispatchers.IO) {
            repository.preferencesRepository.saveSmartStatsJson(SmartStatsCodec.encode(updated))
        }
    }

    fun selectMoodFilter(mood: SmartMoodCategory) {
        _selectedMoodFilter.value = mood
    }

    fun startVibeRadio(seed: Track) {
        val snapshot = _smartStats.value
        val pool = stackedLibrary.value.map { it.primary }
        val moodMap = stackedLibrary.value.associate { hashForTrack(it.primary) to it.mood }
        val profileMap = snapshot.analysisByHash.mapValues { (_, a) -> HarmonicProfile(a.bpm, a.camelotKey) }
        val radioQueue = SmartQueueEngine.buildVibeRadioQueue(
            seed = seed,
            pool = pool,
            vibeEdges = snapshot.vibeEdges,
            moodByHash = moodMap,
            profiles = profileMap,
            hashFor = ::hashForTrack
        )
        playTrackList(radioQueue, 0)
        emitToast("Started offline radio from \"${seed.title}\"")
    }

    fun playWithTrueShuffle(tracks: List<Track>, startWith: Track? = null) {
        if (tracks.isEmpty()) return
        val queue = if (preferences.value.trueShuffleEnabled) {
            SmartQueueEngine.trueShuffle(
                tracks = tracks,
                startWith = startWith,
                recentArtists = recentArtistsPlayed.toList(),
                artistCooldown = 2
            )
        } else {
            tracks.shuffled()
        }
        playTrackList(queue, 0)
        emitToast(if (preferences.value.trueShuffleEnabled) "True Shuffle started" else "Shuffle started")
    }

    fun playDjFlow(tracks: List<Track>, seed: Track? = null) {
        if (tracks.isEmpty()) return
        val start = seed ?: playback.value.currentTrack ?: tracks.first()
        val profiles = _smartStats.value.analysisByHash.mapValues { (_, a) -> HarmonicProfile(a.bpm, a.camelotKey) }
        val flowQueue = SmartQueueEngine.buildDjFlowQueue(start, tracks, profiles, ::hashForTrack)
        playTrackList(flowQueue, 0)
        emitToast("DJ Flow active • Harmonic BPM mix")
    }

    // Navigation & Sheets
    fun selectTab(tab: MainTab) { _selectedTab.value = tab }
    fun selectMusicSubTab(subTab: MusicSubTab) { _musicSubTab.value = subTab }
    fun updateSearchQuery(query: String) { _searchQuery.value = query }
    fun setNowPlayingExpanded(expanded: Boolean) { _nowPlayingExpanded.value = expanded }
    fun setShowAudioModSheet(show: Boolean) {
        if (show && playback.value.isVideoMode) {
            emitToast("Audio Mod is only available for music.")
            return
        }
        _showAudioModSheet.value = show
    }
    fun setShowQueueSheet(show: Boolean) { _showQueueSheet.value = show }
    fun setShowSleepTimerSheet(show: Boolean) { _showSleepTimerSheet.value = show }

    // Permissions & Scanning
    fun onAudioPermissionResult(granted: Boolean) {
        _hasAudioPermission.value = granted
        if (granted) rescanDeviceMusic()
    }

    fun rescanDeviceMusic() {
        viewModelScope.launch {
            _isScanning.value = true
            val found = repository.scanDeviceAudio()
            _mediaStoreTracks.value = found
            _isScanning.value = false
            emitToast(
                if (found.isEmpty()) "No local music files found yet."
                else "Found ${found.size} local ${if (found.size == 1) "song" else "songs"}."
            )
        }
    }

    fun importAudioFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _isScanning.value = true
            val count = repository.importAudioUris(uris)
            _isScanning.value = false
            emitToast("Added $count audio ${if (count == 1) "file" else "files"}.")
        }
    }

    fun importAudioFolder(treeUri: Uri) {
        viewModelScope.launch {
            _isScanning.value = true
            val count = repository.importAudioFolder(treeUri)
            _isScanning.value = false
            emitToast(
                if (count == 0) "No supported audio files found in that folder."
                else "Imported $count ${if (count == 1) "track" else "tracks"}."
            )
        }
    }

    fun importVideos(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val count = repository.importVideoUris(uris)
            emitToast("Added $count ${if (count == 1) "video" else "videos"}.")
        }
    }

    fun deleteVideo(videoId: String) {
        viewModelScope.launch {
            repository.deleteVideo(videoId)
            emitToast("Video removed from library.")
        }
    }

    fun deleteTrack(track: Track) {
        viewModelScope.launch {
            if (track.id.startsWith("builtin_test_")) {
                emitToast("Built-in test track can't be deleted.")
                return@launch
            }
            if (track.isImportedSaf) {
                repository.removeImportedAudio(track.uri)
                emitToast("Removed \"${track.title}\" from library.")
            } else {
                // Remove from current session index cleanly without forcing dangerous system delete dialogs
                _mediaStoreTracks.value = _mediaStoreTracks.value.filterNot { it.uri == track.uri }
                emitToast("Hidden \"${track.title}\" from Tempo. Rescan anytime to restore.")
            }
        }
    }

    suspend fun loadTrackDetails(track: Track): TrackDetailsInfo {
        return repository.getTrackDetails(track)
    }

    suspend fun prepareShareUri(track: Track): Uri? {
        return repository.prepareShareableUri(track)
    }

    // Playback Controls
    fun playTrackList(tracks: List<Track>, startIndex: Int) {
        if (tracks.isEmpty()) return
        _activeVideo.value = null
        PlaybackEngineBridge.playTracks(tracks, startIndex, autoPlay = true)
        viewModelScope.launch {
            val t = tracks.getOrNull(startIndex)
            repository.preferencesRepository.saveLastPlayback(t?.uri, 0L)
        }
    }

    fun playVideo(video: VideoItem) {
        _nowPlayingExpanded.value = false
        _showAudioModSheet.value = false
        _activeVideo.value = video
        PlaybackEngineBridge.playVideo(video, resumeFromLast = true)
    }

    fun closeVideoPlayer() {
        PlaybackEngineBridge.exitVideoMode { videoId, pos ->
            viewModelScope.launch { repository.updateVideoPosition(videoId, pos) }
        }
        _activeVideo.value = null
    }

    fun togglePlayPause() = PlaybackEngineBridge.togglePlayPause()
    fun seekTo(ms: Long) = PlaybackEngineBridge.seekTo(ms)
    fun seekRelative(deltaMs: Long) = PlaybackEngineBridge.seekRelative(deltaMs)
    fun skipNext() = PlaybackEngineBridge.skipNext()
    fun skipPrevious() = PlaybackEngineBridge.skipPrevious()
    fun jumpToQueueIndex(index: Int) = PlaybackEngineBridge.jumpToQueueIndex(index)
    fun removeFromQueue(index: Int) = PlaybackEngineBridge.removeFromQueue(index)
    fun moveQueueItem(from: Int, to: Int) = PlaybackEngineBridge.moveQueueItem(from, to)
    fun clearQueue() = PlaybackEngineBridge.clearQueue()
    fun enqueueNext(track: Track) {
        PlaybackEngineBridge.enqueueNext(track)
        emitToast("Queued \"${track.title}\" next.")
    }

    fun toggleShuffle() {
        val next = !playback.value.shuffleEnabled
        PlaybackEngineBridge.setShuffleEnabled(next)
        viewModelScope.launch { repository.preferencesRepository.setShuffle(next) }
    }

    fun cycleRepeatMode() {
        val next = when (playback.value.repeatMode) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
        PlaybackEngineBridge.setRepeatMode(next)
        viewModelScope.launch { repository.preferencesRepository.setRepeatMode(next) }
    }

    fun setVideoSpeed(speed: Float) = PlaybackEngineBridge.setVideoSpeed(speed)

    fun startSleepTimerMinutes(minutes: Int) {
        PlaybackEngineBridge.startSleepTimerMinutes(minutes)
        emitToast("Sleep timer set for $minutes min.")
    }

    fun startSleepTimerEndOfTrack() {
        PlaybackEngineBridge.startSleepTimerEndOfTrack()
        emitToast("Will pause after this track.")
    }

    fun cancelSleepTimer() {
        PlaybackEngineBridge.cancelSleepTimer()
        emitToast("Sleep timer cleared.")
    }

    // Favorites & Playlists
    fun toggleFavorite(track: Track) {
        viewModelScope.launch {
            repository.toggleFavorite(track.uri, track.isFavorite)
        }
    }

    fun createPlaylist(name: String, tracks: List<Track> = emptyList()) {
        viewModelScope.launch {
            repository.createPlaylist(
                name = name,
                initialTrackUris = tracks.map { it.uri },
                coverArtUri = tracks.firstOrNull { it.albumArtUri != null }?.albumArtUri
            )
            emitToast("Created playlist \"$name\".")
        }
    }

    fun renamePlaylist(id: Long, newName: String) {
        viewModelScope.launch { repository.renamePlaylist(id, newName) }
    }

    fun deletePlaylist(id: Long) {
        viewModelScope.launch {
            repository.deletePlaylist(id)
            emitToast("Playlist deleted.")
        }
    }

    fun addTrackToPlaylist(playlistId: Long, track: Track) {
        viewModelScope.launch {
            repository.addTrackToPlaylist(playlistId, track.uri, track.albumArtUri)
            emitToast("Added to playlist.")
        }
    }

    fun removeTrackFromPlaylist(playlistId: Long, trackUri: String) {
        viewModelScope.launch { repository.removeTrackFromPlaylist(playlistId, trackUri) }
    }

    // Audio Mod Studio
    fun setAudioModEnabled(enabled: Boolean) {
        val updated = _audioModState.value.params.copy(enabled = enabled)
        _audioModState.value = _audioModState.value.copy(params = updated)
        PlaybackEngineBridge.applyAudioMod(updated)
        if (!enabled) {
            viewModelScope.launch { repository.preferencesRepository.setActiveSavedModId(null) }
        }
    }

    fun applyPreset(preset: AudioModPreset) {
        val limiter = preferences.value.peakLimiterEnabled
        val params = preset.params.copy(peakLimiterEnabled = limiter)
        _audioModState.value = AudioModUiState(
            params = params,
            activePresetId = preset.id,
            activePresetName = preset.name,
            isDirtyUnsaved = false
        )
        PlaybackEngineBridge.applyAudioMod(params)
        viewModelScope.launch {
            if (preferences.value.audioModStayOn && preset.id != BuiltInPresets.ID_NORMAL) {
                repository.preferencesRepository.setActiveSavedModId(preset.id)
            } else {
                repository.preferencesRepository.setActiveSavedModId(null)
            }
        }
    }

    fun updateAudioModParams(transform: (AudioModParams) -> AudioModParams) {
        val next = transform(_audioModState.value.params)
        // Check if tweak matches any built-in or saved preset exactly
        val matchedBuiltIn = BuiltInPresets.all.firstOrNull { it.params.matchesTuning(next) }
        val matchedCustom = if (matchedBuiltIn == null) {
            customAudioMods.value.firstOrNull { it.params.matchesTuning(next) }
        } else null
        val match = matchedBuiltIn ?: matchedCustom

        _audioModState.value = AudioModUiState(
            params = next,
            activePresetId = match?.id,
            activePresetName = match?.name ?: "Custom (unsaved)",
            isDirtyUnsaved = match == null
        )
        PlaybackEngineBridge.applyAudioMod(next)

        // Strict desktop rule: unsaved tweaks stay active this session ONLY and never persist across restart
        viewModelScope.launch {
            if (match != null && preferences.value.audioModStayOn && match.id != BuiltInPresets.ID_NORMAL) {
                repository.preferencesRepository.setActiveSavedModId(match.id)
            } else {
                repository.preferencesRepository.setActiveSavedModId(null)
            }
        }
    }

    fun saveCustomMod(name: String) {
        viewModelScope.launch {
            val result = repository.saveCustomMod(name, _audioModState.value.params)
            result.onSuccess { id ->
                _audioModState.value = _audioModState.value.copy(
                    activePresetId = id,
                    activePresetName = name.trim(),
                    isDirtyUnsaved = false
                )
                if (preferences.value.audioModStayOn) {
                    repository.preferencesRepository.setActiveSavedModId(id)
                }
                emitToast("Saved mod \"${name.trim()}\".")
            }.onFailure { err ->
                emitToast(err.message ?: "Could not save custom mod.")
            }
        }
    }

    fun deleteCustomMod(preset: AudioModPreset) {
        viewModelScope.launch {
            repository.deleteCustomMod(preset.id)
            if (_audioModState.value.activePresetId == preset.id) {
                resetAudioMod()
            }
            emitToast("Deleted \"${preset.name}\".")
        }
    }

    fun exportTempModJson(preset: AudioModPreset): String {
        return TempModCodec.encode(preset.name, preset.params)
    }

    fun exportCurrentTempModJson(): String {
        val st = _audioModState.value
        val name = st.activePresetName.removeSuffix(" (unsaved)").ifBlank { "My Tempo Mod" }
        return TempModCodec.encode(name, st.params)
    }

    fun importTempModFromUri(uri: Uri) {
        viewModelScope.launch {
            val raw = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                }.getOrNull()
            }
            if (raw.isNullOrBlank()) {
                emitToast("Could not read selected .tempmod file.")
                return@launch
            }
            repository.importTempModJson(raw)
                .onSuccess { emitToast("Imported custom .tempmod preset.") }
                .onFailure { emitToast(it.message ?: "Invalid .tempmod file.") }
        }
    }

    fun resetAudioMod() {
        applyPreset(BuiltInPresets.all.first())
    }

    // Settings Controls
    fun setThemeMode(mode: TempoThemeMode) {
        viewModelScope.launch {
            repository.preferencesRepository.setThemeMode(mode)
            emitToast("${mode.label} theme applied")
        }
    }

    fun setAccentColor(color: TempoAccentColor) {
        viewModelScope.launch {
            repository.preferencesRepository.setAccentColor(color)
        }
    }

    fun completeOnboarding() {
        _showTutorialOverlay.value = false
        viewModelScope.launch {
            repository.preferencesRepository.setHasCompletedOnboarding(true)
        }
    }

    fun replayTutorial() {
        _showTutorialOverlay.value = true
    }

    fun setPerformanceMode(enabled: Boolean) {
        viewModelScope.launch {
            repository.preferencesRepository.setPerformanceMode(enabled)
            emitToast(if (enabled) "Performance Mode on" else "Fluid animations restored")
        }
    }

    fun setAnimationIntensity(intensity: AnimationIntensity) {
        viewModelScope.launch { repository.preferencesRepository.setAnimationIntensity(intensity) }
    }

    fun setAmbientGlow(enabled: Boolean) {
        viewModelScope.launch { repository.preferencesRepository.setAmbientGlow(enabled) }
    }

    fun setLiveVisualizer(enabled: Boolean) {
        viewModelScope.launch { repository.preferencesRepository.setLiveVisualizer(enabled) }
    }

    fun setHaptics(enabled: Boolean) {
        viewModelScope.launch { repository.preferencesRepository.setHaptics(enabled) }
    }

    fun setGapless(enabled: Boolean) {
        viewModelScope.launch {
            repository.preferencesRepository.setGapless(enabled)
            if (enabled) {
                repository.preferencesRepository.setCrossfadeSeconds(0)
                PlaybackEngineBridge.setCrossfadeSeconds(0)
            }
        }
    }

    fun setCrossfadeSeconds(seconds: Int) {
        val clamped = seconds.coerceIn(0, 12)
        PlaybackEngineBridge.setCrossfadeSeconds(clamped)
        viewModelScope.launch {
            repository.preferencesRepository.setCrossfadeSeconds(clamped)
            if (clamped > 0) repository.preferencesRepository.setGapless(false)
        }
    }

    fun setPeakLimiter(enabled: Boolean) {
        viewModelScope.launch {
            repository.preferencesRepository.setPeakLimiter(enabled)
            val updated = _audioModState.value.params.copy(peakLimiterEnabled = enabled)
            _audioModState.value = _audioModState.value.copy(params = updated)
            PlaybackEngineBridge.applyAudioMod(updated)
        }
    }

    fun setResumeLastPosition(enabled: Boolean) {
        viewModelScope.launch { repository.preferencesRepository.setResumeLastPosition(enabled) }
    }

    fun setAudioModStayOn(enabled: Boolean) {
        viewModelScope.launch {
            repository.preferencesRepository.setAudioModStayOn(enabled)
            if (enabled && !_audioModState.value.isDirtyUnsaved) {
                val id = _audioModState.value.activePresetId
                if (id != null && id != BuiltInPresets.ID_NORMAL) {
                    repository.preferencesRepository.setActiveSavedModId(id)
                }
            }
        }
    }

    fun setDefaultTapeMode(tapeMode: Boolean) {
        viewModelScope.launch {
            repository.preferencesRepository.setDefaultTapeMode(tapeMode)
            updateAudioModParams { it.copy(tapeMode = tapeMode) }
        }
    }

    fun setLoudnessNormalization(enabled: Boolean) {
        PlaybackEngineBridge.loudnessNormalizationEnabled = enabled
        PlaybackEngineBridge.refreshActiveVolume()
        viewModelScope.launch { repository.preferencesRepository.setLoudnessNormalization(enabled) }
    }

    fun setContextAwareAudioMod(enabled: Boolean) {
        viewModelScope.launch { repository.preferencesRepository.setContextAwareAudioMod(enabled) }
    }

    fun setSmartCrossfade(enabled: Boolean) {
        PlaybackEngineBridge.smartCrossfadeEnabled = enabled
        viewModelScope.launch { repository.preferencesRepository.setSmartCrossfade(enabled) }
    }

    fun setTrueShuffle(enabled: Boolean) {
        viewModelScope.launch { repository.preferencesRepository.setTrueShuffle(enabled) }
    }

    fun setDjFlow(enabled: Boolean) {
        viewModelScope.launch {
            repository.preferencesRepository.setDjFlow(enabled)
            if (enabled && filteredTracks.value.size > 1) {
                playDjFlow(filteredTracks.value)
            }
        }
    }

    fun clearCache() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching { Coil.imageLoader(context).diskCache?.clear() }
                runCatching { Coil.imageLoader(context).memoryCache?.clear() }
                runCatching { context.cacheDir.deleteRecursively() }
            }
            refreshCacheSize()
            emitToast("Cache cleared.")
        }
    }

    fun refreshCacheSize() {
        viewModelScope.launch {
            val bytes = withContext(Dispatchers.IO) { dirSize(context.cacheDir) }
            _cacheSizeBytes.value = bytes
        }
    }

    private fun dirSize(dir: File?): Long {
        if (dir == null || !dir.exists()) return 0L
        if (dir.isFile) return dir.length()
        return dir.listFiles()?.sumOf { dirSize(it) } ?: 0L
    }

    private fun emitToast(msg: String) {
        _toastMessage.tryEmit(msg)
    }

    override fun onCleared() {
        backgroundScanJob?.cancel()
        PlaybackEngineBridge.trackNormalizationGainProvider = null
        PlaybackEngineBridge.trackTailQuietProvider = null
        PlaybackEngineBridge.onTrackListenOutcome = null
        PlaybackEngineBridge.onTrackTransition = null
        controllerFuture?.let { MediaController.releaseFuture(it) }
        super.onCleared()
    }
}
