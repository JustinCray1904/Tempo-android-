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
import com.example.data.media.AudioImportReport
import com.example.data.media.TrackDetailsInfo
import com.example.data.model.Track
import com.example.data.model.VideoItem
import com.example.data.repository.TempModCodec
import com.example.data.repository.TempModParseResult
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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

data class AudioModUiState(
    val params: AudioModParams = AudioModParams.Neutral,
    val activePresetId: String? = BuiltInPresets.ID_NORMAL,
    val activePresetName: String = "Normal",
    val isDirtyUnsaved: Boolean = false
)

data class PendingModOverwrite(
    val name: String,
    val rawJson: String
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

    private val _hasVideoPermission = MutableStateFlow(false)
    val hasVideoPermission: StateFlow<Boolean> = _hasVideoPermission.asStateFlow()

    private val _partialVideoPermission = MutableStateFlow(false)
    val partialVideoPermission: StateFlow<Boolean> = _partialVideoPermission.asStateFlow()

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

    private val _dismissedContextPresetId = MutableStateFlow<String?>(null)
    val dismissedContextPresetId: StateFlow<String?> = _dismissedContextPresetId.asStateFlow()

    private val _pendingImportOverwrite = MutableStateFlow<PendingModOverwrite?>(null)
    val pendingImportOverwrite: StateFlow<PendingModOverwrite?> = _pendingImportOverwrite.asStateFlow()

    private val smartStatsMutex = Mutex()
    private val uriToContentHash = ConcurrentHashMap<String, String>()
    private var backgroundScanJob: Job? = null
    private var lastScannedLibrarySignature: Int = 0
    private var lastPlaybackRestored = false
    private val recentArtistsPlayed = ArrayDeque<String>()

    private val _toastMessage = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val toastMessage: SharedFlow<String> = _toastMessage.asSharedFlow()

    val playback: StateFlow<PlaybackSnapshot> = PlaybackEngineBridge.state
    val positionMs: StateFlow<Long> = PlaybackEngineBridge.positionMs
    val audioEnergy: StateFlow<Float> = PlaybackEngineBridge.audioEnergy
    val crossfadeProgress: StateFlow<Float> = PlaybackEngineBridge.crossfadeProgress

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

    /**
     * Raw merged track list WITHOUT favorites so toggling ❤️ never triggers O(N) organizeLibrary().
     */
    private val rawMergedTracks: StateFlow<List<Track>> = combine(
        _mediaStoreTracks,
        repository.importedAudioTracks
    ) { scanned, imported ->
        val seenUris = HashSet<String>()
        val merged = ArrayList<Track>(scanned.size + imported.size)
        for (t in scanned) {
            if (seenUris.add(t.uri)) merged.add(t)
        }
        for (t in imported) {
            if (seenUris.add(t.uri)) merged.add(t)
        }
        merged.sortBy { it.title.lowercase() }
        merged
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allTracks: StateFlow<List<Track>> = combine(
        rawMergedTracks,
        repository.favorites
    ) { raw, favs ->
        raw.map { t -> if (t.isFavorite == (t.uri in favs)) t else t.copy(isFavorite = t.uri in favs) }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /**
     * Organized library computed strictly off the Main Thread and independent of favorites/search.
     */
    private val organizedBaseLibrary: StateFlow<List<StackedTrack>> = rawMergedTracks
        .map { raw -> TrackMetadataIntelligence.organizeLibrary(raw) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /**
     * Favorites overlaid cleanly in O(N) on Dispatchers.Default so heart taps feel instantaneous.
     */
    val stackedLibrary: StateFlow<List<StackedTrack>> = combine(
        organizedBaseLibrary,
        repository.favorites
    ) { base, favs ->
        base.map { item ->
            val isFav = item.primary.uri in favs
            if (item.primary.isFavorite == isFav) item
            else item.copy(primary = item.primary.copy(isFavorite = isFav))
        }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val filteredStackedTracks: StateFlow<List<StackedTrack>> = combine(
        stackedLibrary,
        _searchQuery,
        _selectedMoodFilter
    ) { stacked, query, mood ->
        val q = query.trim().lowercase()
        if (q.isEmpty() && mood == SmartMoodCategory.ALL) return@combine stacked
        stacked.filter { item ->
            val moodMatch = if (mood == SmartMoodCategory.ALL) true else item.mood == mood
            val queryMatch = q.isEmpty() ||
                item.primary.title.lowercase().contains(q) ||
                item.primary.artist.lowercase().contains(q) ||
                item.primary.album.lowercase().contains(q) ||
                item.relatedRemixes.any { it.title.lowercase().contains(q) }
            moodMatch && queryMatch
        }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val filteredTracks: StateFlow<List<Track>> = filteredStackedTracks
        .map { stacked -> stacked.map { it.primary } }
        .flowOn(Dispatchers.Default)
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
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /**
     * Surface-Area Decay ("Forgotten Gems" shelf).
     */
    val forgottenGems: StateFlow<List<Track>> = combine(
        stackedLibrary,
        _smartStats
    ) { stacked, stats ->
        val tracks = stacked.map { it.primary }
        SmartStatsEngine.forgottenGems(tracks, stats, ::hashForTrack)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val albums: StateFlow<List<Album>> = filteredTracks
        .map { tracks ->
            tracks.groupBy { "${it.album}__${it.artist}" }.map { (key, list) ->
                Album(
                    key = key,
                    title = list.first().album,
                    artist = list.first().artist,
                    albumArtUri = list.firstOrNull { it.albumArtUri != null }?.albumArtUri,
                    tracks = list
                )
            }.sortedBy { it.title.lowercase() }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val artists: StateFlow<List<Artist>> = filteredTracks
        .map { tracks ->
            tracks.groupBy { it.artist }.map { (name, list) ->
                Artist(
                    name = name,
                    albumArtUri = list.firstOrNull { it.albumArtUri != null }?.albumArtUri,
                    tracks = list
                )
            }.sortedBy { it.name.lowercase() }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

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
                        tapeMode = prefs.defaultTapeMode,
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
        PlaybackEngineBridge.onSaveVideoPosition = { videoId, pos ->
            viewModelScope.launch { repository.updateVideoPosition(videoId, pos) }
        }

        // Refresh audio output context hint when track changes & persist last playback snapshot
        viewModelScope.launch {
            var lastSavedUri: String? = null
            var lastSavedAtMs = 0L
            playback.collect { snap ->
                val track = snap.currentTrack
                if (track != null) {
                    if (track.uri != lastSavedUri) {
                        val mood = TrackMetadataIntelligence.classifyMood(track)
                        val newHint = AudioContextIntelligence.inspectAudioContext(context, mood)
                        if (newHint.suggestedPresetId != _audioContextHint.value.suggestedPresetId) {
                            _dismissedContextPresetId.value = null
                        }
                        _audioContextHint.value = newHint
                        if (recentArtistsPlayed.lastOrNull() != track.artist) {
                            recentArtistsPlayed.addLast(track.artist)
                            while (recentArtistsPlayed.size > 6) recentArtistsPlayed.removeFirst()
                        }
                        lastSavedUri = track.uri
                        lastSavedAtMs = System.currentTimeMillis()
                        if (!snap.isVideoMode) {
                            repository.preferencesRepository.saveLastPlayback(track.uri, positionMs.value)
                        }
                    } else if (!snap.isVideoMode && System.currentTimeMillis() - lastSavedAtMs >= 5000L) {
                        lastSavedAtMs = System.currentTimeMillis()
                        repository.preferencesRepository.saveLastPlayback(track.uri, positionMs.value)
                    }
                } else {
                    _audioContextHint.value = AudioContextIntelligence.inspectAudioContext(context, null)
                }
            }
        }

        // Restore last played track & position (paused) once library finishes loading on cold launch
        viewModelScope.launch {
            organizedBaseLibrary.collect { library ->
                if (!lastPlaybackRestored && library.isNotEmpty() && playback.value.currentTrack == null) {
                    val prefs = repository.preferencesRepository.current()
                    val savedUri = prefs.lastTrackUri
                    if (prefs.resumeLastPosition && savedUri != null) {
                        val tracks = library.map { it.primary }
                        val idx = tracks.indexOfFirst { it.uri == savedUri }
                        if (idx >= 0) {
                            lastPlaybackRestored = true
                            PlaybackEngineBridge.playTracks(
                                tracks = tracks,
                                startIndex = idx,
                                autoPlay = false,
                                initialPositionMs = prefs.lastPositionMs.coerceAtLeast(0L)
                            )
                        }
                    } else {
                        lastPlaybackRestored = true
                    }
                }
            }
        }

        // Launch battery-paced background scan ONLY when track URI membership changes (never on ❤️ toggles!)
        viewModelScope.launch {
            organizedBaseLibrary
                .distinctUntilChanged { a, b ->
                    a.size == b.size && a.map { it.primary.uri } == b.map { it.primary.uri }
                }
                .collect { library ->
                    scheduleBatteryPacedScan(library)
                }
        }
    }

    private fun scheduleBatteryPacedScan(library: List<StackedTrack>) {
        if (library.isEmpty()) {
            _scannerStatusText.value = "Waiting for local music"
            return
        }
        val sig = library.fold(17) { acc, item -> 31 * acc + item.primary.uri.hashCode() }
        if (sig == lastScannedLibrarySignature && backgroundScanJob?.isActive == true) return
        lastScannedLibrarySignature = sig

        backgroundScanJob?.cancel()
        backgroundScanJob = viewModelScope.launch(Dispatchers.IO) {
            var analyzedCount = 0
            val pending = HashMap<String, com.example.intelligence.AudioAnalysisEntry>()
            val existingAnalysis = _smartStats.value.analysisByHash

            for (item in library) {
                val track = item.primary
                val cachedHash = uriToContentHash[track.uri]
                if (cachedHash != null && (existingAnalysis.containsKey(cachedHash) || pending.containsKey(cachedHash))) {
                    analyzedCount++
                    continue
                }
                if (!AudioContextIntelligence.canRunHeavyBackgroundScan(context)) {
                    _scannerStatusText.value = AudioContextIntelligence.scannerStatusLabel(context, analyzedCount, library.size)
                    break
                }
                val (hash, entry) = AudioContextIntelligence.analyzeTrackLightweight(context, track, item.mood)
                uriToContentHash[track.uri] = hash
                pending[hash] = entry
                analyzedCount++

                // Batch-commit every 20 tracks so we never spam DataStore or trigger 483 recompositions
                if (pending.size >= 20) {
                    val batch = HashMap(pending)
                    pending.clear()
                    mutateSmartStats { snap ->
                        snap.copy(analysisByHash = snap.analysisByHash + batch)
                    }
                    _scannerStatusText.value = AudioContextIntelligence.scannerStatusLabel(context, analyzedCount, library.size)
                }
                delay(60L)
            }

            if (pending.isNotEmpty()) {
                val batch = HashMap(pending)
                mutateSmartStats { snap ->
                    snap.copy(analysisByHash = snap.analysisByHash + batch)
                }
            }
            _scannerStatusText.value = AudioContextIntelligence.scannerStatusLabel(context, analyzedCount, library.size)
        }
    }

    private suspend fun mutateSmartStats(
        persist: Boolean = true,
        transform: (SmartStatsSnapshot) -> SmartStatsSnapshot
    ) {
        smartStatsMutex.withLock {
            val updated = transform(_smartStats.value)
            _smartStats.value = updated
            if (persist) {
                repository.preferencesRepository.saveSmartStatsJson(SmartStatsCodec.encode(updated))
            }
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
        viewModelScope.launch(Dispatchers.IO) {
            mutateSmartStats { snapshot ->
                SmartStatsEngine.recordListenOutcome(
                    snapshot = snapshot,
                    contentHash = hash,
                    listenRatio = ratio,
                    manualOutroSkip = isManualSkip
                )
            }
        }
    }

    private fun recordVibeEdgeForUris(fromUri: String, toUri: String) {
        val fromTrack = allTracks.value.firstOrNull { it.uri == fromUri } ?: return
        val toTrack = allTracks.value.firstOrNull { it.uri == toUri } ?: return
        val fromHash = hashForTrack(fromTrack)
        val toHash = hashForTrack(toTrack)
        viewModelScope.launch(Dispatchers.IO) {
            mutateSmartStats { snapshot ->
                SmartStatsEngine.recordVibeTransition(
                    snapshot = snapshot,
                    fromHash = fromHash,
                    toHash = toHash
                )
            }
        }
    }

    fun selectMoodFilter(mood: SmartMoodCategory) {
        _selectedMoodFilter.value = mood
    }

    fun startVibeRadio(seed: Track) {
        viewModelScope.launch {
            val snapshot = _smartStats.value
            val currentLib = stackedLibrary.value
            val radioQueue = withContext(Dispatchers.Default) {
                val pool = currentLib.map { it.primary }
                val moodMap = currentLib.associate { hashForTrack(it.primary) to it.mood }
                val profileMap = snapshot.analysisByHash.mapValues { (_, a) -> HarmonicProfile(a.bpm, a.camelotKey) }
                SmartQueueEngine.buildVibeRadioQueue(
                    seed = seed,
                    pool = pool,
                    vibeEdges = snapshot.vibeEdges,
                    moodByHash = moodMap,
                    profiles = profileMap,
                    hashFor = ::hashForTrack
                )
            }
            playTrackList(radioQueue, 0)
            emitToast("Started offline radio from \"${seed.title}\"")
        }
    }

    fun playWithTrueShuffle(tracks: List<Track>, startWith: Track? = null) {
        if (tracks.isEmpty()) return
        val useTrue = preferences.value.trueShuffleEnabled
        val recent = recentArtistsPlayed.toList()
        viewModelScope.launch {
            val queue = withContext(Dispatchers.Default) {
                if (useTrue) {
                    SmartQueueEngine.trueShuffle(
                        tracks = tracks,
                        startWith = startWith,
                        recentArtists = recent,
                        artistCooldown = 2
                    )
                } else {
                    tracks.shuffled()
                }
            }
            playTrackList(queue, 0)
            emitToast(if (useTrue) "True Shuffle started" else "Shuffle started")
        }
    }

    fun playDjFlow(tracks: List<Track>, seed: Track? = null) {
        if (tracks.isEmpty()) return
        val start = seed ?: playback.value.currentTrack ?: tracks.first()
        val analysis = _smartStats.value.analysisByHash
        viewModelScope.launch {
            val result = withContext(Dispatchers.Default) {
                val profiles = analysis.mapValues { (_, a) -> HarmonicProfile(a.bpm, a.camelotKey) }
                SmartQueueEngine.buildDjFlowResult(start, tracks, profiles, ::hashForTrack)
            }
            playTrackList(result.queue, 0)
            if (result.hasEnoughData) {
                emitToast("DJ Flow active • ${result.tracksWithHarmonicData}/${result.totalTracks} tracks matched")
            } else {
                emitToast("DJ Flow needs BPM/key tags (${result.tracksWithHarmonicData}/${result.totalTracks} found). Playing in order.")
            }
        }
    }

    fun applyContextSuggestion() {
        val presetId = _audioContextHint.value.suggestedPresetId ?: return
        val preset = BuiltInPresets.findById(presetId) ?: return
        applyPreset(preset)
        _dismissedContextPresetId.value = presetId
        emitToast("Applied ${preset.name} (${_audioContextHint.value.outputLabel})")
    }

    fun dismissContextSuggestion() {
        _dismissedContextPresetId.value = _audioContextHint.value.suggestedPresetId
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
            val report = repository.importAudioUris(uris)
            _isScanning.value = false
            emitToast(formatImportReportMessage(report, emptyLabel = "No supported audio files could be imported."))
        }
    }

    fun importAudioFolder(treeUri: Uri) {
        viewModelScope.launch {
            _isScanning.value = true
            val report = repository.importAudioFolder(treeUri)
            _isScanning.value = false
            emitToast(formatImportReportMessage(report, emptyLabel = "No supported audio files found in that folder."))
        }
    }

    private fun formatImportReportMessage(report: AudioImportReport, emptyLabel: String): String {
        val parts = mutableListOf<String>()
        if (report.importedCount > 0) {
            parts.add("Imported ${report.importedCount} ${if (report.importedCount == 1) "track" else "tracks"}")
        } else {
            parts.add(emptyLabel)
        }
        if (report.failedCount > 0) {
            val reason = report.failureSampleReason?.let { " ($it)" }.orEmpty()
            parts.add("${report.failedCount} failed$reason")
        }
        if (report.hitFileLimit) {
            parts.add("stopped at 500-file limit")
        }
        if (report.hitDepthLimit) {
            parts.add("some subfolders deeper than 4 levels skipped")
        }
        return parts.joinToString(" • ")
    }

    fun onVideoPermissionResult(granted: Boolean, isPartial: Boolean = false) {
        _hasVideoPermission.value = granted
        _partialVideoPermission.value = isPartial
        if (granted || isPartial) rescanDeviceVideos()
    }

    fun rescanDeviceVideos() {
        viewModelScope.launch {
            val found = repository.scanDeviceVideos()
            emitToast(
                if (found.isEmpty()) "No local videos found on device."
                else "Found ${found.size} local ${if (found.size == 1) "video" else "videos"}."
            )
        }
    }

    suspend fun loadVideoThumbnailUri(videoUri: String): String? =
        repository.getVideoThumbnailUri(videoUri)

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

    fun addTracksToPlaylist(playlistId: Long, tracks: List<Track>) {
        if (tracks.isEmpty()) return
        viewModelScope.launch {
            repository.addTracksToPlaylist(
                playlistId = playlistId,
                trackUris = tracks.map { it.uri },
                fallbackCoverUri = tracks.firstOrNull { it.albumArtUri != null }?.albumArtUri
            )
            emitToast("Added ${tracks.size} ${if (tracks.size == 1) "song" else "songs"} to playlist.")
        }
    }

    fun setPlaylistCover(playlistId: Long, sourceUri: Uri) {
        viewModelScope.launch {
            val saved = repository.updatePlaylistCover(playlistId, sourceUri)
            emitToast(if (saved != null) "Playlist cover updated." else "Could not load selected image.")
        }
    }

    fun clearPlaylistCover(playlistId: Long) {
        viewModelScope.launch {
            repository.clearPlaylistCover(playlistId)
            emitToast("Playlist cover reset.")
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
            when (val decoded = TempModCodec.decode(raw)) {
                is TempModParseResult.Error -> emitToast(decoded.message)
                is TempModParseResult.Success -> {
                    val exists = repository.hasCustomModNamed(decoded.mod.name)
                    if (exists) {
                        _pendingImportOverwrite.value = PendingModOverwrite(decoded.mod.name, raw)
                    } else {
                        repository.importTempModJson(raw)
                            .onSuccess { emitToast("Imported \"${decoded.mod.name}\".") }
                            .onFailure { emitToast(it.message ?: "Invalid .tempmod file.") }
                    }
                }
            }
        }
    }

    fun confirmOverwriteImport() {
        val pending = _pendingImportOverwrite.value ?: return
        _pendingImportOverwrite.value = null
        viewModelScope.launch {
            repository.importTempModJson(pending.rawJson)
                .onSuccess { emitToast("Overwrote \"${pending.name}\".") }
                .onFailure { emitToast(it.message ?: "Could not overwrite preset.") }
        }
    }

    fun cancelOverwriteImport() {
        _pendingImportOverwrite.value = null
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

    fun setCustomBackgroundImage(sourceUri: Uri) {
        viewModelScope.launch {
            val saved = repository.saveCustomBackgroundImage(sourceUri)
            if (saved != null) {
                repository.preferencesRepository.setCustomBackgroundUri(saved)
                emitToast("Custom background applied.")
            } else {
                emitToast("Could not load selected image.")
            }
        }
    }

    fun clearCustomBackgroundImage() {
        viewModelScope.launch {
            repository.clearCustomBackgroundImage()
            repository.preferencesRepository.setCustomBackgroundUri(null)
            emitToast("Custom background cleared.")
        }
    }

    fun setCustomBackgroundBlur(blurRadius: Float) {
        viewModelScope.launch {
            repository.preferencesRepository.setCustomBackgroundBlur(blurRadius)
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
        PlaybackEngineBridge.onSaveVideoPosition = null
        controllerFuture?.let { MediaController.releaseFuture(it) }
        super.onCleared()
    }
}
