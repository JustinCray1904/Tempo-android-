package com.example.ui

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import coil.Coil
import com.example.data.artwork.CoverArtFetchResult
import com.example.data.artwork.CoverArtFetcher
import com.example.data.cache.TempoAssetCache
import com.example.data.local.AppPreferences
import com.example.data.lyrics.LyricsFetchResult
import com.example.data.lyrics.LyricsRepository
import com.example.data.lyrics.TrackLyrics
import com.example.data.model.AudioSortOrder
import com.example.util.FuzzySearch
import com.example.data.media.AudioImportReport
import com.example.data.media.TrackDetailsInfo
import com.example.data.model.Album
import com.example.data.model.AnimationIntensity
import com.example.data.model.Artist
import com.example.data.model.AudioModParams
import com.example.data.model.AudioModPreset
import com.example.data.model.BuiltInPresets
import com.example.data.model.EqualizerParams
import com.example.data.model.MainTab
import com.example.data.model.MusicSubTab
import com.example.data.model.PlaylistSummary
import com.example.data.model.SeekBarStyle
import com.example.data.model.RepeatMode
import com.example.data.model.TempoAccentColor
import com.example.data.model.TempoThemeMode
import com.example.data.model.Track
import com.example.data.model.VideoItem
import com.example.data.model.VideoPlaylistSummary
import com.example.data.model.VideoSubTab
import com.example.data.repository.TempModCodec
import com.example.data.repository.TempModParseResult
import com.example.data.repository.TempoRepository
import com.example.intelligence.AudioContextHint
import com.example.intelligence.AudioContextIntelligence
import com.example.intelligence.HarmonicProfile
import com.example.intelligence.SmartMoodCategory
import com.example.intelligence.SmartQueueEngine
import com.example.intelligence.SmartStatsEngine
import com.example.intelligence.SmartStatsSnapshot
import com.example.intelligence.StackedTrack
import com.example.intelligence.TempoIntelligenceStore
import com.example.intelligence.TrackListenStats
import com.example.intelligence.TrackMetadataIntelligence
import com.example.playback.PlaybackEngineBridge
import com.example.playback.PlaybackSnapshot
import com.example.playback.TempoPlaybackService
import com.example.playback.VideoPlaybackController
import com.example.playback.VideoPlaybackSnapshot
import com.example.playback.VideoTrackOption
import com.example.ui.motion.MotionConfig
import com.example.ui.motion.resolveMotionConfig
import com.example.ui.theme.ArtworkColorExtractor
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import java.io.File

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

data class PendingSaveModOverwrite(
    val name: String,
    val params: AudioModParams
)

class TempoViewModel(application: Application) : AndroidViewModel(application) {
    private val context: Context = application.applicationContext
    private val repository = TempoRepository(context)

    private var controllerFuture: ListenableFuture<MediaController>? = null

    private val videoController = VideoPlaybackController(context) { videoId, posMs ->
        viewModelScope.launch {
            repository.updateVideoPosition(videoId, posMs)
        }
    }

    private val _selectedTab = MutableStateFlow(MainTab.MUSIC)
    val selectedTab: StateFlow<MainTab> = _selectedTab.asStateFlow()

    private val _musicSubTab = MutableStateFlow(MusicSubTab.SONGS)
    val musicSubTab: StateFlow<MusicSubTab> = _musicSubTab.asStateFlow()

    private val _videoSubTab = MutableStateFlow(VideoSubTab.VIDEOS)
    val videoSubTab: StateFlow<VideoSubTab> = _videoSubTab.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _hiddenTrackUris = MutableStateFlow<Set<String>>(emptySet())

    private val _hasAudioPermission = MutableStateFlow(false)
    val hasAudioPermission: StateFlow<Boolean> = _hasAudioPermission.asStateFlow()

    private val _hasVideoPermission = MutableStateFlow(false)
    val hasVideoPermission: StateFlow<Boolean> = _hasVideoPermission.asStateFlow()

    private val _partialVideoPermission = MutableStateFlow(false)
    val partialVideoPermission: StateFlow<Boolean> = _partialVideoPermission.asStateFlow()

    private val _nowPlayingExpanded = MutableStateFlow(false)
    val nowPlayingExpanded: StateFlow<Boolean> = _nowPlayingExpanded.asStateFlow()

    private val _videoExpanded = MutableStateFlow(false)
    val videoExpanded: StateFlow<Boolean> = _videoExpanded.asStateFlow()

    private val _showAudioModSheet = MutableStateFlow(false)
    val showAudioModSheet: StateFlow<Boolean> = _showAudioModSheet.asStateFlow()

    private val _showEqualizerSheet = MutableStateFlow(false)
    val showEqualizerSheet: StateFlow<Boolean> = _showEqualizerSheet.asStateFlow()

    private val _showQueueSheet = MutableStateFlow(false)
    val showQueueSheet: StateFlow<Boolean> = _showQueueSheet.asStateFlow()

    private val _showSleepTimerSheet = MutableStateFlow(false)
    val showSleepTimerSheet: StateFlow<Boolean> = _showSleepTimerSheet.asStateFlow()

    private val assetCache = TempoAssetCache(context)
    private val lyricsRepository = LyricsRepository(context, assetCache)
    private val coverArtFetcher = CoverArtFetcher(context, assetCache)
    private val _currentLyrics = MutableStateFlow<TrackLyrics?>(null)
    val currentLyrics: StateFlow<TrackLyrics?> = _currentLyrics.asStateFlow()

    private val _isLyricsLoading = MutableStateFlow(false)
    val isLyricsLoading: StateFlow<Boolean> = _isLyricsLoading.asStateFlow()

    private val _currentCoverBytes = MutableStateFlow<ByteArray?>(null)
    val currentCoverBytes: StateFlow<ByteArray?> = _currentCoverBytes.asStateFlow()

    private val _currentWaveformPeaks = MutableStateFlow<FloatArray?>(null)
    val currentWaveformPeaks: StateFlow<FloatArray?> = _currentWaveformPeaks.asStateFlow()

    private val _artworkRevisions = MutableStateFlow<Map<String, Int>>(emptyMap())
    val artworkRevisions: StateFlow<Map<String, Int>> = _artworkRevisions.asStateFlow()

    private val _pendingDeleteVideoConsent = MutableStateFlow<Pair<IntentSender, String>?>(null)
    val pendingDeleteVideoConsent: StateFlow<Pair<IntentSender, String>?> = _pendingDeleteVideoConsent.asStateFlow()

    private val _isCoverFetching = MutableStateFlow(false)
    val isCoverFetching: StateFlow<Boolean> = _isCoverFetching.asStateFlow()

    private val _skippedEmbeddedHashes = MutableStateFlow<Set<String>>(emptySet())
    val skippedEmbeddedHashes: StateFlow<Set<String>> = _skippedEmbeddedHashes.asStateFlow()

    private val _showYoutubeFallbackDialog = MutableStateFlow(false)
    val showYoutubeFallbackDialog: StateFlow<Boolean> = _showYoutubeFallbackDialog.asStateFlow()

