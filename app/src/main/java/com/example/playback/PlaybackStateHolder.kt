package com.example.playback

import androidx.compose.runtime.Immutable
import androidx.media3.common.Player
import com.example.data.model.AudioModParams
import com.example.data.model.EqualizerParams
import com.example.data.model.RepeatMode
import com.example.data.model.Track
import com.example.data.model.VideoItem
import com.example.intelligence.SpectrumData
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.ConcurrentLinkedQueue

@Immutable
data class PlaybackSnapshot(
    val currentTrack: Track? = null,
    val currentVideo: VideoItem? = null,
    val queue: List<Track> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val isCrossfading: Boolean = false,
    val sleepTimerRemainingMs: Long? = null,
    val sleepTimerEndOfTrack: Boolean = false,
    val videoSpeed: Float = 1f,
    val errorMessage: String? = null
) {
    val isVideoMode: Boolean get() = currentVideo != null
    val hasActiveMedia: Boolean get() = currentTrack != null || currentVideo != null
}

@Immutable
data class SavedMusicQueueState(
    val activeQueue: List<Track>,
    val originalQueue: List<Track>,
    val currentIndex: Int,
    val positionMs: Long,
    val shuffleEnabled: Boolean,
    val repeatMode: RepeatMode
)

/**
 * Shared in-process bridge between [TempoPlaybackService] (music + notification)
 * and the Compose UI layer.
 * Note: Standalone video playback lives in [VideoPlaybackController] with ZERO
 * MediaSession notification, and invokes [clearForVideoPlayback] to clear audio.
 */
object PlaybackEngineBridge {
    private val _state = MutableStateFlow(PlaybackSnapshot())
    val state: StateFlow<PlaybackSnapshot> = _state.asStateFlow()

    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _audioEnergy = MutableStateFlow(0f)
    val audioEnergy: StateFlow<Float> = _audioEnergy.asStateFlow()

    private val _visualizerBands = MutableStateFlow(FloatArray(TempoDspMath.SimpleFftBars.BAND_COUNT))
    val visualizerBands: StateFlow<FloatArray> = _visualizerBands.asStateFlow()

    private val _crossfadeProgress = MutableStateFlow(0f)
    val crossfadeProgress: StateFlow<Float> = _crossfadeProgress.asStateFlow()

    private val _serviceReady = MutableStateFlow(false)
    val serviceReady: StateFlow<Boolean> = _serviceReady.asStateFlow()

    private val pendingCommands = ConcurrentLinkedQueue<(TempoPlaybackService) -> Unit>()

    @Volatile
    private var visualizerConsumerCount: Int = 0
    private val visualizerLock = Any()

    /** Test hook: overrides active playback check during background analysis tests. */
    @Volatile
    internal var playbackActiveCheckerForTesting: (() -> Boolean)? = null

    fun registerVisualizerConsumer(active: Boolean) {
        synchronized(visualizerLock) {
            if (active) {
                visualizerConsumerCount++
            } else {
                visualizerConsumerCount = (visualizerConsumerCount - 1).coerceAtLeast(0)
            }
        }
    }

    fun isVisualizerConsumerActive(): Boolean = visualizerConsumerCount > 0

    fun isPlaybackActiveForAnalysis(): Boolean {
        playbackActiveCheckerForTesting?.let { return it() }
        val snap = _state.value
        return snap.isPlaying || snap.isBuffering || snap.isCrossfading
    }

    internal fun resetVisualizerConsumersForTesting() {
        synchronized(visualizerLock) {
            visualizerConsumerCount = 0
        }
    }

    @Volatile
    var activePlayerRef: Player? = null
        internal set

    @Volatile
    var serviceInstance: TempoPlaybackService? = null
        internal set(value) {
            field = value
            _serviceReady.value = value != null
            if (value != null) {
                while (true) {
                    val cmd = pendingCommands.poll() ?: break
                    cmd(value)
                }
            }
        }

    private fun runOrQueue(action: (TempoPlaybackService) -> Unit) {
        val svc = serviceInstance
        if (svc != null) {
            action(svc)
        } else {
            while (pendingCommands.size >= 32) {
                pendingCommands.poll()
            }
            pendingCommands.add(action)
        }
    }

