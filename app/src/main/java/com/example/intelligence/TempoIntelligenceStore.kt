package com.example.intelligence

import android.content.Context
import com.example.data.local.PreferencesRepository
import com.example.data.local.TempoDatabase
import com.example.data.model.Track
import com.example.diagnostics.TempoDiag
import com.example.playback.PlaybackEngineBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

data class WaveformPrefetchProgress(
    val cachedCount: Int = 0,
    val totalCount: Int = 0,
    val isRunning: Boolean = false,
    val pauseReason: String? = null
)

/**
 * Process-scoped intelligence & playback persistence store backed by Application context.
 *
 * Keeps:
 * - Persisted URI <-> contentHash mappings (with file size/mtime fingerprints) so stats survive
 *   restarts and unchanged files are not re-decoded unnecessarily, while replaced files are detected.
 * - Migration from fallback hashes to real content hashes (stats + vibe graph edges).
 * - O(1) URI-keyed track index replacing repeated linear scans in playback callbacks.
 * - Service-independent persistence for listen outcomes, vibe transitions, and video positions.
 */
class TempoIntelligenceStore private constructor(private val appContext: Context) {

    private val prefsRepo = PreferencesRepository(appContext)
    private val dao = TempoDatabase.getInstance(appContext).tempoDao()
    private val spectrumCache = SpectrumCache(File(appContext.cacheDir, "spectrum_cache"))
    private val waveformCache = WaveformCache(File(appContext.cacheDir, "waveform_cache"))
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val statsMutex = Mutex()
    private val loadMutex = Mutex()
    private val decodeSemaphore = Semaphore(1)

    private val _smartStats = MutableStateFlow(SmartStatsSnapshot())
    val smartStats: StateFlow<SmartStatsSnapshot> = _smartStats.asStateFlow()

    private val _scannerStatusText = MutableStateFlow("")
    val scannerStatusText: StateFlow<String> = _scannerStatusText.asStateFlow()

    private val _waveformPrefetchProgress = MutableStateFlow(WaveformPrefetchProgress())
    val waveformPrefetchProgress: StateFlow<WaveformPrefetchProgress> = _waveformPrefetchProgress.asStateFlow()

    private val tracksByUri = ConcurrentHashMap<String, Track>()
    private val uriToContentHash = ConcurrentHashMap<String, String>()
    private val liveLastPlayedMsByUri = ConcurrentHashMap<String, Long>()
    private val inFlightUris = ConcurrentHashMap.newKeySet<String>()
    private val waveformDecodeSemaphore = Semaphore(1)
    private val highPriorityWaveformWaiting = java.util.concurrent.atomic.AtomicInteger(0)

    @Volatile
    var onAnalysisUpdated: ((uri: String, entry: AudioAnalysisEntry) -> Unit)? = null

    @Volatile
    var currentPlayingUri: String? = null

    @Volatile
    var nextQueuedUri: String? = null

    @Volatile
    private var loaded = false
    private var backgroundScanJob: Job? = null
    private var backgroundScanCancelled: AtomicBoolean = AtomicBoolean(false)
    private var priorityScanJob: Job? = null
    private var priorityScanCancelled: AtomicBoolean = AtomicBoolean(false)
    private var waveformJob: Job? = null
    private var waveformJobCancelled: AtomicBoolean = AtomicBoolean(false)
    private var lastWaveformUri: String? = null
    private var lastScannedLibrarySignature: Int = 0
    private var lastPriorityPair: Pair<String?, String?> = null to null

    init {
        scope.launch {
            ensureLoaded()
        }
    }

    suspend fun ensureLoaded() {
        if (loaded) return
        loadMutex.withLock {
            if (loaded) return
            val savedJson = runCatching { prefsRepo.smartStatsJson.first() }.getOrNull()
            val decoded = SmartStatsCodec.decode(savedJson)
            decoded.uriMappings.forEach { (uri, mapping) ->
                if (mapping.contentHash.isNotBlank()) {
                    uriToContentHash[uri] = mapping.contentHash
                }
            }
            _smartStats.value = decoded
            loaded = true
        }
    }

