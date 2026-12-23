package com.example.playback

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.collect.ImmutableList
import com.example.MainActivity
import com.example.R
import com.example.data.local.PreferencesRepository
import com.example.data.model.AudioModParams
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import com.example.data.model.RepeatMode
import com.example.data.model.Track
import com.example.data.model.VideoItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Foreground MediaSessionService managing Dual-Deck ExoPlayer instances:
 * - Crossfade OFF (0s): Single active deck delivers native Media3 gapless playback.
 * - Crossfade ON (2..12s): Standby deck preloads next track and blends via equal-power curve.
 * - Music Audio Mod: Real-time PlaybackParameters + in-sink TempoEffectsAudioProcessor.
 * - Video Mode: Automatically bypasses Audio Mod and suppresses crossfade.
 */
@OptIn(UnstableApi::class)
class TempoPlaybackService : MediaSessionService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var deckA: ExoPlayer
    private lateinit var deckB: ExoPlayer
    private lateinit var processorA: TempoEffectsAudioProcessor
    private lateinit var processorB: TempoEffectsAudioProcessor

    private var activeDeckIsA = true
    private var mediaSession: MediaSession? = null

    private var currentQueue: MutableList<Track> = mutableListOf()
    private var currentIndex: Int = -1
    private var currentVideo: VideoItem? = null
    private var audioModParams: AudioModParams = AudioModParams.Neutral
    private var crossfadeSeconds: Int = 0
    private var shuffleEnabled: Boolean = false
    private var repeatMode: RepeatMode = RepeatMode.OFF
    private var videoSpeed: Float = 1f

    private var isCrossfading = false
    private var crossfadeJob: Job? = null
    private var positionTickerJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var sleepEndOfTrack = false
    private var sleepGainMultiplier = 1f
    private var lastReportedTrackUri: String? = null

    private val activePlayer: ExoPlayer get() = if (activeDeckIsA) deckA else deckB
    private val standbyPlayer: ExoPlayer get() = if (activeDeckIsA) deckB else deckA
    private val activeProcessor: TempoEffectsAudioProcessor get() = if (activeDeckIsA) processorA else processorB
    private val standbyProcessor: TempoEffectsAudioProcessor get() = if (activeDeckIsA) processorB else processorA

    private fun trackGainMultiplier(track: Track? = currentQueue.getOrNull(currentIndex)): Float {
        if (currentVideo != null || track == null || !PlaybackEngineBridge.loudnessNormalizationEnabled) return 1f
        return PlaybackEngineBridge.trackNormalizationGainProvider?.invoke(track.uri)?.coerceIn(0.5f, 1.0f) ?: 1f
    }

    private fun effectiveVolume(track: Track? = currentQueue.getOrNull(currentIndex)): Float {
        return (sleepGainMultiplier * trackGainMultiplier(track)).coerceIn(0f, 1f)
    }

    fun refreshActiveVolume() {
        if (!isCrossfading) {
            activePlayer.volume = effectiveVolume()
        }
    }

    private fun reportListenOutcome(isManualSkip: Boolean) {
        if (currentVideo != null) return
        val outgoing = currentQueue.getOrNull(currentIndex) ?: return
        val pos = activePlayer.currentPosition.coerceAtLeast(0L)
        val dur = activePlayer.duration.coerceAtLeast(outgoing.durationMs).coerceAtLeast(0L)
        if (dur > 0L) {
            PlaybackEngineBridge.onTrackListenOutcome?.invoke(outgoing.uri, pos, dur, isManualSkip)
        }
    }

    private fun reportTransition(fromTrack: Track?, toTrack: Track?) {
        if (currentVideo != null || fromTrack == null || toTrack == null || fromTrack.uri == toTrack.uri) return
        PlaybackEngineBridge.onTrackTransition?.invoke(fromTrack.uri, toTrack.uri)
    }

    private val deckAListener = createPlayerListener(isDeckA = true)
    private val deckBListener = createPlayerListener(isDeckA = false)

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()

        processorA = TempoEffectsAudioProcessor { energy ->
            if (activeDeckIsA) PlaybackEngineBridge.updateEnergy(energy)
        }
        processorB = TempoEffectsAudioProcessor { energy ->
            if (!activeDeckIsA) PlaybackEngineBridge.updateEnergy(energy)
        }

        deckA = buildDeckPlayer(processorA).also { it.addListener(deckAListener) }
        deckB = buildDeckPlayer(processorB).also { it.addListener(deckBListener) }

        val sessionActivityIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        mediaSession = MediaSession.Builder(this, deckA)
            .setSessionActivity(sessionActivityIntent)
            .build()

        // Bold custom Tempo transport icons inside notification shade & lock-screen controls
        val notifProvider = object : DefaultMediaNotificationProvider(this) {
            override fun getMediaButtons(
                session: MediaSession,
                playerCommands: Player.Commands,
                customLayout: ImmutableList<CommandButton>,
                showPauseButton: Boolean
            ): ImmutableList<CommandButton> {
                val builder = ImmutableList.Builder<CommandButton>()
                if (playerCommands.contains(Player.COMMAND_SEEK_TO_PREVIOUS)) {
                    builder.add(
                        CommandButton.Builder()
                            .setPlayerCommand(Player.COMMAND_SEEK_TO_PREVIOUS)
                            .setIconResId(R.drawable.ic_notif_prev)
                            .setDisplayName("Previous")
                            .build()
                    )
                }
                if (playerCommands.contains(Player.COMMAND_PLAY_PAUSE)) {
                    builder.add(
                        CommandButton.Builder()
                            .setPlayerCommand(Player.COMMAND_PLAY_PAUSE)
                            .setIconResId(if (showPauseButton) R.drawable.ic_notif_pause else R.drawable.ic_notif_play)
                            .setDisplayName(if (showPauseButton) "Pause" else "Play")
                            .build()
                    )
                }
                if (playerCommands.contains(Player.COMMAND_SEEK_TO_NEXT)) {
                    builder.add(
                        CommandButton.Builder()
                            .setPlayerCommand(Player.COMMAND_SEEK_TO_NEXT)
                            .setIconResId(R.drawable.ic_notif_next)
                            .setDisplayName("Next")
                            .build()
                    )
                }
                return builder.build()
            }
        }
        notifProvider.setSmallIcon(R.drawable.ic_tempo_notif_small)
        setMediaNotificationProvider(notifProvider)

        PlaybackEngineBridge.serviceInstance = this
        PlaybackEngineBridge.activePlayerRef = deckA
        startPositionTicker()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Always remember last played track & position, then stop playback completely when swiped from Recents
        val lastTrack = currentQueue.getOrNull(currentIndex)
        val lastPos = runCatching { activePlayer.currentPosition.coerceAtLeast(0L) }.getOrDefault(0L)
        if (currentVideo == null && lastTrack != null) {
            runCatching {
                runBlocking(Dispatchers.IO) {
                    withTimeoutOrNull(450L) {
                        PreferencesRepository(applicationContext).saveLastPlayback(lastTrack.uri, lastPos)
                    }
                }
            }
        }
        crossfadeJob?.cancel()
        sleepTimerJob?.cancel()
        isCrossfading = false
        runCatching {
            deckA.playWhenReady = false
            deckA.pause()
            deckA.stop()
            deckB.playWhenReady = false
            deckB.pause()
            deckB.stop()
        }
        runCatching {
            stopForeground(STOP_FOREGROUND_REMOVE)
            val nm = getSystemService(NotificationManager::class.java)
            nm?.cancelAll()
        }
        stopSelf()
    }

    override fun onDestroy() {
        crossfadeJob?.cancel()
        positionTickerJob?.cancel()
        sleepTimerJob?.cancel()
        serviceScope.cancel()
        mediaSession?.run {
            release()
            mediaSession = null
        }
        deckA.removeListener(deckAListener)
        deckB.removeListener(deckBListener)
        deckA.release()
        deckB.release()
        PlaybackEngineBridge.serviceInstance = null
        PlaybackEngineBridge.activePlayerRef = null
        super.onDestroy()
    }

    private fun buildDeckPlayer(processor: TempoEffectsAudioProcessor): ExoPlayer {
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioOutputPlaybackParams: Boolean
            ): AudioSink {
                // Disable AudioTrack playback params so Sonic consistently handles speed+pitch
                // and bypasses time-stretching cleanly in Tape mode (speed == pitch).
                return DefaultAudioSink.Builder(context)
                    .setAudioProcessors(arrayOf(processor))
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(false)
                    .build()
            }
        }

        return ExoPlayer.Builder(this, renderersFactory)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
    }

    private fun createPlayerListener(isDeckA: Boolean) = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isDeckA == activeDeckIsA) {
                syncPlaybackSnapshot()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (isDeckA != activeDeckIsA) return
            if (playbackState == Player.STATE_ENDED && sleepEndOfTrack) {
                reportListenOutcome(isManualSkip = false)
                sleepEndOfTrack = false
                cancelSleepTimer()
                activePlayer.pause()
            } else if (playbackState == Player.STATE_ENDED && currentVideo == null && crossfadeSeconds == 0) {
                reportListenOutcome(isManualSkip = false)
                handleNaturalTrackEnd()
            }
            syncPlaybackSnapshot()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (isDeckA != activeDeckIsA) return
            if (currentVideo != null) {
                syncPlaybackSnapshot()
                return
            }
            val prevTrack = currentQueue.getOrNull(currentIndex)
            if (sleepEndOfTrack && reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                sleepEndOfTrack = false
                activePlayer.pause()
                PlaybackEngineBridge.updateState {
                    it.copy(sleepTimerEndOfTrack = false, sleepTimerRemainingMs = null)
                }
            }
            val playerIdx = activePlayer.currentMediaItemIndex
            if (playerIdx in currentQueue.indices && crossfadeSeconds == 0) {
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && prevTrack != null) {
                    PlaybackEngineBridge.onTrackListenOutcome?.invoke(
                        prevTrack.uri, prevTrack.durationMs, prevTrack.durationMs, false
                    )
                }
                currentIndex = playerIdx
                val nextTrack = currentQueue.getOrNull(currentIndex)
                if (prevTrack != null && nextTrack != null && prevTrack.uri != nextTrack.uri) {
                    reportTransition(prevTrack, nextTrack)
                }
                activePlayer.volume = effectiveVolume(nextTrack)
            }
            syncPlaybackSnapshot()
        }

        override fun onPlayerError(error: PlaybackException) {
            if (isDeckA != activeDeckIsA) return
            val label = currentVideo?.title ?: currentQueue.getOrNull(currentIndex)?.title ?: "media"
            PlaybackEngineBridge.updateState {
                it.copy(
                    isPlaying = false,
                    isBuffering = false,
                    errorMessage = "Could not play \"$label\". Check file access or format."
                )
            }
        }
    }

    fun playTracks(tracks: List<Track>, startIndex: Int, autoPlay: Boolean = true) {
        if (tracks.isEmpty()) return
        val prevTrack = currentQueue.getOrNull(currentIndex)
        cancelCrossfade()
        currentVideo = null
        currentQueue = tracks.toMutableList()
        currentIndex = startIndex.coerceIn(0, tracks.lastIndex)
        val newTrack = currentQueue[currentIndex]
        if (prevTrack != null && prevTrack.uri != newTrack.uri && lastReportedTrackUri != newTrack.uri) {
            reportTransition(prevTrack, newTrack)
        }
        lastReportedTrackUri = newTrack.uri

        processorA.setVideoBypass(false)
        processorB.setVideoBypass(false)
        applyAudioModToDecks()

        val player = activePlayer
        standbyPlayer.stop()
        standbyPlayer.clearMediaItems()

        if (crossfadeSeconds > 0) {
            // Single-item queue on active deck so dual-deck crossfade drives transitions cleanly
            player.setMediaItem(newTrack.toMediaItem())
            player.repeatMode = if (repeatMode == RepeatMode.ONE) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        } else {
            // Full playlist on active deck for native Media3 gapless playback
            player.setMediaItems(currentQueue.map { it.toMediaItem() }, currentIndex, 0L)
            player.shuffleModeEnabled = shuffleEnabled
            player.repeatMode = repeatMode.toPlayerRepeatMode()
        }
        player.volume = effectiveVolume(newTrack)
        player.prepare()
        player.playWhenReady = autoPlay
        rebindSession(player)
        syncPlaybackSnapshot()
    }

    fun playVideo(video: VideoItem, resumeFromLast: Boolean) {
        cancelCrossfade()
        standbyPlayer.stop()
        standbyPlayer.clearMediaItems()

        currentVideo = video
        processorA.setVideoBypass(true)
        processorB.setVideoBypass(true)

        val player = activePlayer
        player.playbackParameters = PlaybackParameters(videoSpeed, 1f)
        player.setMediaItem(video.toMediaItem())
        player.repeatMode = Player.REPEAT_MODE_OFF
        player.shuffleModeEnabled = false
        player.volume = sleepGainMultiplier
        val seekStart = if (resumeFromLast && video.lastPositionMs > 2_000L &&
            (video.durationMs == 0L || video.lastPositionMs < video.durationMs - 3_000L)
        ) video.lastPositionMs else 0L
        player.seekTo(seekStart)
        player.prepare()
        player.playWhenReady = true
        rebindSession(player)
        syncPlaybackSnapshot()
    }

    fun exitVideoMode(savePosition: (String, Long) -> Unit) {
        val video = currentVideo ?: return
        savePosition(video.id, activePlayer.currentPosition.coerceAtLeast(0L))
        activePlayer.pause()
        currentVideo = null
        processorA.setVideoBypass(false)
        processorB.setVideoBypass(false)
        applyAudioModToDecks()
        if (currentQueue.isNotEmpty() && currentIndex in currentQueue.indices) {
            playTracks(currentQueue.toList(), currentIndex, autoPlay = false)
        } else {
            activePlayer.clearMediaItems()
            syncPlaybackSnapshot()
        }
    }

    fun togglePlayPause() {
        val player = activePlayer
        if (player.isPlaying) {
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_ENDED) {
                player.seekTo(0L)
            }
            player.play()
        }
        syncPlaybackSnapshot()
    }

    fun seekTo(positionMs: Long) {
        cancelCrossfade()
        val duration = activePlayer.duration.coerceAtLeast(0L)
        val target = if (duration > 0L) positionMs.coerceIn(0L, duration) else positionMs.coerceAtLeast(0L)
        activePlayer.seekTo(target)
        activePlayer.volume = effectiveVolume()
        syncPlaybackSnapshot()
    }

    fun seekRelative(deltaMs: Long) {
        seekTo(activePlayer.currentPosition + deltaMs)
    }

    fun skipNext() {
        if (currentVideo != null || currentQueue.isEmpty()) return
        val outgoing = currentQueue.getOrNull(currentIndex)
        reportListenOutcome(isManualSkip = true)
        cancelCrossfade()
        if (crossfadeSeconds == 0 && activePlayer.hasNextMediaItem()) {
            activePlayer.seekToNextMediaItem()
            activePlayer.play()
            currentIndex = activePlayer.currentMediaItemIndex.coerceIn(0, currentQueue.lastIndex)
            val incoming = currentQueue.getOrNull(currentIndex)
            reportTransition(outgoing, incoming)
            activePlayer.volume = effectiveVolume(incoming)
            syncPlaybackSnapshot()
            return
        }
        val nextIdx = computeNextIndex() ?: return
        reportTransition(outgoing, currentQueue.getOrNull(nextIdx))
        loadSingleTrackOnActiveDeck(nextIdx, autoPlay = true)
    }

    fun skipPrevious() {
        if (currentVideo != null || currentQueue.isEmpty()) return
        if (activePlayer.currentPosition > 3_500L) {
            seekTo(0L)
            return
        }
        cancelCrossfade()
        if (crossfadeSeconds == 0 && activePlayer.hasPreviousMediaItem()) {
            activePlayer.seekToPreviousMediaItem()
            activePlayer.play()
            currentIndex = activePlayer.currentMediaItemIndex.coerceIn(0, currentQueue.lastIndex)
            activePlayer.volume = effectiveVolume()
            syncPlaybackSnapshot()
            return
        }
        val prevIdx = if (currentIndex > 0) currentIndex - 1 else currentQueue.lastIndex
        loadSingleTrackOnActiveDeck(prevIdx, autoPlay = true)
    }

    fun jumpToQueueIndex(index: Int) {
        if (currentVideo != null || index !in currentQueue.indices) return
        val outgoing = currentQueue.getOrNull(currentIndex)
        cancelCrossfade()
        currentIndex = index
        val incoming = currentQueue.getOrNull(currentIndex)
        reportTransition(outgoing, incoming)
        if (crossfadeSeconds == 0 && activePlayer.mediaItemCount == currentQueue.size) {
            activePlayer.seekTo(index, 0L)
            activePlayer.play()
            activePlayer.volume = effectiveVolume(incoming)
            syncPlaybackSnapshot()
        } else {
            loadSingleTrackOnActiveDeck(index, autoPlay = true)
        }
    }

    fun removeFromQueue(index: Int) {
        if (index !in currentQueue.indices) return
        currentQueue.removeAt(index)
        if (crossfadeSeconds == 0 && currentVideo == null && index < activePlayer.mediaItemCount) {
            activePlayer.removeMediaItem(index)
        }
        when {
            currentQueue.isEmpty() -> {
                currentIndex = -1
                activePlayer.stop()
                activePlayer.clearMediaItems()
            }
            index < currentIndex -> currentIndex--
            index == currentIndex -> currentIndex = currentIndex.coerceAtMost(currentQueue.lastIndex)
        }
        syncPlaybackSnapshot()
    }

    fun moveQueueItem(from: Int, to: Int) {
        if (from !in currentQueue.indices || to !in currentQueue.indices || from == to) return
        val item = currentQueue.removeAt(from)
        currentQueue.add(to, item)
        if (crossfadeSeconds == 0 && currentVideo == null &&
            from < activePlayer.mediaItemCount && to < activePlayer.mediaItemCount
        ) {
            activePlayer.moveMediaItem(from, to)
        }
        currentIndex = when {
            currentIndex == from -> to
            from < currentIndex && to >= currentIndex -> currentIndex - 1
            from > currentIndex && to <= currentIndex -> currentIndex + 1
            else -> currentIndex
        }
        syncPlaybackSnapshot()
    }

    fun clearQueue() {
        cancelCrossfade()
        currentQueue.clear()
        currentIndex = -1
        activePlayer.stop()
        activePlayer.clearMediaItems()
        standbyPlayer.stop()
        standbyPlayer.clearMediaItems()
        syncPlaybackSnapshot()
    }

    fun enqueueNext(track: Track) {
        if (currentQueue.isEmpty()) {
            playTracks(listOf(track), 0, autoPlay = true)
            return
        }
        val insertPos = (currentIndex + 1).coerceIn(0, currentQueue.size)
        currentQueue.add(insertPos, track)
        if (crossfadeSeconds == 0 && currentVideo == null) {
            activePlayer.addMediaItem(insertPos, track.toMediaItem())
        }
        syncPlaybackSnapshot()
    }

    fun setShuffleEnabled(enabled: Boolean) {
        shuffleEnabled = enabled
        if (crossfadeSeconds == 0 && currentVideo == null) {
            activePlayer.shuffleModeEnabled = enabled
        }
        syncPlaybackSnapshot()
    }

    fun setRepeatMode(mode: RepeatMode) {
        repeatMode = mode
        if (currentVideo == null) {
            activePlayer.repeatMode = if (crossfadeSeconds > 0) {
                if (mode == RepeatMode.ONE) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            } else {
                mode.toPlayerRepeatMode()
            }
        }
        syncPlaybackSnapshot()
    }

    fun setCrossfadeSeconds(seconds: Int) {
        val clamped = seconds.coerceIn(0, 12)
        if (clamped == crossfadeSeconds) return
        val wasZero = crossfadeSeconds == 0
        crossfadeSeconds = clamped
        if (currentVideo != null || currentQueue.isEmpty() || currentIndex !in currentQueue.indices) return

        // Re-sync queue mode smoothly without losing current track playback position
        val pos = activePlayer.currentPosition.coerceAtLeast(0L)
        val playing = activePlayer.playWhenReady
        if (clamped > 0 && wasZero) {
            activePlayer.setMediaItem(currentQueue[currentIndex].toMediaItem(), pos)
            activePlayer.repeatMode = if (repeatMode == RepeatMode.ONE) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            activePlayer.prepare()
            activePlayer.playWhenReady = playing
        } else if (clamped == 0) {
            cancelCrossfade()
            activePlayer.setMediaItems(currentQueue.map { it.toMediaItem() }, currentIndex, pos)
            activePlayer.shuffleModeEnabled = shuffleEnabled
            activePlayer.repeatMode = repeatMode.toPlayerRepeatMode()
            activePlayer.prepare()
            activePlayer.playWhenReady = playing
        }
        syncPlaybackSnapshot()
    }

    fun applyAudioMod(params: AudioModParams) {
        audioModParams = params
        applyAudioModToDecks()
    }

    fun setVideoSpeed(speed: Float) {
        videoSpeed = speed.coerceIn(0.5f, 2.0f)
        if (currentVideo != null) {
            activePlayer.playbackParameters = PlaybackParameters(videoSpeed, 1f)
            syncPlaybackSnapshot()
        }
    }

    private fun applyAudioModToDecks() {
        processorA.updateParams(audioModParams)
        processorB.updateParams(audioModParams)
        if (currentVideo != null) return
        val pp = if (audioModParams.enabled && !audioModParams.isEffectivelyNeutral) {
            PlaybackParameters(audioModParams.speedRatio, audioModParams.effectivePitchRatio)
        } else {
            PlaybackParameters.DEFAULT
        }
        deckA.playbackParameters = pp
        deckB.playbackParameters = pp
    }

    private fun loadSingleTrackOnActiveDeck(index: Int, autoPlay: Boolean) {
        currentIndex = index.coerceIn(0, currentQueue.lastIndex)
        val track = currentQueue[currentIndex]
        lastReportedTrackUri = track.uri
        val player = activePlayer
        player.setMediaItem(track.toMediaItem())
        player.volume = effectiveVolume(track)
        player.prepare()
        player.playWhenReady = autoPlay
        applyAudioModToDecks()
        syncPlaybackSnapshot()
    }

    private fun handleNaturalTrackEnd() {
        val prev = currentQueue.getOrNull(currentIndex)
        val next = computeNextIndex()
        if (next != null) {
            reportTransition(prev, currentQueue.getOrNull(next))
            loadSingleTrackOnActiveDeck(next, autoPlay = true)
        }
    }

    private fun computeNextIndex(): Int? {
        if (currentQueue.isEmpty()) return null
        if (repeatMode == RepeatMode.ONE) return currentIndex.coerceIn(0, currentQueue.lastIndex)
        if (shuffleEnabled && currentQueue.size > 1) {
            val candidates = currentQueue.indices.filter { it != currentIndex }
            return candidates.random()
        }
        val next = currentIndex + 1
        return when {
            next < currentQueue.size -> next
            repeatMode == RepeatMode.ALL -> 0
            else -> null
        }
    }

    private fun startPositionTicker() {
        positionTickerJob?.cancel()
        positionTickerJob = serviceScope.launch {
            while (true) {
                val player = activePlayer
                val pos = player.currentPosition.coerceAtLeast(0L)
                val dur = player.duration.coerceAtLeast(0L)

                if (player.isPlaying && currentVideo == null && crossfadeSeconds > 0 &&
                    !isCrossfading && repeatMode != RepeatMode.ONE && !sleepEndOfTrack
                ) {
                    val outgoing = currentQueue.getOrNull(currentIndex)
                    val tailQuiet = if (PlaybackEngineBridge.smartCrossfadeEnabled && outgoing != null) {
                        PlaybackEngineBridge.trackTailQuietProvider?.invoke(outgoing.uri) ?: false
                    } else false
                    val xfMs = if (tailQuiet) 0L else crossfadeSeconds * 1000L
                    if (xfMs > 0L && dur > xfMs + 2_000L && pos >= dur - xfMs) {
                        val nextIdx = computeNextIndex()
                        if (nextIdx != null && nextIdx != currentIndex) {
                            beginCrossfade(nextIdx, xfMs)
                        }
                    }
                }

                syncPlaybackSnapshot(pos, dur)
                delay(if (player.isPlaying) 120L else 400L)
            }
        }
    }

    private fun beginCrossfade(nextIdx: Int, durationMs: Long) {
        isCrossfading = true
        val outgoing = activePlayer
        val incoming = standbyPlayer
        val nextTrack = currentQueue[nextIdx]

        incoming.setMediaItem(nextTrack.toMediaItem())
        standbyProcessor.setVideoBypass(false)
        standbyProcessor.updateParams(audioModParams)
        incoming.playbackParameters = outgoing.playbackParameters
        incoming.volume = 0f
        incoming.prepare()
        incoming.playWhenReady = true

        crossfadeJob?.cancel()
        crossfadeJob = serviceScope.launch {
            val outgoingTrack = currentQueue.getOrNull(currentIndex)
            val startTime = System.currentTimeMillis()
            val outGainBase = trackGainMultiplier(outgoingTrack)
            val inGainBase = trackGainMultiplier(nextTrack)
            while (true) {
                val elapsed = System.currentTimeMillis() - startTime
                val progress = (elapsed.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                val (outGain, inGain) = TempoDspMath.equalPowerGains(progress)
                outgoing.volume = outGain * sleepGainMultiplier * outGainBase
                incoming.volume = inGain * sleepGainMultiplier * inGainBase

                PlaybackEngineBridge.updateState {
                    it.copy(isCrossfading = true, crossfadeProgress = progress)
                }

                if (progress >= 1f) break
                delay(40L)
            }

            // Record natural completion & Vibe Graph transition
            if (outgoingTrack != null) {
                PlaybackEngineBridge.onTrackListenOutcome?.invoke(
                    outgoingTrack.uri, outgoingTrack.durationMs, outgoingTrack.durationMs, false
                )
                reportTransition(outgoingTrack, nextTrack)
            }

            // Swap decks cleanly
            outgoing.stop()
            outgoing.clearMediaItems()
            outgoing.volume = sleepGainMultiplier

            activeDeckIsA = !activeDeckIsA
            currentIndex = nextIdx
            lastReportedTrackUri = nextTrack.uri
            isCrossfading = false
            incoming.volume = effectiveVolume(nextTrack)
            rebindSession(activePlayer)
            PlaybackEngineBridge.updateState {
                it.copy(isCrossfading = false, crossfadeProgress = 0f)
            }
            syncPlaybackSnapshot()
        }
    }

    private fun cancelCrossfade() {
        if (!isCrossfading && crossfadeJob == null) return
        crossfadeJob?.cancel()
        crossfadeJob = null
        isCrossfading = false
        standbyPlayer.stop()
        standbyPlayer.clearMediaItems()
        activePlayer.volume = sleepGainMultiplier
        PlaybackEngineBridge.updateState {
            it.copy(isCrossfading = false, crossfadeProgress = 0f)
        }
    }

    fun startSleepTimerMinutes(minutes: Int) {
        sleepTimerJob?.cancel()
        sleepEndOfTrack = false
        val totalMs = minutes.coerceAtLeast(1) * 60_000L
        sleepTimerJob = serviceScope.launch {
            var remaining = totalMs
            while (remaining > 0L) {
                sleepGainMultiplier = TempoDspMath.sleepFadeGain(remaining)
                if (!isCrossfading) {
                    activePlayer.volume = sleepGainMultiplier
                }
                PlaybackEngineBridge.updateState {
                    it.copy(sleepTimerRemainingMs = remaining, sleepTimerEndOfTrack = false)
                }
                delay(250L)
                remaining -= 250L
            }
            activePlayer.pause()
            sleepGainMultiplier = 1f
            activePlayer.volume = 1f
            PlaybackEngineBridge.updateState {
                it.copy(sleepTimerRemainingMs = null, sleepTimerEndOfTrack = false)
            }
        }
    }

    fun startSleepTimerEndOfTrack() {
        sleepTimerJob?.cancel()
        sleepEndOfTrack = true
        sleepGainMultiplier = 1f
        activePlayer.volume = 1f
        PlaybackEngineBridge.updateState {
            it.copy(sleepTimerRemainingMs = null, sleepTimerEndOfTrack = true)
        }
    }

    fun cancelSleepTimer() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        sleepEndOfTrack = false
        sleepGainMultiplier = 1f
        activePlayer.volume = 1f
        PlaybackEngineBridge.updateState {
            it.copy(sleepTimerRemainingMs = null, sleepTimerEndOfTrack = false)
        }
    }

    private fun rebindSession(player: ExoPlayer) {
        PlaybackEngineBridge.activePlayerRef = player
        mediaSession?.player = player
    }

    private fun syncPlaybackSnapshot(
        posMs: Long = activePlayer.currentPosition.coerceAtLeast(0L),
        durMs: Long = activePlayer.duration.coerceAtLeast(0L)
    ) {
        val player = activePlayer
        val track = if (currentVideo == null) currentQueue.getOrNull(currentIndex) else null
        PlaybackEngineBridge.updateState {
            it.copy(
                currentTrack = track,
                currentVideo = currentVideo,
                queue = currentQueue.toList(),
                currentIndex = currentIndex,
                isPlaying = player.isPlaying,
                isBuffering = player.playbackState == Player.STATE_BUFFERING,
                positionMs = posMs,
                durationMs = if (durMs > 0L) durMs else (track?.durationMs ?: currentVideo?.durationMs ?: 0L),
                shuffleEnabled = shuffleEnabled,
                repeatMode = repeatMode,
                videoSpeed = videoSpeed,
                sleepTimerEndOfTrack = sleepEndOfTrack
            )
        }
    }

    private fun Track.toMediaItem(): MediaItem {
        val meta = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album)
            .setArtworkUri(albumArtUri?.let(Uri::parse))
            .build()
        return MediaItem.Builder()
            .setMediaId(id)
            .setUri(Uri.parse(uri))
            .setMediaMetadata(meta)
            .build()
    }

    private fun VideoItem.toMediaItem(): MediaItem {
        val meta = MediaMetadata.Builder()
            .setTitle(title)
            .build()
        return MediaItem.Builder()
            .setMediaId(id)
            .setUri(Uri.parse(uri))
            .setMediaMetadata(meta)
            .build()
    }

    private fun RepeatMode.toPlayerRepeatMode(): Int = when (this) {
        RepeatMode.OFF -> Player.REPEAT_MODE_OFF
        RepeatMode.ALL -> Player.REPEAT_MODE_ALL
        RepeatMode.ONE -> Player.REPEAT_MODE_ONE
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.playback_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.playback_channel_description)
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    companion object {
        private const val CHANNEL_ID = "tempo_playback"
    }
}