    internal fun updateState(transform: (PlaybackSnapshot) -> PlaybackSnapshot) {
        _state.update(transform)
    }

    internal fun updatePosition(posMs: Long) {
        _positionMs.value = posMs.coerceAtLeast(0L)
    }

    internal fun updateEnergy(energy: Float) {
        val prev = _audioEnergy.value
        val rate = if (energy > prev) TempoDspMath.SimpleFftBars.ATTACK_LERP else TempoDspMath.SimpleFftBars.DECAY_LERP
        _audioEnergy.value = (prev + (energy - prev) * rate).coerceIn(0f, 1f)
    }

    internal fun updateVisualizerBands(bands: FloatArray) {
        _visualizerBands.value = bands
    }

    internal fun updateCrossfadeProgress(progress: Float) {
        _crossfadeProgress.value = progress.coerceIn(0f, 1f)
    }

    fun clearError() {
        _state.update { it.copy(errorMessage = null) }
    }

    @Volatile
    var savedMusicQueueState: SavedMusicQueueState? = null
        private set

    fun clearSavedMusicState() {
        savedMusicQueueState = null
    }

    fun saveMusicQueueBeforeVideo() {
        val svcSnapshot = serviceInstance?.snapshotMusicQueueState()
        if (svcSnapshot != null && svcSnapshot.activeQueue.isNotEmpty()) {
            savedMusicQueueState = svcSnapshot
            return
        }
        val currentState = _state.value
        if (currentState.queue.isNotEmpty() && !currentState.isVideoMode) {
            val safeIdx = currentState.currentIndex.coerceIn(0, currentState.queue.lastIndex)
            savedMusicQueueState = SavedMusicQueueState(
                activeQueue = currentState.queue,
                originalQueue = currentState.queue,
                currentIndex = safeIdx,
                positionMs = _positionMs.value.coerceAtLeast(0L),
                shuffleEnabled = currentState.shuffleEnabled,
                repeatMode = currentState.repeatMode
            )
        }
    }

    fun restoreSavedMusicAfterVideo(): Boolean {
        val saved = savedMusicQueueState ?: return false
        savedMusicQueueState = null
        if (saved.activeQueue.isEmpty()) return false
        val svc = serviceInstance
        if (svc != null) {
            svc.restoreMusicQueueState(saved)
        } else {
            val safeIdx = saved.currentIndex.coerceIn(0, saved.activeQueue.lastIndex)
            val track = saved.activeQueue.getOrNull(safeIdx)
            _positionMs.value = saved.positionMs.coerceAtLeast(0L)
            _state.value = PlaybackSnapshot(
                currentTrack = track,
                currentVideo = null,
                queue = saved.activeQueue,
                currentIndex = safeIdx,
                isPlaying = false,
                isBuffering = false,
                durationMs = track?.durationMs ?: 0L,
                shuffleEnabled = saved.shuffleEnabled,
                repeatMode = saved.repeatMode
            )
            runOrQueue { it.restoreMusicQueueState(saved) }
        }
        return true
    }

    fun playTracks(
        tracks: List<Track>,
        startIndex: Int,
        autoPlay: Boolean = true,
        initialPositionMs: Long = 0L,
        preserveExplicitOrder: Boolean = false
    ) {
        clearSavedMusicState()
        runOrQueue { it.playTracks(tracks, startIndex, autoPlay, initialPositionMs, preserveExplicitOrder) }
    }

    fun playShuffledTracks(tracks: List<Track>, startWith: Track? = null, autoPlay: Boolean = true) {
        clearSavedMusicState()
        runOrQueue { it.playShuffledTracks(tracks, startWith, autoPlay) }
    }

    /**
     * Stops music queue, clears playback state, and dismisses MediaSession notification
     * cleanly before starting notification-free video playback.
     */
    fun clearForVideoPlayback() {
        saveMusicQueueBeforeVideo()
        pendingCommands.clear()
        val svc = serviceInstance
        if (svc != null) {
            svc.clearForVideoPlayback()
        } else {
            _positionMs.value = 0L
            _audioEnergy.value = 0f
            _visualizerBands.value = FloatArray(TempoDspMath.SimpleFftBars.BAND_COUNT)
            _crossfadeProgress.value = 0f
            _state.value = PlaybackSnapshot()
        }
    }