    fun indexTracks(tracks: Collection<Track>) {
        for (track in tracks) {
            tracksByUri[track.uri] = track
        }
    }

    fun trackByUri(uri: String): Track? = tracksByUri[uri]

    fun hashForTrack(track: Track): String {
        return uriToContentHash[track.uri] ?: SmartStatsEngine.fallbackContentHash(track)
    }

    fun hashForUri(uri: String): String? {
        uriToContentHash[uri]?.let { return it }
        val track = tracksByUri[uri] ?: return null
        return SmartStatsEngine.fallbackContentHash(track)
    }

    fun analysisForUri(uri: String): AudioAnalysisEntry? {
        val hash = hashForUri(uri) ?: return null
        return _smartStats.value.analysisByHash[hash]
    }

    fun loadSpectrumForUri(uri: String): SpectrumData? {
        val analysis = analysisForUri(uri) ?: return null
        val key = analysis.spectrumKey ?: return null
        return spectrumCache.load(key)
    }

    fun loadWaveformForUri(uri: String): FloatArray? {
        val analysis = analysisForUri(uri)
        val explicitKey = analysis?.waveformKey
        if (!explicitKey.isNullOrBlank()) {
            waveformCache.load(explicitKey)?.let { return it }
        }
        val mapping = _smartStats.value.uriMappings[uri] ?: return null
        val derivedKey = WaveformCache.buildCacheKey(
            uri = uri,
            sizeBytes = mapping.sizeBytes,
            lastModifiedMs = mapping.lastModifiedMs
        )
        return waveformCache.load(derivedKey)
    }

    fun allIndexedTracks(): List<Track> = tracksByUri.values.toList()

    fun updateWaveformPrefetchProgress(progress: WaveformPrefetchProgress) {
        _waveformPrefetchProgress.value = progress
    }

    fun isWaveformCached(track: Track): Boolean {
        val analysis = analysisForUri(track.uri)
        val explicitKey = analysis?.waveformKey
        if (!explicitKey.isNullOrBlank() && waveformCache.exists(explicitKey)) {
            return true
        }
        val mapping = _smartStats.value.uriMappings[track.uri]
        if (mapping != null) {
            val derivedKey = WaveformCache.buildCacheKey(
                uri = track.uri,
                sizeBytes = mapping.sizeBytes,
                lastModifiedMs = mapping.lastModifiedMs
            )
            if (waveformCache.exists(derivedKey)) return true
        }
        val fingerprint = AudioContextIntelligence.readFileFingerprint(appContext, track.uri)
        val fpKey = WaveformCache.buildCacheKey(
            uri = track.uri,
            sizeBytes = fingerprint.sizeBytes,
            lastModifiedMs = fingerprint.lastModifiedMs
        )
        return waveformCache.exists(fpKey)
    }

