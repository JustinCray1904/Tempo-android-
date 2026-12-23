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

@Immutable
data class PlaybackSnapshot(
    val currentTrack: Track? = null,
    val currentVideo: VideoItem? = null,
    val queue: List<Track> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val isCrossfading: Boolean = false,
    val crossfadeProgress: Float = 0f,
    val sleepTimerRemainingMs: Long? = null,
    val sleepTimerEndOfTrack: Boolean = false,
    val videoSpeed: Float = 1f,
    val audioEnergy: Float = 0f,
    val errorMessage: String? = null
) {
    val isVideoMode: Boolean get() = currentVideo != null
    val hasActiveMedia: Boolean get() = currentTrack != null || currentVideo != null
}

/**
 * Shared in-process bridge between [TempoPlaybackService] and the Compose UI layer.
 * Keeps UI reactivity instant without extra IPC serialization overhead for audio energy
 * or crossfade progress frames.
 */
object PlaybackEngineBridge {
    private val _state = MutableStateFlow(PlaybackSnapshot())
    val state: StateFlow<PlaybackSnapshot> = _state.asStateFlow()

    @Volatile
    var activePlayerRef: Player? = null
        internal set

    @Volatile
    var serviceInstance: TempoPlaybackService? = null
        internal set

    internal fun updateState(transform: (PlaybackSnapshot) -> PlaybackSnapshot) {
        _state.update(transform)
    }

    internal fun updateEnergy(energy: Float) {
        // Fast non-blocking update smoothed slightly for visual serenity
        _state.update { current ->
            val smoothed = current.audioEnergy * 0.65f + energy * 0.35f
            current.copy(audioEnergy = smoothed)
        }
    }

    fun clearError() {
        _state.update { it.copy(errorMessage = null) }
    }

    fun playTracks(tracks: List<Track>, startIndex: Int, autoPlay: Boolean = true) {
        serviceInstance?.playTracks(tracks, startIndex, autoPlay)
    }

    fun playVideo(video: VideoItem, resumeFromLast: Boolean = true) {
        serviceInstance?.playVideo(video, resumeFromLast)
    }

    fun exitVideoMode(savePosition: (String, Long) -> Unit) {
        serviceInstance?.exitVideoMode(savePosition)
    }

    fun togglePlayPause() {
        serviceInstance?.togglePlayPause()
    }

    fun seekTo(positionMs: Long) {
        serviceInstance?.seekTo(positionMs)
    }

    fun seekRelative(deltaMs: Long) {
        serviceInstance?.seekRelative(deltaMs)
    }

    fun skipNext() {
        serviceInstance?.skipNext()
    }

    fun skipPrevious() {
        serviceInstance?.skipPrevious()
    }

    fun jumpToQueueIndex(index: Int) {
        serviceInstance?.jumpToQueueIndex(index)
    }

    fun removeFromQueue(index: Int) {
        serviceInstance?.removeFromQueue(index)
    }

    fun moveQueueItem(from: Int, to: Int) {
        serviceInstance?.moveQueueItem(from, to)
    }

    fun clearQueue() {
        serviceInstance?.clearQueue()
    }

    fun enqueueNext(track: Track) {
        serviceInstance?.enqueueNext(track)
    }

    fun setShuffleEnabled(enabled: Boolean) {
        serviceInstance?.setShuffleEnabled(enabled)
    }

    fun setRepeatMode(mode: RepeatMode) {
        serviceInstance?.setRepeatMode(mode)
    }

    fun applyAudioMod(params: AudioModParams) {
        serviceInstance?.applyAudioMod(params)
    }

    fun setCrossfadeSeconds(seconds: Int) {
        serviceInstance?.setCrossfadeSeconds(seconds)
    }

    fun setVideoSpeed(speed: Float) {
        serviceInstance?.setVideoSpeed(speed)
    }

    fun startSleepTimerMinutes(minutes: Int) {
        serviceInstance?.startSleepTimerMinutes(minutes)
    }

    fun startSleepTimerEndOfTrack() {
        serviceInstance?.startSleepTimerEndOfTrack()
    }

    fun cancelSleepTimer() {
        serviceInstance?.cancelSleepTimer()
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
    var smartCrossfadeEnabled: Boolean = true

    @Volatile
    var loudnessNormalizationEnabled: Boolean = true

    fun refreshActiveVolume() {
        serviceInstance?.refreshActiveVolume()
    }
}