    fun togglePlayPause() {
        runOrQueue { it.togglePlayPause() }
    }

    fun seekTo(positionMs: Long) {
        runOrQueue { it.seekTo(positionMs) }
    }

    fun seekRelative(deltaMs: Long) {
        runOrQueue { it.seekRelative(deltaMs) }
    }

    fun skipNext() {
        runOrQueue { it.skipNext() }
    }

    fun skipPrevious() {
        runOrQueue { it.skipPrevious() }
    }

    fun jumpToQueueIndex(index: Int) {
        runOrQueue { it.jumpToQueueIndex(index) }
    }

    fun removeFromQueue(index: Int) {
        runOrQueue { it.removeFromQueue(index) }
    }

    fun moveQueueItem(from: Int, to: Int) {
        runOrQueue { it.moveQueueItem(from, to) }
    }

    fun clearQueue() {
        runOrQueue { it.clearQueue() }
    }

    fun enqueueNext(track: Track) {
        runOrQueue { it.enqueueNext(track) }
    }

    fun enqueueMultipleNext(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        runOrQueue { it.enqueueMultipleNext(tracks) }
    }

    fun setShuffleEnabled(enabled: Boolean) {
        runOrQueue { it.setShuffleEnabled(enabled) }
    }

    fun setRepeatMode(mode: RepeatMode) {
        runOrQueue { it.setRepeatMode(mode) }
    }

    fun applyAudioMod(params: AudioModParams) {
        runOrQueue { it.applyAudioMod(params) }
    }

    fun applyEqualizer(eq: EqualizerParams) {
        runOrQueue { it.applyEqualizer(eq) }
    }

    fun setCrossfadeSeconds(seconds: Int) {
        runOrQueue { it.setCrossfadeSeconds(seconds) }
    }

    fun startSleepTimerMinutes(minutes: Int) {
        runOrQueue { it.startSleepTimerMinutes(minutes) }
    }

    fun startSleepTimerEndOfTrack() {
        runOrQueue { it.startSleepTimerEndOfTrack() }
    }

    fun cancelSleepTimer() {
        runOrQueue { it.cancelSleepTimer() }
    }

    @Volatile
    var trackNormalizationGainProvider: ((String) -> Float)? = null

    @Volatile
    var trackTailQuietProvider: ((String) -> Boolean)? = null

    @Volatile
    var trackLastPlayedMsProvider: ((Track) -> Long)? = null

    @Volatile
    var spectrumProvider: ((String) -> SpectrumData?)? = null

    @Volatile
    var waveformProvider: ((String) -> FloatArray?)? = null

    @Volatile
    var requestWaveformAnalysis: ((String) -> Unit)? = null

    private val _analysisCompleted = MutableStateFlow("" to 0)
    val analysisCompleted: StateFlow<Pair<String, Int>> = _analysisCompleted.asStateFlow()

    fun notifyTrackAnalyzed(uri: String) {
        _analysisCompleted.value = uri to (_analysisCompleted.value.second + 1)
    }

    private val _partialWaveform = MutableStateFlow<Triple<String, FloatArray?, Int>>(Triple("", null, 0))
    val partialWaveform: StateFlow<Triple<String, FloatArray?, Int>> = _partialWaveform.asStateFlow()

    fun notifyPartialWaveform(uri: String, peaks: FloatArray) {
        _partialWaveform.value = Triple(uri, peaks, _partialWaveform.value.third + 1)
    }

    @Volatile
    var onTrackArtworkBytesUpdated: ((trackUri: String, bytes: ByteArray?) -> Unit)? = null

    @Volatile
    var onTrackListenOutcome: ((trackUri: String, listenedMs: Long, durationMs: Long, isManualSkip: Boolean) -> Unit)? = null

    @Volatile
    var onTrackTransition: ((fromUri: String, toUri: String) -> Unit)? = null

    @Volatile
    var smartCrossfadeEnabled: Boolean = true

    @Volatile
    var loudnessNormalizationEnabled: Boolean = true

    @Volatile
    var trueShuffleEnabled: Boolean = true

    fun refreshActiveVolume() {
        serviceInstance?.refreshActiveVolume()
    }
}