    private val _showLyricsView = MutableStateFlow(false)
    val showLyricsView: StateFlow<Boolean> = _showLyricsView.asStateFlow()

    private val _showLyricsSearchDialog = MutableStateFlow(false)
    val showLyricsSearchDialog: StateFlow<Boolean> = _showLyricsSearchDialog.asStateFlow()

    private data class RawLibrarySnapshot(
        val tracks: List<Track> = emptyList(),
        val ready: Boolean = false
    )

    private data class StackedLibrarySnapshot(
        val items: List<StackedTrack> = emptyList(),
        val ready: Boolean = false
    )

    private data class FilteredLibrarySnapshot(
        val stacked: List<StackedTrack> = emptyList(),
        val tracks: List<Track> = emptyList(),
        val ready: Boolean = false
    )

    private val _isLibraryLoaded = MutableStateFlow(false)
    val isLibraryLoaded: StateFlow<Boolean> = _isLibraryLoaded.asStateFlow()
    private val _coldStartTracks = MutableStateFlow<List<Track>?>(null)

    private val _audioSortOrder = MutableStateFlow(AudioSortOrder.TITLE_ASC)
    val audioSortOrder: StateFlow<AudioSortOrder> = _audioSortOrder.asStateFlow()

    private val _pendingCustomBgPreviewUri = MutableStateFlow<Uri?>(null)
    val pendingCustomBgPreviewUri: StateFlow<Uri?> = _pendingCustomBgPreviewUri.asStateFlow()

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

    private val intelligenceStore = TempoIntelligenceStore.getInstance(context)

    val smartStats: StateFlow<SmartStatsSnapshot> = intelligenceStore.smartStats

    val scannerStatusText: StateFlow<String> = intelligenceStore.scannerStatusText
    val waveformPrefetchProgress: StateFlow<com.example.intelligence.WaveformPrefetchProgress> =
        intelligenceStore.waveformPrefetchProgress

    private val _audioContextHint = MutableStateFlow(
        AudioContextHint("Speaker", false, false, null, null)
    )
    val audioContextHint: StateFlow<AudioContextHint> = _audioContextHint.asStateFlow()

    private val _dismissedContextPresetId = MutableStateFlow<String?>(null)
    val dismissedContextPresetId: StateFlow<String?> = _dismissedContextPresetId.asStateFlow()

    private val _pendingImportOverwrite = MutableStateFlow<PendingModOverwrite?>(null)
    val pendingImportOverwrite: StateFlow<PendingModOverwrite?> = _pendingImportOverwrite.asStateFlow()

    private val _pendingSaveOverwrite = MutableStateFlow<PendingSaveModOverwrite?>(null)
    val pendingSaveOverwrite: StateFlow<PendingSaveModOverwrite?> = _pendingSaveOverwrite.asStateFlow()

    private var lastPlaybackRestored = false
    private var quietAudioSyncedOnce = false
    private var quietVideoSyncedOnce = false
    private val recentArtistsPlayed = ArrayDeque<String>()

    private val _toastMessage = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val toastMessage: SharedFlow<String> = _toastMessage.asSharedFlow()

    val playback: StateFlow<PlaybackSnapshot> = PlaybackEngineBridge.state
    val positionMs: StateFlow<Long> = PlaybackEngineBridge.positionMs
    val audioEnergy: StateFlow<Float> = PlaybackEngineBridge.audioEnergy
    val visualizerBands: StateFlow<FloatArray> = PlaybackEngineBridge.visualizerBands
    val crossfadeProgress: StateFlow<Float> = PlaybackEngineBridge.crossfadeProgress

    val videoSnapshot: StateFlow<VideoPlaybackSnapshot> = videoController.state
    val videoPositionMs: StateFlow<Long> = videoController.positionMs

    fun getVideoExoPlayer(): ExoPlayer? = videoController.getPlayer()

