package com.example.playback

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.Immutable
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import com.example.data.model.VideoItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale

@Immutable
data class VideoTrackOption(
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val isSelected: Boolean
)

@Immutable
data class VideoPlaybackSnapshot(
    val activeVideo: VideoItem? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val durationMs: Long = 0L,
    val speed: Float = 1f,
    val repeatOne: Boolean = false,
    val audioTracks: List<VideoTrackOption> = emptyList(),
    val subtitleTracks: List<VideoTrackOption> = emptyList(),
    val selectedSubtitleGroup: Int? = null,
    val externalSubtitleLabel: String? = null,
    val errorMessage: String? = null
)

/**
 * Standalone in-app VLC-style video controller using its own dedicated [ExoPlayer].
 * Deliberately decoupled from [TempoPlaybackService] / MediaSession so playing a video
 * produces ZERO system media notifications and keeps playing seamlessly inside MiniPlayerBar
 * when minimized.
 */
class VideoPlaybackController(
    context: Context,
    private val onSavePosition: (videoId: String, positionMs: Long) -> Unit
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var player: ExoPlayer? = null
    private var positionTickerJob: Job? = null
    private var lastSavedAtMs: Long = 0L

    private val _state = MutableStateFlow(VideoPlaybackSnapshot())
    val state: StateFlow<VideoPlaybackSnapshot> = _state.asStateFlow()

    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private var currentTracksRef: Tracks = Tracks.EMPTY

    fun getPlayer(): ExoPlayer? = player

    private fun ensurePlayer(): ExoPlayer {
        player?.let { return it }
        val attrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()
        return ExoPlayer.Builder(appContext)
            .setAudioAttributes(attrs, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .build()
            .also { p ->
                p.addListener(playerListener)
                player = p
            }
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) startPositionTicker()
            syncSnapshot()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_BUFFERING) {
                startPositionTicker()
            }
            if (playbackState == Player.STATE_ENDED && _state.value.repeatOne) {
                player?.seekTo(0L)
                player?.play()
            } else if (playbackState == Player.STATE_ENDED) {
                _state.value.activeVideo?.let { vid ->
                    val dur = player?.duration?.coerceAtLeast(vid.durationMs) ?: vid.durationMs
                    if (dur > 0L) onSavePosition(vid.id, dur)
                }
            }
            syncSnapshot()
        }

        override fun onTracksChanged(tracks: Tracks) {
            currentTracksRef = tracks
            rebuildTrackOptions(tracks)
        }

        override fun onPlayerError(error: PlaybackException) {
            val title = _state.value.activeVideo?.title ?: "video"
            _state.update {
                it.copy(
                    isPlaying = false,
                    isBuffering = false,
                    errorMessage = "Could not play \"$title\". Format or file access issue."
                )
            }
        }
    }

    fun playVideo(video: VideoItem, resumeFromLast: Boolean = true) {
        // Persist previous video's progress before switching
        saveCurrentVideoProgressNow()

        val p = ensurePlayer()
        val seekStart = if (resumeFromLast && video.lastPositionMs > 2_000L &&
            (video.durationMs == 0L || video.lastPositionMs < video.durationMs - 3_000L)
        ) video.lastPositionMs else 0L

        val speed = _state.value.speed
        val repeat = _state.value.repeatOne

        _state.update {
            it.copy(
                activeVideo = video,
                durationMs = video.durationMs,
                isBuffering = true,
                externalSubtitleLabel = null,
                errorMessage = null
            )
        }
        _positionMs.value = seekStart
        lastSavedAtMs = System.currentTimeMillis()

        // Reset any prior track overrides for the new video
        p.trackSelectionParameters = p.trackSelectionParameters
            .buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .build()

        p.playbackParameters = PlaybackParameters(speed, 1f)
        p.repeatMode = if (repeat) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        p.setMediaItem(MediaItem.fromUri(Uri.parse(video.uri)))
        p.seekTo(seekStart)
        p.prepare()
        p.playWhenReady = true
        startPositionTicker()
        syncSnapshot()
    }

    fun togglePlayPause() {
        val p = player ?: return
        if (p.isPlaying) {
            saveCurrentVideoProgressNow()
            p.pause()
        } else {
            if (p.playbackState == Player.STATE_ENDED) p.seekTo(0L)
            p.play()
            startPositionTicker()
        }
        syncSnapshot()
    }

    fun pauseIfPlaying() {
        val p = player ?: return
        if (p.isPlaying) {
            saveCurrentVideoProgressNow()
            p.pause()
            syncSnapshot()
        }
    }

    fun seekTo(positionMs: Long) {
        val p = player ?: return
        val dur = p.duration.coerceAtLeast(_state.value.durationMs).coerceAtLeast(0L)
        val clamped = if (dur > 0L) positionMs.coerceIn(0L, dur) else positionMs.coerceAtLeast(0L)
        p.seekTo(clamped)
        _positionMs.value = clamped
        syncSnapshot()
    }

    fun seekRelative(deltaMs: Long) {
        val p = player ?: return
        seekTo(p.currentPosition + deltaMs)
    }

    fun setSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.25f, 2.5f)
        player?.playbackParameters = PlaybackParameters(clamped, 1f)
        _state.update { it.copy(speed = clamped) }
    }

    fun setRepeatOne(enabled: Boolean) {
        player?.repeatMode = if (enabled) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        _state.update { it.copy(repeatOne = enabled) }
    }

    fun selectAudioTrack(option: VideoTrackOption) {
        val p = player ?: return
        val group = currentTracksRef.groups.getOrNull(option.groupIndex) ?: return
        val override = TrackSelectionOverride(group.mediaTrackGroup, listOf(option.trackIndex))
        p.trackSelectionParameters = p.trackSelectionParameters
            .buildUpon()
            .setOverrideForType(override)
            .build()
    }

    fun selectSubtitleTrack(option: VideoTrackOption?) {
        val p = player ?: return
        if (option == null) {
            p.trackSelectionParameters = p.trackSelectionParameters
                .buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .build()
        } else {
            val group = currentTracksRef.groups.getOrNull(option.groupIndex) ?: return
            val override = TrackSelectionOverride(group.mediaTrackGroup, listOf(option.trackIndex))
            p.trackSelectionParameters = p.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .setOverrideForType(override)
                .build()
        }
    }

    fun loadExternalSubtitle(uri: Uri) {
        val p = player ?: return
        val video = _state.value.activeVideo ?: return
        runCatching {
            appContext.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }

        val displayName = resolveSubtitleDisplayName(uri)
        val mimeType = resolveSubtitleMimeType(uri, displayName)
        val subConfig = MediaItem.SubtitleConfiguration.Builder(uri)
            .setMimeType(mimeType)
            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
            .setLabel(displayName)
            .setId("external_sub_${uri.toString().hashCode()}")
            .build()

        val resumePos = p.currentPosition.coerceAtLeast(0L)
        val wasPlaying = p.isPlaying
        val updatedItem = MediaItem.Builder()
            .setUri(Uri.parse(video.uri))
            .setSubtitleConfigurations(listOf(subConfig))
            .build()

        p.trackSelectionParameters = p.trackSelectionParameters
            .buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .build()

        p.setMediaItem(updatedItem, resumePos)
        p.prepare()
        p.playWhenReady = wasPlaying
        _state.update { it.copy(externalSubtitleLabel = displayName) }
    }

    private fun resolveSubtitleDisplayName(uri: Uri): String {
        val queried = runCatching {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
        return queried?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: "External Subtitles"
    }

    private fun resolveSubtitleMimeType(uri: Uri, name: String): String {
        val lower = name.lowercase()
        val mimeFromResolver = runCatching { appContext.contentResolver.getType(uri)?.lowercase() }.getOrNull()
        return when {
            lower.endsWith(".vtt") || mimeFromResolver == MimeTypes.TEXT_VTT -> MimeTypes.TEXT_VTT
            lower.endsWith(".ssa") || lower.endsWith(".ass") || mimeFromResolver == MimeTypes.TEXT_SSA -> MimeTypes.TEXT_SSA
            lower.endsWith(".ttml") || lower.endsWith(".xml") || mimeFromResolver == MimeTypes.APPLICATION_TTML -> MimeTypes.APPLICATION_TTML
            else -> MimeTypes.APPLICATION_SUBRIP
        }
    }

    fun saveCurrentVideoProgressNow() {
        val vid = _state.value.activeVideo ?: return
        val pos = player?.currentPosition?.coerceAtLeast(0L) ?: _positionMs.value
        onSavePosition(vid.id, pos)
    }

    fun stopAndClear() {
        saveCurrentVideoProgressNow()
        positionTickerJob?.cancel()
        positionTickerJob = null
        player?.stop()
        player?.clearMediaItems()
        currentTracksRef = Tracks.EMPTY
        _positionMs.value = 0L
        _state.value = VideoPlaybackSnapshot()
    }

    fun release() {
        stopAndClear()
        player?.removeListener(playerListener)
        player?.release()
        player = null
    }

    fun clearError() {
        _state.update { it.copy(errorMessage = null) }
    }

    internal val isPositionTickerActiveForTesting: Boolean
        get() = positionTickerJob?.isActive == true

    private fun startPositionTicker() {
        if (positionTickerJob?.isActive == true) return
        positionTickerJob = scope.launch {
            while (true) {
                val p = player
                if (p == null || _state.value.activeVideo == null) break
                val pos = p.currentPosition.coerceAtLeast(0L)
                _positionMs.value = pos
                val playing = p.isPlaying
                val buffering = p.playbackState == Player.STATE_BUFFERING
                if (!playing && !buffering) break
                if (playing) {
                    val now = System.currentTimeMillis()
                    if (now - lastSavedAtMs >= 5_000L) {
                        lastSavedAtMs = now
                        _state.value.activeVideo?.let { onSavePosition(it.id, pos) }
                    }
                }
                delay(if (playing) 180L else 300L)
            }
            positionTickerJob = null
        }
    }

    private fun syncSnapshot() {
        val p = player ?: return
        val vid = _state.value.activeVideo
        val dur = p.duration.coerceAtLeast(0L)
        _positionMs.value = p.currentPosition.coerceAtLeast(0L)
        _state.update {
            it.copy(
                isPlaying = p.isPlaying,
                isBuffering = p.playbackState == Player.STATE_BUFFERING,
                durationMs = if (dur > 0L) dur else (vid?.durationMs ?: 0L)
            )
        }
    }

    private fun rebuildTrackOptions(tracks: Tracks) {
        val audioOpts = mutableListOf<VideoTrackOption>()
        val subOpts = mutableListOf<VideoTrackOption>()
        var selectedSubGroup: Int? = null

        tracks.groups.forEachIndexed { gIdx, group ->
            when (group.type) {
                C.TRACK_TYPE_AUDIO -> {
                    for (tIdx in 0 until group.length) {
                        val format = group.getTrackFormat(tIdx)
                        val langName = format.language?.let { code ->
                            Locale(code).getDisplayLanguage(Locale.getDefault()).replaceFirstChar { it.uppercase() }
                        }
                        val baseLabel = format.label ?: langName ?: "Audio Track ${audioOpts.size + 1}"
                        val channels = if (format.channelCount > 0) " • ${format.channelCount}ch" else ""
                        audioOpts.add(
                            VideoTrackOption(
                                groupIndex = gIdx,
                                trackIndex = tIdx,
                                label = "$baseLabel$channels",
                                isSelected = group.isTrackSelected(tIdx)
                            )
                        )
                    }
                }
                C.TRACK_TYPE_TEXT -> {
                    for (tIdx in 0 until group.length) {
                        val format = group.getTrackFormat(tIdx)
                        val langName = format.language?.let { code ->
                            Locale(code).getDisplayLanguage(Locale.getDefault()).replaceFirstChar { it.uppercase() }
                        }
                        val label = format.label ?: langName ?: "Subtitle ${subOpts.size + 1}"
                        val selected = group.isTrackSelected(tIdx)
                        if (selected) selectedSubGroup = gIdx
                        subOpts.add(
                            VideoTrackOption(
                                groupIndex = gIdx,
                                trackIndex = tIdx,
                                label = label,
                                isSelected = selected
                            )
                        )
                    }
                }
            }
        }
        _state.update {
            it.copy(
                audioTracks = audioOpts,
                subtitleTracks = subOpts,
                selectedSubtitleGroup = selectedSubGroup
            )
        }
    }
}