    /**
     * Decodes a track's waveform peaks only (no FFT/loudness/silence), caching to disk.
     * Used by `WaveformPrefetchWorker` at low priority and by `ensureWaveformForUri` at
     * slightly reduced normal priority for the active song.
     */
    suspend fun decodeAndCacheWaveformOnly(
        track: Track,
        lowPriority: Boolean,
        isCancelled: () -> Boolean,
        onPartial: ((FloatArray) -> Unit)? = null
    ): FloatArray? {
        if (isCancelled()) return null
        val fingerprint = AudioContextIntelligence.readFileFingerprint(appContext, track.uri)
        val cacheKey = WaveformCache.buildCacheKey(
            uri = track.uri,
            sizeBytes = fingerprint.sizeBytes,
            lastModifiedMs = fingerprint.lastModifiedMs
        )
        waveformCache.load(cacheKey)?.let { cached ->
            return cached
        }
        val effectiveCancelled: () -> Boolean = if (lowPriority) {
            { isCancelled() || highPriorityWaveformWaiting.get() > 0 }
        } else {
            isCancelled
        }
        val peaks = waveformDecodeSemaphore.withPermit {
            if (effectiveCancelled()) return@withPermit null
            // Re-check disk cache after acquiring slot
            waveformCache.load(cacheKey)?.let { return@withPermit it }
            AudioContextIntelligence.decodeWaveformPeaksOnly(
                context = appContext,
                trackTitle = track.title,
                uriString = track.uri,
                hintDurationMs = track.durationMs,
                lowPriority = lowPriority,
                isCancelled = effectiveCancelled,
                onPartial = onPartial
            )?.also { decoded ->
                waveformCache.save(cacheKey, decoded)
            }
        }
        if (peaks != null) {
            val existingMapping = _smartStats.value.uriMappings[track.uri]
            val existingHash = existingMapping?.contentHash ?: uriToContentHash[track.uri]
            if (existingHash != null) {
                val existingEntry = _smartStats.value.analysisByHash[existingHash]
                if (existingEntry != null && (!existingEntry.hasWaveform || existingEntry.waveformKey != cacheKey)) {
                    mutateSmartStats(persist = false) { snap ->
                        val cur = snap.analysisByHash[existingHash] ?: return@mutateSmartStats snap
                        snap.copy(
                            analysisByHash = snap.analysisByHash + (
                                existingHash to cur.copy(hasWaveform = true, waveformKey = cacheKey)
                                )
                        )
                    }
                }
            }
            PlaybackEngineBridge.notifyPartialWaveform(track.uri, peaks)
            PlaybackEngineBridge.notifyTrackAnalyzed(track.uri)
        }
        return peaks
    }

    /**
     * Immediately generates the waveform for the requested URI using a lightweight peaks-only
     * decode at normal-slightly-reduced priority, publishing ~15 partial snapshots as it loads.
     * Cancels any stale waveform decode from a previous track via per-job cancellation token.
     */
    fun ensureWaveformForUri(uri: String) {
        if (uri.isBlank()) return
        if (lastWaveformUri == uri && waveformJob?.isActive == true) return
        lastWaveformUri = uri
        waveformJobCancelled.set(true)
        waveformJob?.cancel()
        val myCancelled = AtomicBoolean(false)
        waveformJobCancelled = myCancelled

        waveformJob = scope.launch {
            val thisJob = coroutineContext[Job]
            ensureLoaded()
            if (myCancelled.get() || thisJob?.isActive == false) return@launch
            loadWaveformForUri(uri)?.let { cached ->
                PlaybackEngineBridge.notifyPartialWaveform(uri, cached)
                PlaybackEngineBridge.notifyTrackAnalyzed(uri)
            } ?: run {
                val track = tracksByUri[uri] ?: return@launch
                highPriorityWaveformWaiting.incrementAndGet()
                try {
                    decodeAndCacheWaveformOnly(
                        track = track,
                        lowPriority = false,
                        isCancelled = { myCancelled.get() || thisJob?.isActive == false },
                        onPartial = { partial ->
                            if (!myCancelled.get() && thisJob?.isActive != false) {
                                PlaybackEngineBridge.notifyPartialWaveform(uri, partial)
                            }
                        }
                    )
                } finally {
                    highPriorityWaveformWaiting.decrementAndGet()
                }
            }
            // Warm the next queued track immediately after the current track finishes so its waveform
            // is already cached before playback transitions.
            val nextUri = nextQueuedUri
            if (!myCancelled.get() && thisJob?.isActive != false && !nextUri.isNullOrBlank() && nextUri != uri) {
                val nextTrack = tracksByUri[nextUri]
                if (nextTrack != null && loadWaveformForUri(nextUri) == null) {
                    decodeAndCacheWaveformOnly(
                        track = nextTrack,
                        lowPriority = false,
                        isCancelled = { myCancelled.get() || thisJob?.isActive == false }
                    )
                }
            }
        }
    }