    val preferences: StateFlow<AppPreferences> = repository.preferences.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = AppPreferences()
    )

    val savedAudioFolders: StateFlow<List<Pair<String, String>>> = preferences
        .map { prefs ->
            prefs.savedAudioTreeUris
                .map { uri -> uri to repository.resolveTreeDisplayName(uri) }
                .sortedBy { it.second.lowercase() }
        }
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val savedVideoFolders: StateFlow<List<Pair<String, String>>> = preferences
        .map { prefs ->
            prefs.savedVideoTreeUris
                .map { uri -> uri to repository.resolveTreeDisplayName(uri) }
                .sortedBy { it.second.lowercase() }
        }
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val customAudioMods: StateFlow<List<AudioModPreset>> = repository.customAudioMods.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val playlists: StateFlow<List<PlaylistSummary>> = repository.playlists.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = emptyList()
    )

    val videoPlaylists: StateFlow<List<VideoPlaylistSummary>> = repository.videoPlaylists.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = emptyList()
    )

    val videos: StateFlow<List<VideoItem>> = repository.videos.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = emptyList()
    )

    val favorites: StateFlow<Set<String>> = repository.favorites.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = emptySet()
    )

    /**
     * Reactive Room streams merged in the background; hands off seamlessly once initialized.
     */
    private val reactiveMergedTracks: Flow<List<Track>> = combine(
        repository.cachedDeviceAudioTracks,
        repository.importedAudioTracks,
        _hiddenTrackUris
    ) { cached, imported, hidden ->
        val seenUris = HashSet<String>(cached.size + imported.size)
        val merged = ArrayList<Track>(cached.size + imported.size)
        for (t in cached) {
            if (t.uri !in hidden && seenUris.add(t.uri)) merged.add(t)
        }
        for (t in imported) {
            if (t.uri !in hidden && seenUris.add(t.uri)) merged.add(t)
        }
        merged.sortBy { it.title.lowercase() }
        merged
    }.flowOn(Dispatchers.Default)

    /**
     * Paints [_coldStartTracks] on frame 1 from the one-shot Room snapshot and
     * hands off seamlessly once [reactiveMergedTracks] completes setup, preserving
     * snapshot readiness end-to-end until UI lists are populated.
     */
    private val rawMergedSnapshot: StateFlow<RawLibrarySnapshot> = combine(
        _coldStartTracks,
        _hiddenTrackUris,
        reactiveMergedTracks.map<List<Track>, List<Track>?> { it }.onStart { emit(null) }
    ) { cold, hidden, reactive ->
        when {
            reactive != null -> RawLibrarySnapshot(tracks = reactive, ready = true)
            cold != null -> RawLibrarySnapshot(
                tracks = if (hidden.isEmpty()) cold else cold.filter { it.uri !in hidden },
                ready = true
            )
            else -> RawLibrarySnapshot(tracks = emptyList(), ready = false)
        }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, RawLibrarySnapshot())

    private val rawMergedTracks: StateFlow<List<Track>> = rawMergedSnapshot
        .map { it.tracks }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val allTracks: StateFlow<List<Track>> = combine(
        rawMergedTracks,
        repository.favorites
    ) { raw, favs ->
        raw.map { t -> if (t.isFavorite == (t.uri in favs)) t else t.copy(isFavorite = t.uri in favs) }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val organizedBaseLibrary: StateFlow<List<StackedTrack>> = rawMergedTracks
        .map { raw -> TrackMetadataIntelligence.organizeLibrary(raw) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val stackedLibrarySnapshot: StateFlow<StackedLibrarySnapshot> = combine(
        rawMergedSnapshot,
        organizedBaseLibrary,
        repository.favorites
    ) { rawSnap, organized, favs ->
        val raw = rawSnap.tracks
        if (raw.isEmpty()) {
            StackedLibrarySnapshot(items = emptyList(), ready = rawSnap.ready)
        } else {
            // Paint raw Room tracks immediately on cold start; swap in organized/stacked metadata as soon as background processing finishes
            val source: List<StackedTrack> = if (organized.isNotEmpty()) {
                organized
            } else {
                raw.map { track ->
                    StackedTrack(
                        primary = track,
                        mood = SmartMoodCategory.ALL,
                        qualityLabel = ""
                    )
                }
            }
            val updated = source.map { item ->
                val isFav = item.primary.uri in favs
                if (item.primary.isFavorite == isFav) item
                else item.copy(primary = item.primary.copy(isFavorite = isFav))
            }
            StackedLibrarySnapshot(items = updated, ready = rawSnap.ready)
        }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, StackedLibrarySnapshot())

    val stackedLibrary: StateFlow<List<StackedTrack>> = stackedLibrarySnapshot
        .map { it.items }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _filteredStackedTracks = MutableStateFlow<List<StackedTrack>>(emptyList())
    val filteredStackedTracks: StateFlow<List<StackedTrack>> = _filteredStackedTracks.asStateFlow()

    private val _filteredTracks = MutableStateFlow<List<Track>>(emptyList())
    val filteredTracks: StateFlow<List<Track>> = _filteredTracks.asStateFlow()

    private val filteredLibrarySnapshotFlow: Flow<FilteredLibrarySnapshot> = combine(
        stackedLibrarySnapshot,
        _searchQuery,
        _selectedMoodFilter,
        _audioSortOrder,
        smartStats
    ) { stackedSnap, query, mood, sortOrder, stats ->
        val stacked = stackedSnap.items
        val q = query.trim()
        val moodFiltered = if (mood == SmartMoodCategory.ALL) stacked else stacked.filter { it.mood == mood }

        val searchFiltered = if (q.isEmpty()) {
            moodFiltered
        } else {
            moodFiltered.mapNotNull { item ->
                val titleScore = FuzzySearch.score(q, item.primary.title)
                val artistScore = FuzzySearch.score(q, item.primary.artist)
                val albumScore = FuzzySearch.score(q, item.primary.album)
                val remixScore = item.relatedRemixes.maxOfOrNull { FuzzySearch.score(q, it.title) } ?: 0
                val bestScore = maxOf(titleScore, artistScore, albumScore, remixScore)
                if (bestScore > 0) item to bestScore else null
            }
                .sortedByDescending { it.second }
                .map { it.first }
        }

        val result = if (q.isNotEmpty()) {
            searchFiltered
        } else {
            when (sortOrder) {
                AudioSortOrder.TITLE_ASC -> searchFiltered.sortedBy { it.primary.title.lowercase() }
                AudioSortOrder.TITLE_DESC -> searchFiltered.sortedByDescending { it.primary.title.lowercase() }
                AudioSortOrder.ARTIST_ASC -> searchFiltered.sortedBy { it.primary.artist.lowercase() }
                AudioSortOrder.DATE_ADDED_DESC -> searchFiltered.sortedByDescending { it.primary.dateAdded }
                AudioSortOrder.DURATION_DESC -> searchFiltered.sortedByDescending { it.primary.durationMs }
                AudioSortOrder.MOST_PLAYED -> searchFiltered.sortedByDescending {
                    stats.statsByHash[hashForTrack(it.primary)]?.playCount ?: 0
                }
            }
        }
        FilteredLibrarySnapshot(
            stacked = result,
            tracks = result.map { it.primary },
            ready = stackedSnap.ready
        )
    }.flowOn(Dispatchers.Default)

    /**
     * Most Played tracks (>= 5 plays, top 50) and Recently Played tracks (>= 15% heard, newest first, last 100).
     */
    val mostPlayedTracks: StateFlow<List<Pair<Track, TrackListenStats>>> = combine(
        stackedLibrary,
        smartStats
    ) { stacked, stats ->
        val tracks = stacked.map { it.primary }
        SmartStatsEngine.mostPlayedList(tracks, stats, ::hashForTrack, minPlayCount = 5, limit = 50)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentlyPlayedTracks: StateFlow<List<Track>> = combine(
        stackedLibrary,
        smartStats
    ) { stacked, stats ->
        val tracks = stacked.map { it.primary }
        SmartStatsEngine.recentlyPlayedList(tracks, stats, ::hashForTrack, limit = 100)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val mostPlayedEntry: StateFlow<Pair<Track, TrackListenStats>?> = mostPlayedTracks
        .map { it.firstOrNull() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val forgottenGems: StateFlow<List<Track>> = combine(
        stackedLibrary,
        smartStats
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
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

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
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    init {
        viewModelScope.launch {
            filteredLibrarySnapshotFlow.collect { snap ->
                _filteredStackedTracks.value = snap.stacked
                _filteredTracks.value = snap.tracks
                if (snap.ready && !_isLibraryLoaded.value) {
                    _isLibraryLoaded.value = true
                }
            }
        }
        loadColdStartAudioSnapshot()
        bindPlaybackService()
        restoreInitialPreferences()
        initSmartIntelligence()
        refreshCacheSize()
    }

    private fun loadColdStartAudioSnapshot() {
        viewModelScope.launch(Dispatchers.IO) {
            val snapshot = runCatching { repository.loadStartupAudioSnapshot() }.getOrDefault(emptyList())
            _coldStartTracks.value = snapshot
        }
    }

    private fun bindPlaybackService() {
        if (android.os.Build.FINGERPRINT.contains("robolectric", ignoreCase = true)) return
        controllerFuture?.let { prev ->
            runCatching { MediaController.releaseFuture(prev) }
        }
        val token = SessionToken(context, ComponentName(context, TempoPlaybackService::class.java))
        controllerFuture = MediaController.Builder(context, token).buildAsync().also { future ->
            future.addListener({
                viewModelScope.launch {
                    val prefs = repository.preferencesRepository.current()
                    val alreadyRestored = PlaybackEngineBridge.state.value.hasActiveMedia
                    PlaybackEngineBridge.setCrossfadeSeconds(prefs.crossfadeSeconds)
                    if (!alreadyRestored) {
                        PlaybackEngineBridge.setShuffleEnabled(prefs.shuffleEnabled)
                        PlaybackEngineBridge.setRepeatMode(prefs.repeatMode)
                    }
                    PlaybackEngineBridge.applyAudioMod(_audioModState.value.params)
                    PlaybackEngineBridge.applyEqualizer(prefs.equalizer)
                }
            }, MoreExecutors.directExecutor())
        }
    }

    private fun ensureServiceBound() {
        val future = controllerFuture
        if (PlaybackEngineBridge.serviceInstance == null && (future == null || future.isDone)) {
            bindPlaybackService()
        }
    }

    private fun restoreInitialPreferences() {
        viewModelScope.launch {
            val prefs = repository.preferencesRepository.current()
            _preferencesLoaded.value = true
            PlaybackEngineBridge.applyEqualizer(prefs.equalizer)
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
        viewModelScope.launch(Dispatchers.IO) {
            _skippedEmbeddedHashes.value = coverArtFetcher.getAllSkippedEmbeddedHashes()
        }
        viewModelScope.launch {
            preferences.collect { p ->
                PlaybackEngineBridge.loudnessNormalizationEnabled = p.loudnessNormalizationEnabled
                PlaybackEngineBridge.smartCrossfadeEnabled = p.smartCrossfadeEnabled
                PlaybackEngineBridge.trueShuffleEnabled = p.trueShuffleEnabled
                PlaybackEngineBridge.refreshActiveVolume()
            }
        }

        viewModelScope.launch {
            rawMergedTracks.collectLatest { tracks ->
                if (tracks.isNotEmpty()) {
                    // Defer heavy startup indexing until after cached tracks paint on screen
                    delay(1500L)
                    intelligenceStore.indexTracks(tracks)
                }
            }
        }

        viewModelScope.launch {
            var lastTrackedUri: String? = null
            playback.collect { snap ->
                val track = snap.currentTrack
                if (track != null) {
                    if (track.uri != lastTrackedUri) {
                        if (recentArtistsPlayed.lastOrNull() != track.artist) {
                            recentArtistsPlayed.addLast(track.artist)
                            while (recentArtistsPlayed.size > 6) recentArtistsPlayed.removeFirst()
                        }
                        lastTrackedUri = track.uri
                        _currentWaveformPeaks.value = null
                        val trackHash = hashForTrack(track)
                        // Strictly local/encrypted cache + off-main mood/context work on track change
                        viewModelScope.launch(Dispatchers.IO) {
                            val mood = TrackMetadataIntelligence.classifyMood(track)
                            val newHint = AudioContextIntelligence.inspectAudioContext(context, mood)
                            if (playback.value.currentTrack?.uri == track.uri) {
                                if (newHint.suggestedPresetId != _audioContextHint.value.suggestedPresetId) {
                                    _dismissedContextPresetId.value = null
                                }
                                _audioContextHint.value = newHint
                            }
                            val cachedLyrics = lyricsRepository.getLyrics(
                                track = track,
                                contentHash = trackHash,
                                forceRefresh = false,
                                allowNetwork = false
                            )
                            val cachedCover = coverArtFetcher.getCachedCoverBytes(trackHash)
                            val cachedPeaks = intelligenceStore.loadWaveformForUri(track.uri)
                            if (playback.value.currentTrack?.uri == track.uri) {
                                _currentLyrics.value = cachedLyrics
                                _currentCoverBytes.value = cachedCover
                                _currentWaveformPeaks.value = cachedPeaks
                                PlaybackEngineBridge.onTrackArtworkBytesUpdated?.invoke(track.uri, cachedCover)
                            }
                            if (cachedPeaks == null && preferences.value.seekBarStyle == SeekBarStyle.WAVEFORM) {
                                intelligenceStore.ensureWaveformForUri(track.uri)
                            }
                        }
                    }
                } else {
                    lastTrackedUri = null
                    _currentLyrics.value = null
                    _currentCoverBytes.value = null
                    _currentWaveformPeaks.value = null
                    viewModelScope.launch(Dispatchers.IO) {
                        _audioContextHint.value = AudioContextIntelligence.inspectAudioContext(context, null)
                    }
                }
            }
        }

        // Stream partial waveform snapshots immediately as they decode (~15 updates per song)
        viewModelScope.launch {
            PlaybackEngineBridge.partialWaveform.collect { (partialUri, peaks, _) ->
                if (partialUri.isBlank() || peaks == null) return@collect
                val currentUri = playback.value.currentTrack?.uri ?: return@collect
                if (partialUri == currentUri) {
                    _currentWaveformPeaks.value = peaks
                }
            }
        }

        // Refresh waveform peaks as soon as background single-pass analysis completes
        viewModelScope.launch {
            PlaybackEngineBridge.analysisCompleted.collect { (analyzedUri, _) ->
                val currentUri = playback.value.currentTrack?.uri ?: return@collect
                if (analyzedUri == currentUri && _currentWaveformPeaks.value == null) {
                    val peaks = withContext(Dispatchers.IO) {
                        intelligenceStore.loadWaveformForUri(currentUri)
                    }
                    if (playback.value.currentTrack?.uri == currentUri && peaks != null) {
                        _currentWaveformPeaks.value = peaks
                    }
                }
            }
        }

        // Restore last played track & position (paused) immediately from Room cache once service is bound
        viewModelScope.launch {
            PlaybackEngineBridge.serviceReady.first { it }
            rawMergedTracks.collect { tracks ->
                if (!lastPlaybackRestored && tracks.isNotEmpty() && playback.value.currentTrack == null) {
                    val prefs = repository.preferencesRepository.current()
                    val savedUri = prefs.lastTrackUri
                    if (prefs.resumeLastPosition && savedUri != null) {
                        val idx = tracks.indexOfFirst { it.uri == savedUri }
                        if (idx >= 0) {
                            lastPlaybackRestored = true
                            PlaybackEngineBridge.setCrossfadeSeconds(prefs.crossfadeSeconds)
                            PlaybackEngineBridge.setShuffleEnabled(prefs.shuffleEnabled)
                            PlaybackEngineBridge.setRepeatMode(prefs.repeatMode)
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

        viewModelScope.launch {
            organizedBaseLibrary
                .distinctUntilChanged { a, b ->
                    a.size == b.size && a.map { it.primary.uri } == b.map { it.primary.uri }
                }
                .collectLatest { library ->
                    if (library.isEmpty()) return@collectLatest
                    // Defer full library intelligence scan past initial paint
                    delay(1500L)
                    intelligenceStore.scheduleLibraryScan(library)
                    if (preferences.value.waveformPrefetchEnabled) {
                        com.example.intelligence.WaveformPrefetchWorker.enqueue(getApplication())
                    }
                    // Covers are loaded on demand through Coil (TempoCoverFetcher)
                }
        }
    }

    fun hashForTrack(track: Track): String = intelligenceStore.hashForTrack(track)

    fun selectMoodFilter(mood: SmartMoodCategory) {
        _selectedMoodFilter.value = mood
    }

    fun startVibeRadio(seed: Track) {
        viewModelScope.launch {
            val snapshot = smartStats.value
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
                    statsByHash = snapshot.statsByHash,
                    hashFor = ::hashForTrack
                )
            }
            playTrackList(radioQueue, 0, preserveExplicitOrder = true)
            repository.preferencesRepository.setShuffle(false)
            emitToast("Started offline radio from \"${seed.title}\"")
        }
    }

    fun playWithTrueShuffle(tracks: List<Track>, startWith: Track? = null) {
        if (tracks.isEmpty()) return
        val useTrue = preferences.value.trueShuffleEnabled
        PlaybackEngineBridge.clearSavedMusicState()
        if (videoSnapshot.value.activeVideo != null) {
            closeVideoPlayer()
        }
        ensureServiceBound()
        intelligenceStore.indexTracks(tracks)
        PlaybackEngineBridge.playShuffledTracks(tracks, startWith = startWith, autoPlay = true)
        viewModelScope.launch { repository.preferencesRepository.setShuffle(true) }
        emitToast(if (useTrue) "True Shuffle started" else "Shuffle started")
    }

    fun playDjFlow(tracks: List<Track>, seed: Track? = null) {
        if (tracks.isEmpty()) return
        val start = seed ?: playback.value.currentTrack ?: tracks.first()
        val analysis = smartStats.value.analysisByHash
        viewModelScope.launch {
            val result = withContext(Dispatchers.Default) {
                val profiles = analysis.mapValues { (_, a) -> HarmonicProfile(a.bpm, a.camelotKey) }
                SmartQueueEngine.buildDjFlowResult(start, tracks, profiles, ::hashForTrack)
            }
            playTrackList(result.queue, 0, preserveExplicitOrder = true)
            repository.preferencesRepository.setShuffle(false)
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
    fun selectVideoSubTab(subTab: VideoSubTab) { _videoSubTab.value = subTab }
    fun updateSearchQuery(query: String) { _searchQuery.value = query }
    fun setNowPlayingExpanded(expanded: Boolean) { _nowPlayingExpanded.value = expanded }

    fun setShowAudioModSheet(show: Boolean) {
        if (show && videoSnapshot.value.activeVideo != null) {
            emitToast("Audio Mod is only available for music.")
            return
        }
        _showAudioModSheet.value = show
    }

    fun setShowEqualizerSheet(show: Boolean) {
        if (show && videoSnapshot.value.activeVideo != null) {
            emitToast("Equalizer is only available for music.")
            return
        }
        _showEqualizerSheet.value = show
    }

    fun setShowQueueSheet(show: Boolean) { _showQueueSheet.value = show }
    fun setShowSleepTimerSheet(show: Boolean) { _showSleepTimerSheet.value = show }

    fun setAudioSortOrder(order: AudioSortOrder) {
        _audioSortOrder.value = order
    }

    fun toggleLyricsView() {
        val next = !_showLyricsView.value
        _showLyricsView.value = next
        if (next && _currentLyrics.value == null) {
            playback.value.currentTrack?.let { loadLyricsForTrack(it) }
        }
    }

    fun setShowLyricsView(show: Boolean) {
        _showLyricsView.value = show
        if (show && _currentLyrics.value == null) {
            playback.value.currentTrack?.let { loadLyricsForTrack(it) }
        }
    }

    fun setShowLyricsSearchDialog(show: Boolean) {
        _showLyricsSearchDialog.value = show
    }

    fun loadLyricsForTrack(
        track: Track,
        forceRefresh: Boolean = false,
        allowNetwork: Boolean = false,
        overrideArtist: String? = null,
        overrideTitle: String? = null
    ) {
        viewModelScope.launch {
            _isLyricsLoading.value = true
            val result = lyricsRepository.getLyricsResult(
                track = track,
                contentHash = hashForTrack(track),
                forceRefresh = forceRefresh,
                allowNetwork = allowNetwork,
                overrideArtist = overrideArtist,
                overrideTitle = overrideTitle
            )
            when (result) {
                is LyricsFetchResult.Success -> {
                    _currentLyrics.value = result.lyrics
                    if (allowNetwork) {
                        emitToast("Lyrics saved offline.")
                    }
                }
                is LyricsFetchResult.Offline -> {
                    emitToast(result.message)
                }
                is LyricsFetchResult.RateLimited -> {
                    emitToast(result.message)
                }
                is LyricsFetchResult.NotFound -> {
                    if (allowNetwork || forceRefresh) {
                        _currentLyrics.value = null
                        emitToast(result.message)
                    }
                }
            }
            _isLyricsLoading.value = false
        }
    }

    fun importLyricsFromUri(uri: Uri) {
        val track = playback.value.currentTrack ?: return
        viewModelScope.launch {
            _isLyricsLoading.value = true
            val imported = lyricsRepository.importLyricsFromUri(track, hashForTrack(track), uri)
            _isLyricsLoading.value = false
            if (imported != null) {
                _currentLyrics.value = imported
                markSeenMissingLyricsPrompt()
                emitToast("Lyrics imported offline.")
            } else {
                emitToast("Could not read lyrics file.")
            }
        }
    }

    fun clearCurrentLyrics() {
        val track = playback.value.currentTrack ?: return
        viewModelScope.launch {
            lyricsRepository.clearLyrics(track, hashForTrack(track))
            _currentLyrics.value = null
            emitToast("Lyrics cleared")
        }
    }

    fun fetchCoverArtForCurrentTrack(forceRefresh: Boolean = false) {
        val track = playback.value.currentTrack ?: return
        viewModelScope.launch {
            _isCoverFetching.value = true
            val hash = hashForTrack(track)
            val ytEnabled = repository.preferencesRepository.current().youtubeCoverFallbackEnabled
            // Never delete existing cached .tempo cover before a replacement downloads cleanly
            when (
                val res = coverArtFetcher.fetchAndCacheCover(
                    track = track,
                    contentHash = hash,
                    youtubeFallbackEnabled = ytEnabled,
                    forceRefresh = forceRefresh
                )
            ) {
                is CoverArtFetchResult.Success -> {
                    val nextRev = (_artworkRevisions.value[hash] ?: 0) + 1
                    _artworkRevisions.value = _artworkRevisions.value + (hash to nextRev)
                    ArtworkColorExtractor.evict("cover_${hash}")
                    ArtworkColorExtractor.evict("cover_${hash}_r${nextRev - 1}")
                    ArtworkColorExtractor.evict("tempo_cover_${track.id}_r${nextRev - 1}")
                    ArtworkColorExtractor.evict("tempo_cover_${track.id}_r$nextRev")
                    if (!track.albumArtUri.isNullOrBlank()) {
                        ArtworkColorExtractor.evict(track.albumArtUri)
                    }
                    withContext(Dispatchers.IO) {
                        runCatching { Coil.imageLoader(context).memoryCache?.clear() }
                    }
                    if (playback.value.currentTrack?.uri == track.uri) {
                        _currentCoverBytes.value = res.jpegBytes
                        PlaybackEngineBridge.onTrackArtworkBytesUpdated?.invoke(track.uri, res.jpegBytes)
                    }
                    emitToast("Cover art updated from ${res.sourceLabel}.")
                }
                is CoverArtFetchResult.Offline -> emitToast(res.message)
                is CoverArtFetchResult.NotFound -> emitToast(
                    if (forceRefresh) "No new cover art found online." else res.message
                )
            }
            _isCoverFetching.value = false
        }
    }

    /** "This cover is wrong": rejects current URL (including YouTube), removes cached cover, and skips embedded art. */
    fun rejectCurrentCover() {
        val track = playback.value.currentTrack ?: return
        viewModelScope.launch {
            val hash = hashForTrack(track)
            coverArtFetcher.rejectCover(hash)
            _skippedEmbeddedHashes.value = _skippedEmbeddedHashes.value + hash
            val nextRev = (_artworkRevisions.value[hash] ?: 0) + 1
            _artworkRevisions.value = _artworkRevisions.value + (hash to nextRev)
            ArtworkColorExtractor.evict("cover_${hash}")
            ArtworkColorExtractor.evict("cover_${hash}_r${nextRev - 1}")
            ArtworkColorExtractor.evict("tempo_cover_${track.id}_r${nextRev - 1}")
            ArtworkColorExtractor.evict("tempo_cover_${track.id}_r$nextRev")
            if (!track.albumArtUri.isNullOrBlank()) {
                ArtworkColorExtractor.evict(track.albumArtUri)
            }
            withContext(Dispatchers.IO) {
                runCatching { Coil.imageLoader(context).memoryCache?.clear() }
            }
            if (playback.value.currentTrack?.uri == track.uri) {
                _currentCoverBytes.value = null
                PlaybackEngineBridge.onTrackArtworkBytesUpdated?.invoke(track.uri, null)
            }
            emitToast("Cover marked as wrong. Tap Look again to search for another.")
        }
    }

    fun clearCoverArtForCurrentTrack() {
        val track = playback.value.currentTrack ?: return
        viewModelScope.launch {
            val hash = hashForTrack(track)
            coverArtFetcher.clearCover(hash)
            val nextRev = (_artworkRevisions.value[hash] ?: 0) + 1
            _artworkRevisions.value = _artworkRevisions.value + (hash to nextRev)
            ArtworkColorExtractor.evict("cover_${hash}")
            ArtworkColorExtractor.evict("cover_${hash}_r${nextRev - 1}")
            ArtworkColorExtractor.evict("tempo_cover_${track.id}_r${nextRev - 1}")
            ArtworkColorExtractor.evict("tempo_cover_${track.id}_r$nextRev")
            _currentCoverBytes.value = null
            PlaybackEngineBridge.onTrackArtworkBytesUpdated?.invoke(track.uri, null)
            emitToast("Fetched cover removed.")
        }
    }

    fun clearAllFetchedLyrics() {
        viewModelScope.launch {
            val count = lyricsRepository.clearAllLyrics()
            _currentLyrics.value = null
            emitToast(if (count > 0) "Cleared $count cached lyric file(s)." else "No cached lyrics to clear.")
        }
    }

    fun clearAllFetchedCovers() {
        viewModelScope.launch {
            val count = coverArtFetcher.clearAllFetchedCovers()
            _artworkRevisions.value = _artworkRevisions.value.mapValues { it.value + 1 }
            _currentCoverBytes.value = null
            emitToast(if (count > 0) "Cleared $count fetched cover(s)." else "No fetched covers to clear.")
        }
    }

    fun markSeenSplash() {
        viewModelScope.launch { repository.preferencesRepository.setHasSeenSplash(true) }
    }

    fun markSeenMissingCoverPrompt() {
        viewModelScope.launch { repository.preferencesRepository.setHasSeenMissingCoverPrompt(true) }
    }

    fun markSeenMissingLyricsPrompt() {
        viewModelScope.launch { repository.preferencesRepository.setHasSeenMissingLyricsPrompt(true) }
    }

    /**
     * Toggles opt-in YouTube cover fallback. Turning it ON clears all remembered "no cover"
     * markers (without starting any search) and shows the one-time notice if not yet shown.
     */
    fun setYoutubeCoverFallback(enabled: Boolean) {
        viewModelScope.launch {
            val current = repository.preferencesRepository.current()
            repository.preferencesRepository.setYoutubeCoverFallbackEnabled(enabled)
            if (enabled) {
                coverArtFetcher.clearAllNoCoverMarkers()
                if (!current.hasSeenYoutubeFallbackPrompt) {
                    _showYoutubeFallbackDialog.value = true
                }
            }
        }
    }

    fun dismissYoutubeFallbackPrompt() {
        _showYoutubeFallbackDialog.value = false
        viewModelScope.launch {
            repository.preferencesRepository.setHasSeenYoutubeFallbackPrompt(true)
        }
    }

    fun toggleFavoriteVideo(videoId: String) {
        viewModelScope.launch {
            val added = repository.preferencesRepository.toggleFavoriteVideo(videoId)
            emitToast(if (added) "Added video to favourites." else "Removed from favourites.")
        }
    }

    fun saveSongsScroll(index: Int, offset: Int) {
        viewModelScope.launch { repository.preferencesRepository.saveSongsScroll(index, offset) }
    }

    fun saveAlbumsScroll(index: Int, offset: Int) {
        viewModelScope.launch { repository.preferencesRepository.saveAlbumsScroll(index, offset) }
    }

    fun saveArtistsScroll(index: Int, offset: Int) {
        viewModelScope.launch { repository.preferencesRepository.saveArtistsScroll(index, offset) }
    }

    fun saveVideosScroll(index: Int, offset: Int) {
        viewModelScope.launch { repository.preferencesRepository.saveVideosScroll(index, offset) }
    }

    fun removeSavedAudioFolder(treeUri: String) {
        viewModelScope.launch {
            repository.removeSavedAudioFolder(treeUri)
            emitToast("Audio folder removed.")
        }
    }

    // Permissions & Quiet Startup Delta Sync vs Explicit Rescan
    fun quietSyncOnStartup(audioGranted: Boolean, videoGrantedOrPartial: Boolean, videoPartialOnly: Boolean = false) {
        _hasAudioPermission.value = audioGranted
        _hasVideoPermission.value = videoGrantedOrPartial
        _partialVideoPermission.value = videoPartialOnly

        if (!quietAudioSyncedOnce) {
            quietAudioSyncedOnce = true
            viewModelScope.launch {
                // Wait for Room cached emission so UI paints immediately before any background delta sync
                _isLibraryLoaded.first { it }
                yield()
                if (audioGranted) {
                    val scanned = runCatching { repository.reconcileDeviceAudioDelta() }.getOrDefault(emptyList())
                    if (scanned.any { it.albumArtUri.isNullOrBlank() }) {
                        viewModelScope.launch(Dispatchers.IO) {
                            runCatching { repository.fillMissingArtworkInBackground(scanned) }
                        }
                    }
                }
                if (repository.preferencesRepository.current().savedAudioTreeUris.isNotEmpty()) {
                    runCatching { repository.reconcileSavedAudioTreesDelta() }
                }
            }
        }
        if ((videoGrantedOrPartial || preferences.value.savedVideoTreeUris.isNotEmpty()) && !quietVideoSyncedOnce) {
            quietVideoSyncedOnce = true
            viewModelScope.launch {
                _isLibraryLoaded.first { it }
                yield()
                runCatching { repository.reconcileDeviceVideosDelta() }
            }
        }
    }

    fun onAudioPermissionResult(granted: Boolean) {
        _hasAudioPermission.value = granted
        if (granted) rescanDeviceMusic()
    }

    fun rescanDeviceMusic() {
        viewModelScope.launch {
            _isScanning.value = true
            val found = repository.reconcileDeviceAudioDelta()
            _hiddenTrackUris.value = emptySet()
            _isScanning.value = false
            emitToast(
                if (found.isEmpty()) "No local music files found yet."
                else "Indexed ${found.size} local ${if (found.size == 1) "song" else "songs"}."
            )
            if (found.any { it.albumArtUri.isNullOrBlank() }) {
                viewModelScope.launch(Dispatchers.IO) {
                    runCatching { repository.fillMissingArtworkInBackground(found) }
                }
            }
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
            val found = repository.reconcileDeviceVideosDelta()
            emitToast(
                if (found.isEmpty()) "No local videos found."
                else "Indexed ${found.size} ${if (found.size == 1) "video" else "videos"}."
            )
        }
    }

    fun importVideoFolder(treeUri: Uri) {
        viewModelScope.launch {
            _isScanning.value = true
            val report = repository.importVideoFolder(treeUri)
            _isScanning.value = false
            val folderTag = if (report.folderName.isNotBlank()) " in ${report.folderName}" else ""
            val msg = if (report.importedCount > 0) {
                "Added ${report.importedCount} ${if (report.importedCount == 1) "video" else "videos"}$folderTag."
            } else {
                "No supported video files found$folderTag."
            }
            emitToast(msg)
        }
    }

    fun removeSavedVideoFolder(treeUri: String) {
        viewModelScope.launch {
            repository.removeSavedVideoFolder(treeUri)
            emitToast("Video folder removed.")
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
        if (videoSnapshot.value.activeVideo?.id == videoId) {
            closeVideoPlayer()
        }
        viewModelScope.launch {
            repository.deleteVideo(videoId)
            emitToast("Video removed from library.")
        }
    }

    fun deleteVideoFile(video: VideoItem) {
        if (videoSnapshot.value.activeVideo?.id == video.id) {
            closeVideoPlayer()
        }
        viewModelScope.launch {
            when (val res = repository.deleteVideoFile(video)) {
                is TempoRepository.VideoFileDeleteResult.Deleted -> {
                    emitToast("Deleted \"${video.title}\".")
                }
                is TempoRepository.VideoFileDeleteResult.NeedsUserConsent -> {
                    _pendingDeleteVideoConsent.value = res.intentSender to res.videoId
                }
                is TempoRepository.VideoFileDeleteResult.Failed -> {
                    emitToast("Could not delete file. Check storage permissions.")
                }
            }
        }
    }

    fun onDeleteVideoConsentResult(granted: Boolean) {
        val pending = _pendingDeleteVideoConsent.value
        _pendingDeleteVideoConsent.value = null
        if (pending == null) return
        if (granted) {
            viewModelScope.launch {
                repository.deleteVideo(pending.second)
                emitToast("Video deleted.")
            }
        } else {
            emitToast("Video delete cancelled.")
        }
    }

    fun deleteTrack(track: Track) {
        viewModelScope.launch {
            if (track.isImportedSaf) {
                repository.removeImportedAudio(track.uri)
                emitToast("Removed \"${track.title}\" from library.")
            } else {
                _hiddenTrackUris.value = _hiddenTrackUris.value + track.uri
                emitToast("Hidden \"${track.title}\" from Tempo. Rescan anytime to restore.")
            }
        }
    }

    suspend fun loadTrackDetails(track: Track): TrackDetailsInfo = repository.getTrackDetails(track)

    suspend fun prepareShareUri(track: Track): Uri? = repository.prepareShareableUri(track)

    // Music Playback Controls
    fun playTrackList(tracks: List<Track>, startIndex: Int, preserveExplicitOrder: Boolean = false) {
        if (tracks.isEmpty()) return
        PlaybackEngineBridge.clearSavedMusicState()
        if (videoSnapshot.value.activeVideo != null) {
            closeVideoPlayer()
        }
        ensureServiceBound()
        intelligenceStore.indexTracks(tracks)
        PlaybackEngineBridge.playTracks(
            tracks = tracks,
            startIndex = startIndex,
            autoPlay = true,
            preserveExplicitOrder = preserveExplicitOrder
        )
    }

    fun togglePlayPause() {
        ensureServiceBound()
        PlaybackEngineBridge.togglePlayPause()
    }

    fun seekTo(ms: Long) = PlaybackEngineBridge.seekTo(ms)
    fun seekRelative(deltaMs: Long) = PlaybackEngineBridge.seekRelative(deltaMs)
    fun skipNext() {
        ensureServiceBound()
        PlaybackEngineBridge.skipNext()
    }

    fun skipPrevious() {
        ensureServiceBound()
        PlaybackEngineBridge.skipPrevious()
    }
    fun jumpToQueueIndex(index: Int) = PlaybackEngineBridge.jumpToQueueIndex(index)
    fun removeFromQueue(index: Int) = PlaybackEngineBridge.removeFromQueue(index)
    fun moveQueueItem(from: Int, to: Int) = PlaybackEngineBridge.moveQueueItem(from, to)
    fun clearQueue() = PlaybackEngineBridge.clearQueue()

    fun enqueueNext(track: Track) {
        PlaybackEngineBridge.enqueueNext(track)
        emitToast("Queued \"${track.title}\" next.")
    }

    fun addTracksToQueue(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        PlaybackEngineBridge.enqueueMultipleNext(tracks)
        emitToast("Added ${tracks.size} ${if (tracks.size == 1) "song" else "songs"} to Up Next.")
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

    // Standalone Notification-Free Video Controls
    fun playVideo(video: VideoItem, resumeFromLast: Boolean = true) {
        _nowPlayingExpanded.value = false
        _showAudioModSheet.value = false
        _showEqualizerSheet.value = false
        _showQueueSheet.value = false
        PlaybackEngineBridge.clearForVideoPlayback()
        videoController.playVideo(video, resumeFromLast = resumeFromLast)
        _videoExpanded.value = true
    }

    fun minimizeVideoPlayer() {
        if (videoSnapshot.value.activeVideo != null) {
            _videoExpanded.value = false
        }
    }

    fun expandVideoPlayer() {
        if (videoSnapshot.value.activeVideo != null) {
            _videoExpanded.value = true
        }
    }

    fun closeVideoPlayer() {
        videoController.stopAndClear()
        _videoExpanded.value = false
        if (PlaybackEngineBridge.restoreSavedMusicAfterVideo()) {
            ensureServiceBound()
        }
    }

    fun pauseVideoIfPlaying() = videoController.pauseIfPlaying()
    fun toggleVideoPlayPause() = videoController.togglePlayPause()
    fun seekVideoTo(positionMs: Long) = videoController.seekTo(positionMs)
    fun seekVideoRelative(deltaMs: Long) = videoController.seekRelative(deltaMs)
    fun setVideoSpeed(speed: Float) = videoController.setSpeed(speed)
    fun setVideoRepeatOne(enabled: Boolean) = videoController.setRepeatOne(enabled)
    fun selectVideoAudioTrack(option: VideoTrackOption) = videoController.selectAudioTrack(option)
    fun selectVideoSubtitleTrack(option: VideoTrackOption?) = videoController.selectSubtitleTrack(option)
    fun loadVideoExternalSubtitle(uri: Uri) = videoController.loadExternalSubtitle(uri)
    fun clearVideoError() = videoController.clearError()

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

    // Favorites & Music Playlists (single source of truth: live Room favorites set)
    fun toggleFavorite(track: Track) {
        val currentlyFav = favorites.value.contains(track.uri)
        viewModelScope.launch {
            repository.toggleFavorite(track.uri, currentlyFav)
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

    fun moveTrackInPlaylist(playlistId: Long, fromIndex: Int, toIndex: Int) {
        viewModelScope.launch { repository.moveTrackInPlaylist(playlistId, fromIndex, toIndex) }
    }

    // Video Playlists CRUD
    fun createVideoPlaylist(name: String, videoIds: List<String> = emptyList()) {
        viewModelScope.launch {
            val cover = videos.value.firstOrNull { it.id in videoIds }?.thumbnailUri
            repository.createVideoPlaylist(name, videoIds, cover)
            emitToast("Created video playlist \"$name\".")
        }
    }

    fun renameVideoPlaylist(playlistId: Long, newName: String) {
        viewModelScope.launch { repository.renameVideoPlaylist(playlistId, newName) }
    }

    fun deleteVideoPlaylist(playlistId: Long) {
        viewModelScope.launch {
            repository.deleteVideoPlaylist(playlistId)
            emitToast("Video playlist deleted.")
        }
    }

    fun addVideosToPlaylist(playlistId: Long, videoIds: List<String>) {
        if (videoIds.isEmpty()) return
        viewModelScope.launch {
            repository.addVideosToPlaylist(playlistId, videoIds)
            emitToast("Added ${videoIds.size} ${if (videoIds.size == 1) "video" else "videos"} to playlist.")
        }
    }

    fun removeVideoFromPlaylist(playlistId: Long, videoId: String) {
        viewModelScope.launch { repository.removeVideoFromPlaylist(playlistId, videoId) }
    }

    // Equalizer
    fun updateEqualizer(eq: EqualizerParams) {
        PlaybackEngineBridge.applyEqualizer(eq)
        viewModelScope.launch {
            repository.preferencesRepository.setEqualizer(eq)
        }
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

        viewModelScope.launch {
            if (match != null && preferences.value.audioModStayOn && match.id != BuiltInPresets.ID_NORMAL) {
                repository.preferencesRepository.setActiveSavedModId(match.id)
            } else {
                repository.preferencesRepository.setActiveSavedModId(null)
            }
        }
    }

    fun saveCustomMod(name: String, overwrite: Boolean = false) {
        val cleanName = name.trim()
        val paramsSnapshot = _audioModState.value.params
        viewModelScope.launch {
            val result = repository.saveCustomMod(cleanName, paramsSnapshot, overwrite = overwrite)
            result.onSuccess { id ->
                _audioModState.value = _audioModState.value.copy(
                    activePresetId = id,
                    activePresetName = cleanName,
                    isDirtyUnsaved = false
                )
                if (preferences.value.audioModStayOn) {
                    repository.preferencesRepository.setActiveSavedModId(id)
                }
                emitToast(if (overwrite) "Overwrote \"$cleanName\"." else "Saved mod \"$cleanName\".")
            }.onFailure { err ->
                if (err is TempoRepository.ModAlreadyExistsException) {
                    _pendingSaveOverwrite.value = PendingSaveModOverwrite(err.modName, paramsSnapshot)
                } else {
                    emitToast(err.message ?: "Could not save custom mod.")
                }
            }
        }
    }

    fun confirmOverwriteSaveCustomMod() {
        val pending = _pendingSaveOverwrite.value ?: return
        _pendingSaveOverwrite.value = null
        viewModelScope.launch {
            repository.saveCustomMod(pending.name, pending.params, overwrite = true)
                .onSuccess { id ->
                    _audioModState.value = _audioModState.value.copy(
                        activePresetId = id,
                        activePresetName = pending.name,
                        isDirtyUnsaved = false
                    )
                    if (preferences.value.audioModStayOn) {
                        repository.preferencesRepository.setActiveSavedModId(id)
                    }
                    emitToast("Overwrote \"${pending.name}\".")
                }
                .onFailure { err ->
                    emitToast(err.message ?: "Could not overwrite custom mod.")
                }
        }
    }

    fun cancelOverwriteSaveCustomMod() {
        _pendingSaveOverwrite.value = null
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

    fun exportTempModJson(preset: AudioModPreset): String = TempModCodec.encode(preset.name, preset.params)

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
            repository.importTempModJson(pending.rawJson, overwrite = true)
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

    // Settings Controls & Custom Background Live Preview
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

    fun previewCustomBackground(sourceUri: Uri) {
        _pendingCustomBgPreviewUri.value = sourceUri
    }

    fun dismissCustomBgPreview() {
        _pendingCustomBgPreviewUri.value = null
    }

    fun confirmCustomBgPreview(sourceUri: Uri, blurRadius: Float) {
        _pendingCustomBgPreviewUri.value = null
        viewModelScope.launch {
            val saved = repository.saveCustomBackgroundImage(sourceUri)
            if (saved != null) {
                repository.preferencesRepository.setCustomBackgroundBlur(blurRadius)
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

    fun setVisualizerStrength(strength: Float) {
        viewModelScope.launch { repository.preferencesRepository.setVisualizerStrength(strength) }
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

    fun setSeekBarStyle(style: SeekBarStyle) {
        viewModelScope.launch {
            repository.preferencesRepository.setSeekBarStyle(style)
            if (style == SeekBarStyle.WAVEFORM) {
                val uri = playback.value.currentTrack?.uri ?: return@launch
                if (_currentWaveformPeaks.value == null) {
                    val cached = withContext(Dispatchers.IO) {
                        intelligenceStore.loadWaveformForUri(uri)
                    }
                    if (cached != null) {
                        if (playback.value.currentTrack?.uri == uri) {
                            _currentWaveformPeaks.value = cached
                        }
                    } else {
                        intelligenceStore.ensureWaveformForUri(uri)
                    }
                }
            }
        }
    }

    fun setWaveformPrefetchEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.preferencesRepository.setWaveformPrefetchEnabled(enabled)
            if (enabled) {
                com.example.intelligence.WaveformPrefetchWorker.enqueue(getApplication(), replace = true)
            } else {
                com.example.intelligence.WaveformPrefetchWorker.cancel(getApplication())
                intelligenceStore.updateWaveformPrefetchProgress(
                    intelligenceStore.waveformPrefetchProgress.value.copy(
                        isRunning = false,
                        pauseReason = "Off"
                    )
                )
            }
        }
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
        videoController.release()
        controllerFuture?.let { MediaController.releaseFuture(it) }
        super.onCleared()
    }
}
