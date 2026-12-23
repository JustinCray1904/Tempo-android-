package com.example.playback

import androidx.compose.runtime.Immutable
import androidx.media3.common.Player
import com.example.data.model.AudioModParams
import com.example.data.model.RepeatMode
import com.example.data.model.Track
import com.example.data.model.VideoItem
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

/**
 * Shared in-process bridge between [TempoPlaybackService] and the Compose UI layer.
 *
 * Performance architecture:
 * - [state] contains low-frequency structural playback changes (track, queue, playing, repeat, etc.).
 * - [positionMs], [audioEnergy], and [crossfadeProgress] are dedicated hot flows so root
 *   composables never recompose multiple times per second while playing.
 *
 * Reliability:
 * - Commands issued before [TempoPlaybackService] finishes [onCreate] are queued and
 *   automatically flushed in order once the service attaches.
 */
object PlaybackEngineBridge {
    private val _state = MutableStateFlow(PlaybackSnapshot())
    val state: StateFlow<PlaybackSnapshot> = _state.asStateFlow()

    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _audioEnergy = MutableStateFlow(0f)
    val audioEnergy: StateFlow<Float> = _audioEnergy.asStateFlow()

    private val _crossfadeProgress = MutableStateFlow(0f)
    val crossfadeProgress: StateFlow<Float> = _crossfadeProgress.asStateFlow()

    private val _serviceReady = MutableStateFlow(false)
    val serviceReady: StateFlow<Boolean> = _serviceReady.asStateFlow()

    private val pendingCommands = ConcurrentLinkedQueue<(TempoPlaybackService) -> Unit>()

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
            // Cap buffer defensively so commands can't grow unbounded if service fails to start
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
        val smoothed = prev * 0.65f + energy * 0.35f
        _audioEnergy.value = smoothed
    }

    internal fun updateCrossfadeProgress(progress: Float) {
        _crossfadeProgress.value = progress.coerceIn(0f, 1f)
    }

    fun clearError() {
        _state.update { it.copy(errorMessage = null) }
    }

    fun playTracks(tracks: List<Track>, startIndex: Int, autoPlay: Boolean = true, initialPositionMs: Long = 0L) {
        runOrQueue { it.playTracks(tracks, startIndex, autoPlay, initialPositionMs) }
    }

    fun playVideo(video: VideoItem, resumeFromLast: Boolean = true) {
        runOrQueue { it.playVideo(video, resumeFromLast) }
    }

    fun exitVideoMode(savePosition: (String, Long) -> Unit) {
        runOrQueue { it.exitVideoMode(savePosition) }
    }

    fun pauseVideoIfPlaying() {
        serviceInstance?.pauseVideoIfPlaying()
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

    fun setShuffleEnabled(enabled: Boolean) {
        runOrQueue { it.setShuffleEnabled(enabled) }
    }

    fun setRepeatMode(mode: RepeatMode) {
        runOrQueue { it.setRepeatMode(mode) }
    }

    fun applyAudioMod(params: AudioModParams) {
        runOrQueue { it.applyAudioMod(params) }
    }

    fun setCrossfadeSeconds(seconds: Int) {
        runOrQueue { it.setCrossfadeSeconds(seconds) }
    }

    fun setVideoSpeed(speed: Float) {
        runOrQueue { it.setVideoSpeed(speed) }
    }

    fun setVideoRepeatOne(enabled: Boolean) {
        runOrQueue { it.setVideoRepeatOne(enabled) }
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
    var onTrackListenOutcome: ((trackUri: String, listenedMs: Long, durationMs: Long, isManualSkip: Boolean) -> Unit)? = null

    @Volatile
    var onTrackTransition: ((fromUri: String, toUri: String) -> Unit)? = null

    @Volatile
    var onSaveVideoPosition: ((videoId: String, positionMs: Long) -> Unit)? = null

    @Volatile
    var smartCrossfadeEnabled: Boolean = true

    @Volatile
    var loudnessNormalizationEnabled: Boolean = true

    fun refreshActiveVolume() {
        serviceInstance?.refreshActiveVolume()
    }
}