    fun normalizationGainForUri(uri: String): Float {
        val analysis = analysisForUri(uri) ?: return 1f
        return AudioContextIntelligence.dbToLinearGain(analysis.gainDbOffset)
    }

    fun isTailQuietForUri(uri: String): Boolean {
        return analysisForUri(uri)?.tailIsQuiet ?: false
    }

    /**
     * Prioritizes single-pass analysis of the currently playing track first, then the next
     * queued track, cancelling stale priority work if playback switches again.
     * Captures each job's OWN cancellation token so it never checks a newer job's state.
     */
    fun prioritizeTracks(currentUri: String?, nextUri: String?) {
        currentPlayingUri = currentUri
        nextQueuedUri = nextUri
        val pair = currentUri to nextUri
        if (pair == lastPriorityPair && priorityScanJob?.isActive == true) return
        lastPriorityPair = pair
        priorityScanCancelled.set(true)
        priorityScanJob?.cancel()
        val myCancelled = AtomicBoolean(false)
        priorityScanCancelled = myCancelled
        if (currentUri.isNullOrBlank() && nextUri.isNullOrBlank()) return

        priorityScanJob = scope.launch {
            val thisJob = coroutineContext[Job]
            ensureLoaded()
            // Avoid launching a competing MediaCodec decoder while the active track's waveform
            // peaks-only pass is still running; let the user see bars first.
            val activeWaveform = waveformJob
            if (activeWaveform != null && activeWaveform.isActive) {
                runCatching { activeWaveform.join() }
            }
            val targets = listOfNotNull(currentUri, nextUri).distinct()
            for (uri in targets) {
                if (myCancelled.get() || thisJob?.isActive == false) break
                val track = tracksByUri[uri] ?: continue
                val mood = TrackMetadataIntelligence.classifyMood(track)
                val analyzed = analyzeAndCommitSingleTrack(
                    track = track,
                    mood = mood,
                    isCancelled = { myCancelled.get() || thisJob?.isActive == false }
                )
                if (analyzed != null && !myCancelled.get()) {
                    onAnalysisUpdated?.invoke(track.uri, analyzed)
                }
            }
        }
    }

    private suspend fun analyzeAndCommitSingleTrack(
        track: Track,
        mood: SmartMoodCategory,
        requireWaveform: Boolean = false,
        isCancelled: () -> Boolean
    ): AudioAnalysisEntry? {
        val snapNow = _smartStats.value
        val fingerprint = AudioContextIntelligence.readFileFingerprint(appContext, track.uri)
        val cacheKey = SpectrumCache.buildCacheKey(
            uri = track.uri,
            sizeBytes = fingerprint.sizeBytes,
            lastModifiedMs = fingerprint.lastModifiedMs
        )
        val cachedMapping = snapNow.uriMappings[track.uri]
        val cachedAnalysis = cachedMapping?.let { snapNow.analysisByHash[it.contentHash] }
        val mappingValid = SmartStatsEngine.isCachedMappingValid(
            mapping = cachedMapping,
            analysis = cachedAnalysis,
            currentSizeBytes = fingerprint.sizeBytes,
            currentLastModifiedMs = fingerprint.lastModifiedMs
        )
        val waveformReady = !requireWaveform ||
            cachedAnalysis?.hasWaveform == true ||
            waveformCache.exists(cachedAnalysis?.waveformKey ?: cacheKey)
        if (mappingValid && waveformReady) {
            uriToContentHash[track.uri] = cachedMapping!!.contentHash
            return cachedAnalysis
        }
        if (!inFlightUris.add(track.uri)) return null
        try {
            val result = decodeSemaphore.withPermit {
                TempoDiag.d("priority analysis acquire decode slot track=${track.title}")
                AudioContextIntelligence.analyzeTrackSinglePass(
                    context = appContext,
                    track = track,
                    mood = mood,
                    spectrumKey = cacheKey,
                    waveformKey = cacheKey,
                    isCancelled = isCancelled
                )
            } ?: return null
            val (hash, payload) = result
            if (payload.spectrum != null) {
                spectrumCache.save(cacheKey, payload.spectrum)
            }
            if (payload.waveformPeaks != null) {
                waveformCache.save(cacheKey, payload.waveformPeaks)
            }
            val entry = payload.entry
            uriToContentHash[track.uri] = hash
            val fallback = SmartStatsEngine.fallbackContentHash(track)
            val mapping = UriHashMapping(
                uri = track.uri,
                contentHash = hash,
                sizeBytes = fingerprint.sizeBytes,
                lastModifiedMs = fingerprint.lastModifiedMs
            )
            mutateSmartStats { snap ->
                var next = snap.copy(
                    analysisByHash = snap.analysisByHash + (hash to entry),
                    uriMappings = snap.uriMappings + (track.uri to mapping)
                )
                if (fallback != hash) {
                    next = SmartStatsEngine.migrateFallbackHash(next, fallback, hash)
                }
                next
            }
            return entry
        } finally {
            inFlightUris.remove(track.uri)
        }
    }

    fun recordTrackStarted(uri: String, nowMs: Long = System.currentTimeMillis()) {
        if (uri.isBlank()) return
        liveLastPlayedMsByUri[uri] = maxOf(liveLastPlayedMsByUri[uri] ?: 0L, nowMs)
        scope.launch {
            ensureLoaded()
            val hash = hashForUri(uri) ?: return@launch
            mutateSmartStats { snapshot ->
                SmartStatsEngine.recordTrackStarted(
                    snapshot = snapshot,
                    contentHash = hash,
                    nowMs = nowMs
                )
            }
        }
    }

    fun lastPlayedMsForTrack(track: Track): Long {
        val live = liveLastPlayedMsByUri[track.uri] ?: 0L
        val hash = hashForTrack(track)
        val persisted = _smartStats.value.statsByHash[hash]?.lastPlayedMs ?: 0L
        return maxOf(live, persisted)
    }

    fun recordListenOutcome(
        uri: String,
        listenedMs: Long,
        durationMs: Long,
        isManualSkip: Boolean
    ) {
        if (durationMs <= 0L) return
        val nowMs = System.currentTimeMillis()
        liveLastPlayedMsByUri[uri] = maxOf(liveLastPlayedMsByUri[uri] ?: 0L, nowMs)
        val ratio = (listenedMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        scope.launch {
            ensureLoaded()
            val hash = hashForUri(uri) ?: return@launch
            mutateSmartStats { snapshot ->
                SmartStatsEngine.recordListenOutcome(
                    snapshot = snapshot,
                    contentHash = hash,
                    listenRatio = ratio,
                    nowMs = nowMs,
                    manualOutroSkip = isManualSkip
                )
            }
        }
    }

    fun recordTransition(fromUri: String, toUri: String) {
        if (fromUri == toUri) return
        scope.launch {
            ensureLoaded()
            val fromHash = hashForUri(fromUri) ?: return@launch
            val toHash = hashForUri(toUri) ?: return@launch
            mutateSmartStats { snapshot ->
                SmartStatsEngine.recordVibeTransition(
                    snapshot = snapshot,
                    fromHash = fromHash,
                    toHash = toHash
                )
            }
        }
    }

    fun saveVideoPosition(videoId: String, positionMs: Long) {
        scope.launch {
            dao.updateVideoPosition(videoId, positionMs.coerceAtLeast(0L))
        }
    }

    suspend fun saveVideoPositionNow(videoId: String, positionMs: Long) {
        dao.updateVideoPosition(videoId, positionMs.coerceAtLeast(0L))
    }

    fun scheduleLibraryScan(library: List<StackedTrack>) {
        if (library.isEmpty()) {
            _scannerStatusText.value = "Waiting for local music"
            return
        }
        indexTracks(library.map { it.primary })

        val sig = library.fold(17) { acc, item -> 31 * acc + item.primary.uri.hashCode() }
        if (sig == lastScannedLibrarySignature && backgroundScanJob?.isActive == true) return
        lastScannedLibrarySignature = sig

        backgroundScanCancelled.set(true)
        backgroundScanJob?.cancel()
        val myBgCancelled = AtomicBoolean(false)
        backgroundScanCancelled = myBgCancelled
        backgroundScanJob = scope.launch {
            val myBgJob = coroutineContext[Job]
            ensureLoaded()

            // Immediately migrate any pre-existing fallback-hash records whose real hash is already known
            val initialSnapshot = _smartStats.value
            val immediateMigrations = mutableListOf<Pair<String, String>>()
            for (item in library) {
                val track = item.primary
                val realHash = uriToContentHash[track.uri] ?: continue
                val fallback = SmartStatsEngine.fallbackContentHash(track)
                if (fallback != realHash && (
                        initialSnapshot.statsByHash.containsKey(fallback) ||
                            initialSnapshot.vibeEdges.containsKey(fallback) ||
                            initialSnapshot.vibeEdges.values.any { it.containsKey(fallback) }
                        )
                ) {
                    immediateMigrations.add(fallback to realHash)
                }
            }
            if (immediateMigrations.isNotEmpty()) {
                mutateSmartStats { snap ->
                    var current = snap
                    for ((fb, real) in immediateMigrations) {
                        current = SmartStatsEngine.migrateFallbackHash(current, fb, real)
                    }
                    current
                }
            }

            var analyzedCount = 0
            val pendingAnalysis = HashMap<String, AudioAnalysisEntry>()
            val pendingMappings = HashMap<String, UriHashMapping>()
            val pendingMigrations = mutableListOf<Pair<String, String>>()

            for (item in library) {
                val track = item.primary
                val snapNow = _smartStats.value
                val fingerprint = AudioContextIntelligence.readFileFingerprint(appContext, track.uri)
                val cachedMapping = snapNow.uriMappings[track.uri]
                val cachedAnalysis = cachedMapping?.let {
                    snapNow.analysisByHash[it.contentHash] ?: pendingAnalysis[it.contentHash]
                }

                if (SmartStatsEngine.isCachedMappingValid(
                        mapping = cachedMapping,
                        analysis = cachedAnalysis,
                        currentSizeBytes = fingerprint.sizeBytes,
                        currentLastModifiedMs = fingerprint.lastModifiedMs
                    )
                ) {
                    uriToContentHash[track.uri] = cachedMapping!!.contentHash
                    analyzedCount++
                    continue
                }

                while (PlaybackEngineBridge.isPlaybackActiveForAnalysis() && !myBgCancelled.get() && myBgJob?.isActive != false) {
                    _scannerStatusText.value = "Paused during playback ($analyzedCount / ${library.size})"
                    delay(750L)
                }
                if (myBgCancelled.get() || myBgJob?.isActive == false) break

                if (!AudioContextIntelligence.canRunHeavyBackgroundScan(appContext)) {
                    _scannerStatusText.value =
                        AudioContextIntelligence.scannerStatusLabel(appContext, analyzedCount, library.size)
                    break
                }

                if (!inFlightUris.add(track.uri)) {
                    continue
                }
                val result = try {
                    val spectrumKey = SpectrumCache.buildCacheKey(
                        uri = track.uri,
                        sizeBytes = fingerprint.sizeBytes,
                        lastModifiedMs = fingerprint.lastModifiedMs
                    )
                    decodeSemaphore.withPermit {
                        if (PlaybackEngineBridge.isPlaybackActiveForAnalysis() || myBgCancelled.get() || myBgJob?.isActive == false) {
                            TempoDiag.d("background scan yielding mid-slot track=${track.title}")
                            return@withPermit null
                        }
                        TempoDiag.d("background scan decode start track=${track.title}")
                        AudioContextIntelligence.analyzeTrackSinglePass(
                            context = appContext,
                            track = track,
                            mood = item.mood,
                            spectrumKey = spectrumKey,
                            waveformKey = spectrumKey,
                            isCancelled = {
                                myBgCancelled.get() || myBgJob?.isActive == false || PlaybackEngineBridge.isPlaybackActiveForAnalysis()
                            }
                        )?.also { (_, payload) ->
                            if (payload.spectrum != null) {
                                spectrumCache.save(spectrumKey, payload.spectrum)
                            }
                            if (payload.waveformPeaks != null) {
                                waveformCache.save(spectrumKey, payload.waveformPeaks)
                            }
                        }
                    }
                } finally {
                    inFlightUris.remove(track.uri)
                } ?: continue

                val (hash, payload) = result
                val entry = payload.entry
                uriToContentHash[track.uri] = hash
                pendingAnalysis[hash] = entry
                pendingMappings[track.uri] = UriHashMapping(
                    uri = track.uri,
                    contentHash = hash,
                    sizeBytes = fingerprint.sizeBytes,
                    lastModifiedMs = fingerprint.lastModifiedMs
                )
                val fallback = SmartStatsEngine.fallbackContentHash(track)
                if (fallback != hash) {
                    pendingMigrations.add(fallback to hash)
                }
                onAnalysisUpdated?.invoke(track.uri, entry)
                analyzedCount++

                if (pendingAnalysis.size >= 10) {
                    commitScanBatch(pendingAnalysis, pendingMappings, pendingMigrations)
                    _scannerStatusText.value =
                        AudioContextIntelligence.scannerStatusLabel(appContext, analyzedCount, library.size)
                }
                delay(80L)
            }

            if (pendingAnalysis.isNotEmpty() || pendingMappings.isNotEmpty() || pendingMigrations.isNotEmpty()) {
                commitScanBatch(pendingAnalysis, pendingMappings, pendingMigrations)
            }
            _scannerStatusText.value =
                AudioContextIntelligence.scannerStatusLabel(appContext, analyzedCount, library.size)
        }
    }

    private suspend fun commitScanBatch(
        pendingAnalysis: MutableMap<String, AudioAnalysisEntry>,
        pendingMappings: MutableMap<String, UriHashMapping>,
        pendingMigrations: MutableList<Pair<String, String>>
    ) {
        val analysisBatch = HashMap(pendingAnalysis)
        val mappingBatch = HashMap(pendingMappings)
        val migrationBatch = pendingMigrations.toList()
        pendingAnalysis.clear()
        pendingMappings.clear()
        pendingMigrations.clear()

        mutateSmartStats { snap ->
            var next = snap.copy(
                analysisByHash = snap.analysisByHash + analysisBatch,
                uriMappings = snap.uriMappings + mappingBatch
            )
            for ((fb, real) in migrationBatch) {
                next = SmartStatsEngine.migrateFallbackHash(next, fb, real)
            }
            next
        }
    }

    private suspend fun mutateSmartStats(
        persist: Boolean = true,
        transform: (SmartStatsSnapshot) -> SmartStatsSnapshot
    ) {
        statsMutex.withLock {
            val updated = transform(_smartStats.value)
            if (updated == _smartStats.value) return
            _smartStats.value = updated
            if (persist) {
                prefsRepo.saveSmartStatsJson(SmartStatsCodec.encode(updated))
            }
        }
    }

    companion object {
        @Volatile
        private var INSTANCE: TempoIntelligenceStore? = null

        fun getInstance(context: Context): TempoIntelligenceStore {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: TempoIntelligenceStore(context.applicationContext).also { INSTANCE = it }
            }
        }
    }
}
