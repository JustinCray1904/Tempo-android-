package com.example.playback

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes as PlatformAudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.example.MainActivity
import com.example.R
import com.example.data.local.PreferencesRepository
import com.example.data.model.AudioModParams
import com.example.data.model.EqualizerParams
import com.example.data.model.RepeatMode
import com.example.data.model.Track
import com.example.data.model.VideoItem
import com.example.diagnostics.TempoDiag
import com.example.intelligence.AudioContextIntelligence
import com.example.intelligence.SmartQueueEngine
import com.example.intelligence.TempoIntelligenceStore
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Foreground MediaSessionService managing Dual-Deck ExoPlayer instances:
 * - Single source-of-truth queue via [PlaybackQueueCoordinator] (shuffle/unshuffle always match UI).
 * - Single centralized [AudioFocusRequest] + becoming-noisy handling shared across both decks.
 * - [ForwardingPlayer] wrapper backing [MediaSession] so notification, lock-screen, Bluetooth,
 *   and in-app controls behave identically in every mode (gapless, crossfade, shuffle, video).
 * - Crossfade timer freezes cleanly on pause and cancels cleanly on seek/skip/queue edits.
 * - Saves music position before video playback and restores it cleanly when leaving video mode.
 */
@OptIn(UnstableApi::class)
class TempoPlaybackService : MediaSessionService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val queueCoordinator = PlaybackQueueCoordinator()

    private lateinit var deckA: ExoPlayer
    private lateinit var deckB: ExoPlayer
    private lateinit var processorA: TempoEffectsAudioProcessor
    private lateinit var processorB: TempoEffectsAudioProcessor
    private lateinit var sessionPlayer: SessionRoutingPlayer
    private lateinit var audioManager: AudioManager
    private lateinit var prefsRepo: PreferencesRepository
    private lateinit var intelligenceStore: TempoIntelligenceStore

    private var activeDeckIsA = true
    private var mediaSession: MediaSession? = null

    private var currentVideo: VideoItem? = null
    private var videoRepeatOne: Boolean = false
    private var savedMusicPositionMs: Long = 0L
    private var savedMusicTrackUri: String? = null
    private var lastVideoSavedAtMs: Long = 0L
    private var lastMusicSavedAtMs: Long = 0L

    private var audioModParams: AudioModParams = AudioModParams.Neutral
    private var equalizerParams: EqualizerParams = EqualizerParams()
    private var crossfadeSeconds: Int = 0
    private var videoSpeed: Float = 1f

    // Crossfade state (accumulates active elapsed time so pause freezes the fade!)
    private var isCrossfading = false
    private var crossfadePaused = false
    private var crossfadeTargetIdx: Int = -1
    private var crossfadeDurationMs: Long = 0L
    private var crossfadeElapsedMs: Long = 0L
    private var crossfadeJob: Job? = null

    private var positionTickerJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var sleepEndOfTrack = false
    private var pausedAtEndBySleepTimer = false
    private var sleepGainMultiplier = 1f
    private var duckGainMultiplier = 1f

    // Audio focus state shared across both decks
    private var audioFocusRequest: AudioFocusRequest? = null
    private var hasAudioFocus = false
    private var resumeOnFocusGain = false
    private var noisyReceiverRegistered = false

    // Per-play-instance guard ensuring each skip/end emits exactly one listen outcome & transition
    private var playInstanceToken: Long = 0L
    private var lastOutcomeReportedToken: Long = -1L
    private var lastStartedPlayToken: Long = -1L
    private var queueBuildGeneration: Long = 0L
    private var queueBuildJob: Job? = null

    private val activePlayer: ExoPlayer get() = if (activeDeckIsA) deckA else deckB
    private val standbyPlayer: ExoPlayer get() = if (activeDeckIsA) deckB else deckA
    private val activeProcessor: TempoEffectsAudioProcessor get() = if (activeDeckIsA) processorA else processorB
    private val standbyProcessor: TempoEffectsAudioProcessor get() = if (activeDeckIsA) processorB else processorA

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                resumeOnFocusGain = false
                pausePlaybackInternal()
            }
        }
    }

    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { change ->
        val changeName = when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> "GAIN"
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> "LOSS_TRANSIENT_CAN_DUCK"
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> "LOSS_TRANSIENT"
            AudioManager.AUDIOFOCUS_LOSS -> "LOSS"
            else -> change.toString()
        }
        TempoDiag.d("audioFocus change=$changeName activeDeck=${if (activeDeckIsA) "A" else "B"} isPlaying=${activePlayer.isPlaying}")
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                hasAudioFocus = true
                duckGainMultiplier = 1f
                refreshActiveVolume()
                if (resumeOnFocusGain) {
                    resumeOnFocusGain = false
                    resumePlaybackInternal()
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                duckGainMultiplier = 0.28f
                refreshActiveVolume()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                hasAudioFocus = false
                val wasPlaying = activePlayer.isPlaying || (isCrossfading && !crossfadePaused)
                if (wasPlaying) {
                    resumeOnFocusGain = true
                    pausePlaybackInternal()
                }
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                hasAudioFocus = false
                resumeOnFocusGain = false
                duckGainMultiplier = 1f
                pausePlaybackInternal()
            }
        }
    }

    private fun requestAudioFocusForPlayback(): Boolean {
        if (hasAudioFocus) return true
        val req = audioFocusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                PlatformAudioAttributes.Builder()
                    .setUsage(PlatformAudioAttributes.USAGE_MEDIA)
                    .setContentType(PlatformAudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAcceptsDelayedFocusGain(true)
            .setWillPauseWhenDucked(false)
            .setOnAudioFocusChangeListener(audioFocusListener)
            .build()
            .also { audioFocusRequest = it }

        val res = audioManager.requestAudioFocus(req)
        hasAudioFocus = res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (res == AudioManager.AUDIOFOCUS_REQUEST_DELAYED) {
            resumeOnFocusGain = true
        }
        TempoDiag.d("requestAudioFocus result=$res granted=$hasAudioFocus delayed=${res == AudioManager.AUDIOFOCUS_REQUEST_DELAYED}")
        return hasAudioFocus
    }

    private fun abandonAudioFocus() {
        audioFocusRequest?.let { runCatching { audioManager.abandonAudioFocusRequest(it) } }
        hasAudioFocus = false
    }

    private fun trackGainMultiplier(track: Track? = queueCoordinator.currentTrack): Float {
        if (currentVideo != null || track == null || !PlaybackEngineBridge.loudnessNormalizationEnabled) return 1f
        return PlaybackEngineBridge.trackNormalizationGainProvider?.invoke(track.uri)?.coerceIn(0.5f, 2.0f) ?: 1f
    }

    /** ExoPlayer volume strictly manages sleep fade + transient ducking (0..1); loudness boost runs pre-limiter in DSP. */
    private fun effectiveVolume(track: Track? = queueCoordinator.currentTrack, snapGain: Boolean = true): Float {
        activeProcessor.setNormalizationGain(trackGainMultiplier(track), snap = snapGain)
        return (sleepGainMultiplier * duckGainMultiplier).coerceIn(0f, 1f)
    }

    fun refreshActiveVolume(snapGain: Boolean = false) {
        activeProcessor.setNormalizationGain(trackGainMultiplier(), snap = snapGain)
        if (!isCrossfading) {
            activePlayer.volume = (sleepGainMultiplier * duckGainMultiplier).coerceIn(0f, 1f)
        }
    }

    private fun reportListenOutcomeSnapshot(
        outgoing: Track?,
        posMs: Long,
        durMs: Long,
        token: Long,
        isManualSkip: Boolean,
        forceFullDuration: Boolean = false
    ) {
        if (currentVideo != null || outgoing == null) return
        if (lastOutcomeReportedToken == token) return
        val safeDur = durMs.coerceAtLeast(outgoing.durationMs).coerceAtLeast(0L)
        if (safeDur <= 0L) return
        val safePos = if (forceFullDuration) safeDur else posMs.coerceAtLeast(0L)
        lastOutcomeReportedToken = token
        PlaybackEngineBridge.onTrackListenOutcome?.invoke(outgoing.uri, safePos, safeDur, isManualSkip)
    }

    private fun reportListenOutcomeOnce(isManualSkip: Boolean, forceFullDuration: Boolean = false) {
        if (currentVideo != null) return
        if (lastOutcomeReportedToken == playInstanceToken) return
        val outgoing = queueCoordinator.currentTrack ?: return
        val dur = activePlayer.duration.coerceAtLeast(outgoing.durationMs).coerceAtLeast(0L)
        val pos = if (forceFullDuration) dur else activePlayer.currentPosition.coerceAtLeast(0L)
        reportListenOutcomeSnapshot(
            outgoing = outgoing,
            posMs = pos,
            durMs = dur,
            token = playInstanceToken,
            isManualSkip = isManualSkip,
            forceFullDuration = forceFullDuration
        )
    }

    private fun reportTransition(fromTrack: Track?, toTrack: Track?) {
        if (currentVideo != null || fromTrack == null || toTrack == null || fromTrack.uri == toTrack.uri) return
        PlaybackEngineBridge.onTrackTransition?.invoke(fromTrack.uri, toTrack.uri)
    }

    private fun bumpPlayToken(recordStarted: Boolean = false) {
        playInstanceToken++
        if (recordStarted) {
            recordCurrentTrackStartedOnce()
        }
        prioritizeCurrentAndNextAnalysis()
    }

    private fun recordCurrentTrackStartedOnce() {
        if (currentVideo != null) return
        if (lastStartedPlayToken == playInstanceToken) return
        val uri = queueCoordinator.currentTrack?.uri ?: return
        lastStartedPlayToken = playInstanceToken
        intelligenceStore.recordTrackStarted(uri)
    }

    private fun prioritizeCurrentAndNextAnalysis() {
        if (currentVideo != null) return
        val currentUri = queueCoordinator.currentTrack?.uri
        val nextIdx = queueCoordinator.resolveNaturalEndIndex(sleepEndOfTrack = false)
        val nextUri = nextIdx?.let { queueCoordinator.activeQueue.getOrNull(it)?.uri }
        intelligenceStore.prioritizeTracks(currentUri, nextUri)
    }

    private fun isContinuousGaplessPair(outgoing: Track?, incoming: Track?): Boolean {
        if (crossfadeSeconds <= 0) return true
        if (outgoing == null || incoming == null) return false
        return AudioContextIntelligence.isContinuousGaplessPair(
            crossfadeSeconds = crossfadeSeconds,
            outgoing = outgoing,
            incoming = incoming,
            shuffleEnabled = queueCoordinator.shuffleEnabled,
            outgoingAnalysis = intelligenceStore.analysisForUri(outgoing.uri),
            incomingAnalysis = intelligenceStore.analysisForUri(incoming.uri),
            areAdjacentInQueue = true
        )
    }

    private val deckAListener = createPlayerListener(isDeckA = true)
    private val deckBListener = createPlayerListener(isDeckA = false)

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(AudioManager::class.java)
        prefsRepo = PreferencesRepository(applicationContext)
        intelligenceStore = TempoIntelligenceStore.getInstance(applicationContext)
        wireIntelligenceBridge()
        observeIntelligencePreferences()
        ensureNotificationChannel()

        processorA = TempoEffectsAudioProcessor(
            onEnergySample = { energy ->
                if (activeDeckIsA) PlaybackEngineBridge.updateEnergy(energy)
            },
            onVisualizerBands = { bands ->
                if (activeDeckIsA) PlaybackEngineBridge.updateVisualizerBands(bands)
            },
            onQuietEndingDetected = {
                serviceScope.launch { handleQuietEndingDetected(isDeckA = true) }
            },
            shouldComputeVisualizer = { PlaybackEngineBridge.isVisualizerConsumerActive() }
        )
        processorB = TempoEffectsAudioProcessor(
            onEnergySample = { energy ->
                if (!activeDeckIsA) PlaybackEngineBridge.updateEnergy(energy)
            },
            onVisualizerBands = { bands ->
                if (!activeDeckIsA) PlaybackEngineBridge.updateVisualizerBands(bands)
            },
            onQuietEndingDetected = {
                serviceScope.launch { handleQuietEndingDetected(isDeckA = false) }
            },
            shouldComputeVisualizer = { PlaybackEngineBridge.isVisualizerConsumerActive() }
        )

        deckA = buildDeckPlayer(processorA).also {
            it.addListener(deckAListener)
            it.addAnalyticsListener(createAnalyticsListener("DeckA"))
        }
        deckB = buildDeckPlayer(processorB).also {
            it.addListener(deckBListener)
            it.addAnalyticsListener(createAnalyticsListener("DeckB"))
        }

        val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        ContextCompat.registerReceiver(this, noisyReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        noisyReceiverRegistered = true

        sessionPlayer = SessionRoutingPlayer(deckA).also { routing ->
            deckA.addListener(routing.createDeckForwardListener(isDeckA = true))
            deckB.addListener(routing.createDeckForwardListener(isDeckA = false))
        }

        val sessionActivityIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        mediaSession = MediaSession.Builder(this, sessionPlayer)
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

        PlaybackEngineBridge.activePlayerRef = deckA
        PlaybackEngineBridge.serviceInstance = this
        val batteryStatus = AudioContextIntelligence.inspectBatteryRestrictions(this)
        TempoDiag.d("service onCreate wakeMode=LOCAL battery=[${batteryStatus.toLogString()}]")
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    private fun wireIntelligenceBridge() {
        PlaybackEngineBridge.trackNormalizationGainProvider = { uri ->
            intelligenceStore.normalizationGainForUri(uri)
        }
        PlaybackEngineBridge.trackTailQuietProvider = { uri ->
            intelligenceStore.isTailQuietForUri(uri)
        }
        PlaybackEngineBridge.trackLastPlayedMsProvider = { track ->
            intelligenceStore.lastPlayedMsForTrack(track)
        }
        PlaybackEngineBridge.onTrackListenOutcome = { uri, listenedMs, durationMs, isManualSkip ->
            intelligenceStore.recordListenOutcome(uri, listenedMs, durationMs, isManualSkip)
        }
        PlaybackEngineBridge.onTrackTransition = { fromUri, toUri ->
            intelligenceStore.recordTransition(fromUri, toUri)
        }
        PlaybackEngineBridge.spectrumProvider = { uri ->
            intelligenceStore.loadSpectrumForUri(uri)
        }
        PlaybackEngineBridge.waveformProvider = { uri ->
            intelligenceStore.loadWaveformForUri(uri)
        }
        PlaybackEngineBridge.requestWaveformAnalysis = { uri ->
            intelligenceStore.ensureWaveformForUri(uri)
        }
        intelligenceStore.onAnalysisUpdated = { uri, _ ->
            PlaybackEngineBridge.notifyTrackAnalyzed(uri)
            if (currentVideo == null && queueCoordinator.currentTrack?.uri == uri) {
                // Smoothly ramp gain mid-song when background single-pass analysis finishes
                activeProcessor.setNormalizationGain(trackGainMultiplier(queueCoordinator.currentTrack), snap = false)
            }
        }
        PlaybackEngineBridge.onTrackArtworkBytesUpdated = { uri, bytes ->
            if (bytes != null && bytes.isNotEmpty()) {
                fetchedArtworkBytesByUri[uri] = bytes
                persistFetchedArtworkUriAsync(uri, bytes)
            } else {
                fetchedArtworkBytesByUri.remove(uri)
                fetchedArtworkUriByUri.remove(uri)
            }
            if (currentVideo == null && queueCoordinator.currentTrack?.uri == uri) {
                serviceScope.launch(Dispatchers.Main.immediate) {
                    sessionPlayer.notifyMetadataChanged()
                }
            }
        }
    }

    private fun observeIntelligencePreferences() {
        serviceScope.launch {
            prefsRepo.preferences.collect { prefs ->
                PlaybackEngineBridge.loudnessNormalizationEnabled = prefs.loudnessNormalizationEnabled
                PlaybackEngineBridge.smartCrossfadeEnabled = prefs.smartCrossfadeEnabled
                PlaybackEngineBridge.trueShuffleEnabled = prefs.trueShuffleEnabled
                if (prefs.equalizer != equalizerParams) {
                    applyEqualizer(prefs.equalizer)
                }
                refreshActiveVolume()
            }
        }
    }

    private fun saveCurrentMusicPositionAsync(
        trackUri: String? = queueCoordinator.currentTrack?.uri,
        posMs: Long = runCatching { activePlayer.currentPosition }.getOrDefault(0L)
    ) {
        if (currentVideo != null || trackUri.isNullOrBlank()) return
        val clamped = posMs.coerceAtLeast(0L)
        lastMusicSavedAtMs = System.currentTimeMillis()
        serviceScope.launch(Dispatchers.IO) {
            prefsRepo.saveLastPlayback(trackUri, clamped)
        }
    }

    private fun flushPlaybackPositionBlocking(timeoutMs: Long = 450L) {
        val lastTrack = queueCoordinator.currentTrack
        val lastPos = runCatching { activePlayer.currentPosition.coerceAtLeast(0L) }.getOrDefault(0L)
        if (currentVideo == null && lastTrack != null) {
            runCatching {
                runBlocking(Dispatchers.IO) {
                    withTimeoutOrNull(timeoutMs) {
                        prefsRepo.saveLastPlayback(lastTrack.uri, lastPos)
                    }
                }
            }
        } else {
            currentVideo?.let { vid ->
                runCatching {
                    runBlocking(Dispatchers.IO) {
                        withTimeoutOrNull(timeoutMs) {
                            intelligenceStore.saveVideoPositionNow(vid.id, lastPos)
                        }
                    }
                }
            }
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        flushPlaybackPositionBlocking(timeoutMs = 450L)
        val activelyPlaying = activePlayer.isPlaying || (isCrossfading && !crossfadePaused)
        val batteryStatus = AudioContextIntelligence.inspectBatteryRestrictions(this)
        TempoDiag.d("onTaskRemoved activelyPlaying=$activelyPlaying track=${queueCoordinator.currentTrack?.title} battery=[${batteryStatus.toLogString()}]")
        if (activelyPlaying) {
            // Keep foreground audio playback, MediaSession, and notification controls alive when swiped from Recents.
            rebindSession(activePlayer, forceNotify = true)
            return
        }
        cancelCrossfade()
        sleepTimerJob?.cancel()
        sleepEndOfTrack = false
        pausedAtEndBySleepTimer = false
        abandonAudioFocus()
        runCatching {
            deckA.pauseAtEndOfMediaItems = false
            deckA.playWhenReady = false
            deckA.pause()
            deckA.stop()
            deckB.pauseAtEndOfMediaItems = false
            deckB.playWhenReady = false
            deckB.pause()
            deckB.stop()
        }
        runCatching {
            stopForeground(STOP_FOREGROUND_REMOVE)
            getSystemService(NotificationManager::class.java)?.cancelAll()
        }
        stopSelf()
    }

    override fun onDestroy() {
        TempoDiag.d("service onDestroy activeDeck=${if (activeDeckIsA) "A" else "B"} playing=${activePlayer.isPlaying}")
        flushPlaybackPositionBlocking(timeoutMs = 300L)
        queueBuildJob?.cancel()
        crossfadeJob?.cancel()
        positionTickerJob?.cancel()
        sleepTimerJob?.cancel()
        serviceScope.cancel()
        if (noisyReceiverRegistered) {
            runCatching { unregisterReceiver(noisyReceiver) }
            noisyReceiverRegistered = false
        }
        abandonAudioFocus()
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
                return DefaultAudioSink.Builder(context)
                    .setAudioProcessors(arrayOf(processor))
                    .setEnableFloatOutput(false)
                    .setEnableAudioTrackPlaybackParams(false)
                    .build()
            }
        }

        // Centralized audio focus, wake mode, & noisy handling are managed ONCE across both decks!
        return ExoPlayer.Builder(this, renderersFactory)
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ false)
            .setHandleAudioBecomingNoisy(false)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
    }

    private fun createAnalyticsListener(deckTag: String) = object : AnalyticsListener {
        override fun onAudioUnderrun(
            eventTime: AnalyticsListener.EventTime,
            bufferSize: Int,
            bufferSizeMs: Long,
            elapsedSinceLastFeedMs: Long
        ) {
            val battery = AudioContextIntelligence.inspectBatteryRestrictions(this@TempoPlaybackService)
            TempoDiag.w("$deckTag onAudioUnderrun bufBytes=$bufferSize bufMs=$bufferSizeMs elapsedMs=$elapsedSinceLastFeedMs battery=[${battery.toLogString()}]")
        }

        override fun onAudioSinkError(
            eventTime: AnalyticsListener.EventTime,
            audioSinkError: Exception
        ) {
            TempoDiag.e("$deckTag onAudioSinkError: ${audioSinkError.message}", audioSinkError)
        }

        override fun onAudioCodecError(
            eventTime: AnalyticsListener.EventTime,
            audioCodecError: Exception
        ) {
            TempoDiag.e("$deckTag onAudioCodecError: ${audioCodecError.message}", audioCodecError)
        }

        override fun onAudioDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long
        ) {
            TempoDiag.d("$deckTag audioDecoder=$decoderName initMs=$initializationDurationMs")
        }

        override fun onPlaybackSuppressionReasonChanged(
            eventTime: AnalyticsListener.EventTime,
            playbackSuppressionReason: Int
        ) {
            if (playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE) {
                TempoDiag.w("$deckTag suppressionReason=$playbackSuppressionReason")
            }
        }
    }

    private fun handleSleepEndOfTrackReached() {
        if (!sleepEndOfTrack) return
        sleepEndOfTrack = false
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        activePlayer.pauseAtEndOfMediaItems = false
        standbyPlayer.pauseAtEndOfMediaItems = false
        reportListenOutcomeOnce(isManualSkip = false, forceFullDuration = true)
        pausedAtEndBySleepTimer = true
        pausePlaybackInternal()
        PlaybackEngineBridge.updateState {
            it.copy(sleepTimerRemainingMs = null, sleepTimerEndOfTrack = false)
        }
        syncPlaybackSnapshot()
    }

    private fun createPlayerListener(isDeckA: Boolean) = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isDeckA == activeDeckIsA) {
                TempoDiag.d("deck${if (isDeckA) "A" else "B"} isPlaying=$isPlaying state=${activePlayer.playbackState} track=${queueCoordinator.currentTrack?.title}")
                if (isPlaying) ensurePositionTickerRunning()
                syncPlaybackSnapshot()
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (isDeckA != activeDeckIsA) return
            if (currentVideo == null &&
                !playWhenReady &&
                reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM &&
                sleepEndOfTrack
            ) {
                handleSleepEndOfTrackReached()
                return
            }
            if (playWhenReady) ensurePositionTickerRunning()
            syncPlaybackSnapshot()
        }

        override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
            if (isDeckA != activeDeckIsA) return
            if (playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE) {
                TempoDiag.w("deck${if (isDeckA) "A" else "B"} suppression=$playbackSuppressionReason")
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (isDeckA != activeDeckIsA) return
            TempoDiag.d("deck${if (isDeckA) "A" else "B"} state=$playbackState crossfading=$isCrossfading")
            if (playbackState == Player.STATE_BUFFERING) {
                ensurePositionTickerRunning()
            }
            if (playbackState == Player.STATE_ENDED) {
                if (currentVideo != null) {
                    if (videoRepeatOne) {
                        activePlayer.seekTo(0L)
                        activePlayer.play()
                    }
                    syncPlaybackSnapshot()
                    return
                }
                if (sleepEndOfTrack) {
                    handleSleepEndOfTrackReached()
                    return
                }
                if (pausedAtEndBySleepTimer) {
                    syncPlaybackSnapshot()
                    return
                }
                // Always advance when a track ends and NO active crossfade is currently driving the swap!
                // Covers crossfade ON with quiet tail, short track, unknown duration, or 1-track repeat-all.
                if (!isCrossfading) {
                    reportListenOutcomeOnce(isManualSkip = false, forceFullDuration = true)
                    handleNaturalTrackEnd()
                }
            }
            syncPlaybackSnapshot()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (isDeckA != activeDeckIsA) return
            if (currentVideo != null) {
                syncPlaybackSnapshot()
                return
            }
            if (crossfadeSeconds == 0 && reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                val prevTrack = queueCoordinator.currentTrack
                if (sleepEndOfTrack) {
                    handleSleepEndOfTrackReached()
                    return
                }
                val playerIdx = activePlayer.currentMediaItemIndex
                if (playerIdx in 0 until queueCoordinator.size && playerIdx != queueCoordinator.currentIndex) {
                    reportListenOutcomeOnce(isManualSkip = false, forceFullDuration = true)
                    queueCoordinator.jumpTo(playerIdx)
                    bumpPlayToken(recordStarted = true)
                    val nextTrack = queueCoordinator.currentTrack
                    reportTransition(prevTrack, nextTrack)
                    activePlayer.volume = effectiveVolume(nextTrack)
                    saveCurrentMusicPositionAsync(nextTrack?.uri, 0L)
                }
            }
            syncPlaybackSnapshot()
        }

        override fun onPlayerError(error: PlaybackException) {
            if (isDeckA != activeDeckIsA) return
            val battery = AudioContextIntelligence.inspectBatteryRestrictions(this@TempoPlaybackService)
            TempoDiag.e("deck${if (isDeckA) "A" else "B"} onPlayerError code=${error.errorCodeName} msg=${error.message} battery=[${battery.toLogString()}]", error)
            cancelCrossfade()
            val label = currentVideo?.title ?: queueCoordinator.currentTrack?.title ?: "media"
            PlaybackEngineBridge.updateState {
                it.copy(
                    isPlaying = false,
                    isBuffering = false,
                    errorMessage = "Could not play \"$label\". Check file access or format."
                )
            }
        }
    }

    fun playTracks(
        tracks: List<Track>,
        startIndex: Int,
        autoPlay: Boolean = true,
        initialPositionMs: Long = 0L,
        preserveExplicitOrder: Boolean = false
    ) {
        if (tracks.isEmpty()) return
        queueBuildGeneration++
        queueBuildJob?.cancel()
        val generation = queueBuildGeneration

        intelligenceStore.indexTracks(tracks)
        val prevTrack = queueCoordinator.currentTrack
        val outgoingToken = playInstanceToken
        val outgoingPosMs = runCatching { activePlayer.currentPosition.coerceAtLeast(0L) }.getOrDefault(0L)
        val outgoingDurMs = runCatching { activePlayer.duration.coerceAtLeast(0L) }.getOrDefault(0L)
        val shouldReportOutgoing = currentVideo == null && prevTrack != null
        cancelCrossfade()
        pausedAtEndBySleepTimer = false
        currentVideo = null
        savedMusicTrackUri = null
        savedMusicPositionMs = 0L

        val effectiveShuffle = if (preserveExplicitOrder) false else queueCoordinator.shuffleEnabled
        val repeat = queueCoordinator.repeatMode

        if (tracks.size > ASYNC_QUEUE_THRESHOLD) {
            val clampedStart = startIndex.coerceIn(0, tracks.lastIndex)
            val useTrueShuffle = PlaybackEngineBridge.trueShuffleEnabled
            queueBuildJob = serviceScope.launch {
                val (ordered, mediaItems, startIdx) = withContext(Dispatchers.Default) {
                    val computedOrder = if (effectiveShuffle && tracks.size > 1) {
                        val anchor = tracks[clampedStart]
                        if (useTrueShuffle) {
                            SmartQueueEngine.trueShuffle(
                                tracks = tracks,
                                startWith = anchor,
                                artistCooldown = 2,
                                lastPlayedMsFor = intelligenceStore::lastPlayedMsForTrack
                            )
                        } else {
                            listOf(anchor) + tracks.filterIndexed { idx, _ -> idx != clampedStart }.shuffled()
                        }
                    } else {
                        tracks
                    }
                    val idx = if (effectiveShuffle && tracks.size > 1) 0 else clampedStart
                    val items = if (crossfadeSeconds == 0) computedOrder.map { it.toMediaItem() } else emptyList()
                    Triple(computedOrder, items, idx)
                }
                if (generation != queueBuildGeneration) return@launch
                if (shouldReportOutgoing) {
                    reportListenOutcomeSnapshot(
                        outgoing = prevTrack,
                        posMs = outgoingPosMs,
                        durMs = outgoingDurMs,
                        token = outgoingToken,
                        isManualSkip = true
                    )
                }
                if (effectiveShuffle && tracks.size > 1) {
                    queueCoordinator.setPreShuffledQueue(tracks, ordered, repeat)
                } else {
                    queueCoordinator.restoreSnapshot(
                        activeQueue = ordered,
                        originalQueue = tracks,
                        index = startIdx,
                        shuffle = effectiveShuffle,
                        repeat = repeat
                    )
                }
                commitPreparedQueueToPlayer(
                    prevTrack = prevTrack,
                    mediaItems = mediaItems,
                    autoPlay = autoPlay,
                    initialPositionMs = initialPositionMs
                )
            }
            return
        }

        if (shouldReportOutgoing) {
            reportListenOutcomeSnapshot(
                outgoing = prevTrack,
                posMs = outgoingPosMs,
                durMs = outgoingDurMs,
                token = outgoingToken,
                isManualSkip = true
            )
        }
        queueCoordinator.setQueue(
            tracks = tracks,
            startIndex = startIndex,
            shuffle = effectiveShuffle,
            repeat = repeat
        )
        val items = if (crossfadeSeconds == 0) queueCoordinator.activeQueue.map { it.toMediaItem() } else emptyList()
        commitPreparedQueueToPlayer(
            prevTrack = prevTrack,
            mediaItems = items,
            autoPlay = autoPlay,
            initialPositionMs = initialPositionMs
        )
    }

    fun playShuffledTracks(tracks: List<Track>, startWith: Track? = null, autoPlay: Boolean = true) {
        if (tracks.isEmpty()) return
        queueBuildGeneration++
        queueBuildJob?.cancel()
        val generation = queueBuildGeneration

        intelligenceStore.indexTracks(tracks)
        val prevTrack = queueCoordinator.currentTrack
        val outgoingToken = playInstanceToken
        val outgoingPosMs = runCatching { activePlayer.currentPosition.coerceAtLeast(0L) }.getOrDefault(0L)
        val outgoingDurMs = runCatching { activePlayer.duration.coerceAtLeast(0L) }.getOrDefault(0L)
        val shouldReportOutgoing = currentVideo == null && prevTrack != null
        cancelCrossfade()
        pausedAtEndBySleepTimer = false
        currentVideo = null
        savedMusicTrackUri = null
        savedMusicPositionMs = 0L

        val repeat = queueCoordinator.repeatMode
        val useTrueShuffle = PlaybackEngineBridge.trueShuffleEnabled

        if (tracks.size > ASYNC_QUEUE_THRESHOLD) {
            queueBuildJob = serviceScope.launch {
                val (ordered, mediaItems) = withContext(Dispatchers.Default) {
                    val shuffled = if (useTrueShuffle) {
                        SmartQueueEngine.trueShuffle(
                            tracks = tracks,
                            startWith = startWith,
                            artistCooldown = 2,
                            lastPlayedMsFor = intelligenceStore::lastPlayedMsForTrack
                        )
                    } else {
                        if (startWith != null) {
                            listOf(startWith) + tracks.filter { it.uri != startWith.uri }.shuffled()
                        } else {
                            tracks.shuffled()
                        }
                    }
                    val items = if (crossfadeSeconds == 0) shuffled.map { it.toMediaItem() } else emptyList()
                    shuffled to items
                }
                if (generation != queueBuildGeneration) return@launch
                if (shouldReportOutgoing) {
                    reportListenOutcomeSnapshot(
                        outgoing = prevTrack,
                        posMs = outgoingPosMs,
                        durMs = outgoingDurMs,
                        token = outgoingToken,
                        isManualSkip = true
                    )
                }
                queueCoordinator.setPreShuffledQueue(tracks, ordered, repeat)
                commitPreparedQueueToPlayer(
                    prevTrack = prevTrack,
                    mediaItems = mediaItems,
                    autoPlay = autoPlay,
                    initialPositionMs = 0L
                )
            }
            return
        }

        val shuffled = if (useTrueShuffle) {
            SmartQueueEngine.trueShuffle(
                tracks = tracks,
                startWith = startWith,
                artistCooldown = 2,
                lastPlayedMsFor = intelligenceStore::lastPlayedMsForTrack
            )
        } else {
            if (startWith != null) {
                listOf(startWith) + tracks.filter { it.uri != startWith.uri }.shuffled()
            } else {
                tracks.shuffled()
            }
        }
        if (shouldReportOutgoing) {
            reportListenOutcomeSnapshot(
                outgoing = prevTrack,
                posMs = outgoingPosMs,
                durMs = outgoingDurMs,
                token = outgoingToken,
                isManualSkip = true
            )
        }
        queueCoordinator.setPreShuffledQueue(tracks, shuffled, repeat)
        val items = if (crossfadeSeconds == 0) queueCoordinator.activeQueue.map { it.toMediaItem() } else emptyList()
        commitPreparedQueueToPlayer(
            prevTrack = prevTrack,
            mediaItems = items,
            autoPlay = autoPlay,
            initialPositionMs = 0L
        )
    }

    private fun commitPreparedQueueToPlayer(
        prevTrack: Track?,
        mediaItems: List<MediaItem>,
        autoPlay: Boolean,
        initialPositionMs: Long
    ) {
        val newTrack = queueCoordinator.currentTrack ?: return
        if (prevTrack != null && prevTrack.uri != newTrack.uri) {
            reportTransition(prevTrack, newTrack)
        }
        bumpPlayToken(recordStarted = autoPlay)

        processorA.setVideoBypass(false)
        processorB.setVideoBypass(false)
        applyAudioModToDecks()

        val startPos = initialPositionMs.coerceAtLeast(0L)
        val player = activePlayer
        standbyPlayer.stop()
        standbyPlayer.clearMediaItems()
        standbyPlayer.pauseAtEndOfMediaItems = false

        if (crossfadeSeconds > 0) {
            player.setMediaItem(newTrack.toMediaItem(), startPos)
            player.repeatMode = if (queueCoordinator.repeatMode == RepeatMode.ONE) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        } else {
            player.setMediaItems(
                mediaItems,
                queueCoordinator.currentIndex,
                startPos
            )
            // Coordinator owns shuffle order; ExoPlayer always plays sequentially!
            player.shuffleModeEnabled = false
            player.repeatMode = queueCoordinator.repeatMode.toPlayerRepeatMode()
        }
        player.pauseAtEndOfMediaItems = sleepEndOfTrack
        player.volume = effectiveVolume(newTrack)
        player.prepare()
        if (autoPlay && requestAudioFocusForPlayback()) {
            player.playWhenReady = true
            ensurePositionTickerRunning()
        } else {
            player.playWhenReady = false
        }
        rebindSession(player, forceNotify = true)
        saveCurrentMusicPositionAsync(newTrack.uri, startPos)
        PlaybackEngineBridge.updatePosition(startPos)
        syncPlaybackSnapshot(posMs = startPos)
    }

    internal fun snapshotMusicQueueState(): SavedMusicQueueState? {
        if (currentVideo != null || queueCoordinator.isEmpty) return null
        val pos = runCatching { activePlayer.currentPosition.coerceAtLeast(0L) }
            .getOrDefault(PlaybackEngineBridge.positionMs.value.coerceAtLeast(0L))
        return SavedMusicQueueState(
            activeQueue = queueCoordinator.activeQueue,
            originalQueue = queueCoordinator.getOriginalQueueSnapshot(),
            currentIndex = queueCoordinator.currentIndex.coerceIn(0, queueCoordinator.size - 1),
            positionMs = pos,
            shuffleEnabled = queueCoordinator.shuffleEnabled,
            repeatMode = queueCoordinator.repeatMode
        )
    }

    fun restoreMusicQueueState(saved: SavedMusicQueueState) {
        if (saved.activeQueue.isEmpty()) return
        intelligenceStore.indexTracks(saved.activeQueue)
        cancelCrossfade()
        pausedAtEndBySleepTimer = false
        currentVideo = null
        savedMusicTrackUri = null
        savedMusicPositionMs = 0L

        queueCoordinator.restoreSnapshot(
            activeQueue = saved.activeQueue,
            originalQueue = saved.originalQueue,
            index = saved.currentIndex,
            shuffle = saved.shuffleEnabled,
            repeat = saved.repeatMode
        )
        val restoredTrack = queueCoordinator.currentTrack ?: return
        bumpPlayToken()

        processorA.setVideoBypass(false)
        processorB.setVideoBypass(false)
        applyAudioModToDecks()

        val startPos = saved.positionMs.coerceAtLeast(0L)
        val player = activePlayer
        standbyPlayer.stop()
        standbyPlayer.clearMediaItems()
        standbyPlayer.pauseAtEndOfMediaItems = false

        if (crossfadeSeconds > 0) {
            player.setMediaItem(restoredTrack.toMediaItem(), startPos)
            player.repeatMode = if (queueCoordinator.repeatMode == RepeatMode.ONE) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        } else {
            player.setMediaItems(
                queueCoordinator.activeQueue.map { it.toMediaItem() },
                queueCoordinator.currentIndex,
                startPos
            )
            player.shuffleModeEnabled = false
            player.repeatMode = queueCoordinator.repeatMode.toPlayerRepeatMode()
        }
        player.pauseAtEndOfMediaItems = sleepEndOfTrack
        player.volume = effectiveVolume(restoredTrack)
        player.prepare()
        player.playWhenReady = false
        rebindSession(player, forceNotify = true)
        saveCurrentMusicPositionAsync(restoredTrack.uri, startPos)
        PlaybackEngineBridge.updatePosition(startPos)
        syncPlaybackSnapshot(posMs = startPos)
    }

    // Standalone VideoPlaybackController handles video playback outside MediaSessionService.

    fun togglePlayPause() {
        if (activePlayer.isPlaying || (isCrossfading && !crossfadePaused)) {
            pausePlaybackInternal()
        } else {
            resumePlaybackInternal()
        }
        syncPlaybackSnapshot()
    }

    private fun pausePlaybackInternal() {
        activePlayer.pause()
        if (isCrossfading) {
            crossfadePaused = true
            standbyPlayer.pause()
        }
        if (currentVideo == null) {
            saveCurrentMusicPositionAsync()
        }
    }

    private fun resumePlaybackInternal() {
        val battery = AudioContextIntelligence.inspectBatteryRestrictions(this)
        TempoDiag.d("resumePlaybackInternal state=${activePlayer.playbackState} items=${activePlayer.mediaItemCount} crossfading=$isCrossfading battery=[${battery.toLogString()}]")
        if (!requestAudioFocusForPlayback()) {
            TempoDiag.w("resumePlaybackInternal deferred: audio focus not granted immediately (resumeOnFocusGain=$resumeOnFocusGain)")
            return
        }
        if (pausedAtEndBySleepTimer && currentVideo == null && !queueCoordinator.isEmpty) {
            pausedAtEndBySleepTimer = false
            val outgoing = queueCoordinator.currentTrack
            val nextIdx = queueCoordinator.resolveResumeAfterSleepEndIndex()
            if (nextIdx != null) {
                val incoming = queueCoordinator.activeQueue.getOrNull(nextIdx)
                reportTransition(outgoing, incoming)
                if (crossfadeSeconds == 0 && activePlayer.mediaItemCount == queueCoordinator.size) {
                    queueCoordinator.jumpTo(nextIdx)
                    bumpPlayToken()
                    activePlayer.seekTo(nextIdx, 0L)
                    if (activePlayer.playbackState == Player.STATE_IDLE) {
                        activePlayer.prepare()
                    }
                    activePlayer.volume = effectiveVolume(incoming)
                    activePlayer.playWhenReady = true
                    activePlayer.play()
                    ensurePositionTickerRunning()
                    saveCurrentMusicPositionAsync(incoming?.uri, 0L)
                    PlaybackEngineBridge.updatePosition(0L)
                    syncPlaybackSnapshot(posMs = 0L)
                } else {
                    loadSingleTrackOnActiveDeck(nextIdx, autoPlay = true)
                }
                return
            }
            activePlayer.seekTo(0L)
            bumpPlayToken()
        }

        if (currentVideo == null && activePlayer.mediaItemCount == 0 && !queueCoordinator.isEmpty) {
            val idx = queueCoordinator.currentIndex.coerceIn(0, queueCoordinator.size - 1)
            val track = queueCoordinator.activeQueue[idx]
            val resumePos = PlaybackEngineBridge.positionMs.value.coerceAtLeast(0L)
            if (crossfadeSeconds > 0) {
                activePlayer.setMediaItem(track.toMediaItem(), resumePos)
                activePlayer.repeatMode = if (queueCoordinator.repeatMode == RepeatMode.ONE) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            } else {
                activePlayer.setMediaItems(
                    queueCoordinator.activeQueue.map { it.toMediaItem() },
                    idx,
                    resumePos
                )
                activePlayer.shuffleModeEnabled = false
                activePlayer.repeatMode = queueCoordinator.repeatMode.toPlayerRepeatMode()
            }
            activePlayer.pauseAtEndOfMediaItems = sleepEndOfTrack
            activePlayer.prepare()
        } else if (activePlayer.playbackState == Player.STATE_IDLE) {
            activePlayer.prepare()
        } else if (activePlayer.playbackState == Player.STATE_ENDED) {
            activePlayer.seekTo(0L)
        }

        applyAudioModToDecks()
        activePlayer.volume = effectiveVolume()
        rebindSession(activePlayer, forceNotify = true)
        recordCurrentTrackStartedOnce()
        activePlayer.playWhenReady = true
        activePlayer.play()
        if (isCrossfading && crossfadePaused) {
            crossfadePaused = false
            standbyPlayer.play()
        }
        ensurePositionTickerRunning()
    }

    fun seekTo(positionMs: Long) {
        cancelCrossfade()
        pausedAtEndBySleepTimer = false
        val duration = activePlayer.duration.coerceAtLeast(0L)
        val target = if (duration > 0L) positionMs.coerceIn(0L, duration) else positionMs.coerceAtLeast(0L)
        activePlayer.seekTo(target)
        activePlayer.volume = effectiveVolume()
        saveCurrentMusicPositionAsync(posMs = target)
        PlaybackEngineBridge.updatePosition(target)
        syncPlaybackSnapshot(posMs = target)
    }

    fun seekRelative(deltaMs: Long) {
        seekTo(activePlayer.currentPosition + deltaMs)
    }

    fun skipNext() {
        if (currentVideo != null || queueCoordinator.isEmpty) return
        val outgoing = queueCoordinator.currentTrack
        reportListenOutcomeOnce(isManualSkip = true)
        cancelCrossfade()
        pausedAtEndBySleepTimer = false

        val nextIdx = queueCoordinator.resolveSkipNextIndex() ?: return
        val incoming = queueCoordinator.activeQueue.getOrNull(nextIdx)
        reportTransition(outgoing, incoming)
        queueCoordinator.jumpTo(nextIdx)
        bumpPlayToken(recordStarted = true)

        if (crossfadeSeconds == 0 && activePlayer.mediaItemCount == queueCoordinator.size) {
            activePlayer.seekTo(nextIdx, 0L)
            if (requestAudioFocusForPlayback()) activePlayer.play()
            activePlayer.volume = effectiveVolume(incoming)
            saveCurrentMusicPositionAsync(incoming?.uri, 0L)
            PlaybackEngineBridge.updatePosition(0L)
            syncPlaybackSnapshot(posMs = 0L)
        } else {
            loadSingleTrackOnActiveDeck(nextIdx, autoPlay = true)
        }
    }

    fun skipPrevious() {
        if (currentVideo != null || queueCoordinator.isEmpty) return
        if (activePlayer.currentPosition > 3_500L && !pausedAtEndBySleepTimer) {
            seekTo(0L)
            return
        }
        cancelCrossfade()
        pausedAtEndBySleepTimer = false
        val prevIdx = queueCoordinator.resolveSkipPreviousIndex() ?: return
        queueCoordinator.jumpTo(prevIdx)
        bumpPlayToken(recordStarted = true)
        val incoming = queueCoordinator.currentTrack

        if (crossfadeSeconds == 0 && activePlayer.mediaItemCount == queueCoordinator.size) {
            activePlayer.seekTo(prevIdx, 0L)
            if (requestAudioFocusForPlayback()) activePlayer.play()
            activePlayer.volume = effectiveVolume(incoming)
            saveCurrentMusicPositionAsync(incoming?.uri, 0L)
            PlaybackEngineBridge.updatePosition(0L)
            syncPlaybackSnapshot(posMs = 0L)
        } else {
            loadSingleTrackOnActiveDeck(prevIdx, autoPlay = true)
        }
    }

    fun jumpToQueueIndex(index: Int) {
        if (currentVideo != null || index !in 0 until queueCoordinator.size) return
        val outgoing = queueCoordinator.currentTrack
        reportListenOutcomeOnce(isManualSkip = true)
        cancelCrossfade()
        pausedAtEndBySleepTimer = false
        val incoming = queueCoordinator.jumpTo(index) ?: return
        bumpPlayToken(recordStarted = true)
        reportTransition(outgoing, incoming)

        if (crossfadeSeconds == 0 && activePlayer.mediaItemCount == queueCoordinator.size) {
            activePlayer.seekTo(index, 0L)
            if (requestAudioFocusForPlayback()) activePlayer.play()
            activePlayer.volume = effectiveVolume(incoming)
            saveCurrentMusicPositionAsync(incoming.uri, 0L)
            PlaybackEngineBridge.updatePosition(0L)
            syncPlaybackSnapshot(posMs = 0L)
        } else {
            loadSingleTrackOnActiveDeck(index, autoPlay = true)
        }
    }

    fun removeFromQueue(index: Int) {
        if (index !in 0 until queueCoordinator.size) return
        val wasCrossfading = isCrossfading
        val res = queueCoordinator.removeAt(index)
        if (wasCrossfading) cancelCrossfade()

        if (res.queueNowEmpty) {
            activePlayer.stop()
            activePlayer.clearMediaItems()
            standbyPlayer.stop()
            standbyPlayer.clearMediaItems()
            PlaybackEngineBridge.updatePosition(0L)
            syncPlaybackSnapshot(posMs = 0L)
            return
        }

        if (currentVideo == null) {
            if (res.removedCurrent) {
                // Removing the currently playing track MUST switch BOTH audio and metadata cleanly!
                pausedAtEndBySleepTimer = false
                bumpPlayToken()
                if (crossfadeSeconds == 0 && index < activePlayer.mediaItemCount) {
                    activePlayer.removeMediaItem(index)
                    activePlayer.seekTo(queueCoordinator.currentIndex, 0L)
                    activePlayer.volume = effectiveVolume(res.newCurrentTrack)
                    saveCurrentMusicPositionAsync(res.newCurrentTrack?.uri, 0L)
                    PlaybackEngineBridge.updatePosition(0L)
                } else {
                    loadSingleTrackOnActiveDeck(queueCoordinator.currentIndex, autoPlay = activePlayer.playWhenReady)
                }
            } else if (crossfadeSeconds == 0 && index < activePlayer.mediaItemCount) {
                activePlayer.removeMediaItem(index)
            }
        }
        syncPlaybackSnapshot()
    }

    fun moveQueueItem(from: Int, to: Int) {
        if (!queueCoordinator.moveItem(from, to)) return
        cancelCrossfade()
        if (crossfadeSeconds == 0 && currentVideo == null &&
            from < activePlayer.mediaItemCount && to < activePlayer.mediaItemCount
        ) {
            activePlayer.moveMediaItem(from, to)
        }
        syncPlaybackSnapshot()
    }

    fun clearQueue() {
        cancelCrossfade()
        pausedAtEndBySleepTimer = false
        queueCoordinator.clear()
        activePlayer.stop()
        activePlayer.clearMediaItems()
        standbyPlayer.stop()
        standbyPlayer.clearMediaItems()
        PlaybackEngineBridge.updatePosition(0L)
        syncPlaybackSnapshot(posMs = 0L)
    }

    fun clearForVideoPlayback() {
        cancelCrossfade()
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        sleepEndOfTrack = false
        pausedAtEndBySleepTimer = false
        sleepGainMultiplier = 1f
        currentVideo = null
        savedMusicTrackUri = null
        savedMusicPositionMs = 0L
        queueCoordinator.clear()
        runCatching {
            deckA.pauseAtEndOfMediaItems = false
            deckA.playWhenReady = false
            deckA.stop()
            deckA.clearMediaItems()
            deckB.pauseAtEndOfMediaItems = false
            deckB.playWhenReady = false
            deckB.stop()
            deckB.clearMediaItems()
        }
        abandonAudioFocus()
        PlaybackEngineBridge.updateCrossfadeProgress(0f)
        PlaybackEngineBridge.updatePosition(0L)
        PlaybackEngineBridge.updateEnergy(0f)
        PlaybackEngineBridge.updateVisualizerBands(FloatArray(TempoDspMath.SimpleFftBars.BAND_COUNT))
        PlaybackEngineBridge.updateState { PlaybackSnapshot() }
        runCatching {
            stopForeground(STOP_FOREGROUND_REMOVE)
            getSystemService(NotificationManager::class.java)?.cancelAll()
        }
        stopSelf()
    }

    fun enqueueNext(track: Track) {
        enqueueMultipleNext(listOf(track))
    }

    fun enqueueMultipleNext(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        intelligenceStore.indexTracks(tracks)
        if (queueCoordinator.isEmpty) {
            playTracks(tracks, 0, autoPlay = true)
            return
        }
        cancelCrossfade()
        val insertIdx = (queueCoordinator.currentIndex + 1).coerceIn(0, queueCoordinator.size)
        queueCoordinator.enqueueMultipleNext(tracks)
        if (crossfadeSeconds == 0 && currentVideo == null) {
            val items = tracks.map { it.toMediaItem() }
            activePlayer.addMediaItems(insertIdx.coerceAtMost(activePlayer.mediaItemCount), items)
        }
        syncPlaybackSnapshot()
    }

    fun setShuffleEnabled(enabled: Boolean) {
        if (queueCoordinator.shuffleEnabled == enabled) return
        queueBuildGeneration++
        queueBuildJob?.cancel()
        val generation = queueBuildGeneration
        cancelCrossfade()

        if (queueCoordinator.size > ASYNC_QUEUE_THRESHOLD && currentVideo == null) {
            val activeSnap = queueCoordinator.activeQueue
            val origSnap = queueCoordinator.getOriginalQueueSnapshot()
            val curTrack = queueCoordinator.currentTrack
            val repeatSnap = queueCoordinator.repeatMode
            val useTrueShuffle = PlaybackEngineBridge.trueShuffleEnabled

            queueBuildJob = serviceScope.launch {
                val (nextQueue, nextIndex, mediaItems) = withContext(Dispatchers.Default) {
                    val anchor = curTrack ?: activeSnap.first()
                    if (enabled) {
                        val shuffled = if (useTrueShuffle) {
                            SmartQueueEngine.trueShuffle(
                                tracks = activeSnap,
                                startWith = anchor,
                                artistCooldown = 2,
                                lastPlayedMsFor = intelligenceStore::lastPlayedMsForTrack
                            )
                        } else {
                            listOf(anchor) + activeSnap.filter { it.uri != anchor.uri }.shuffled()
                        }
                        val items = if (crossfadeSeconds == 0) shuffled.map { it.toMediaItem() } else emptyList()
                        Triple(shuffled, 0, items)
                    } else {
                        val base = origSnap.ifEmpty { activeSnap }
                        val restoredIdx = curTrack?.let { c -> base.indexOfFirst { it.uri == c.uri } }?.takeIf { it >= 0 } ?: 0
                        val items = if (crossfadeSeconds == 0) base.map { it.toMediaItem() } else emptyList()
                        Triple(base, restoredIdx, items)
                    }
                }
                if (generation != queueBuildGeneration) return@launch
                queueCoordinator.restoreSnapshot(
                    activeQueue = nextQueue,
                    originalQueue = origSnap,
                    index = nextIndex,
                    shuffle = enabled,
                    repeat = repeatSnap
                )
                if (currentVideo == null && !queueCoordinator.isEmpty && crossfadeSeconds == 0) {
                    val pos = activePlayer.currentPosition.coerceAtLeast(0L)
                    val playing = activePlayer.playWhenReady
                    activePlayer.setMediaItems(
                        mediaItems,
                        queueCoordinator.currentIndex,
                        pos
                    )
                    activePlayer.shuffleModeEnabled = false
                    activePlayer.repeatMode = queueCoordinator.repeatMode.toPlayerRepeatMode()
                    activePlayer.pauseAtEndOfMediaItems = sleepEndOfTrack
                    activePlayer.prepare()
                    activePlayer.playWhenReady = playing
                }
                syncPlaybackSnapshot()
            }
            return
        }

        queueCoordinator.setShuffleEnabled(enabled)
        if (currentVideo == null && !queueCoordinator.isEmpty && crossfadeSeconds == 0) {
            // Re-sync ExoPlayer sequentially to the coordinator's new materialized order without interrupting audio
            val pos = activePlayer.currentPosition.coerceAtLeast(0L)
            val playing = activePlayer.playWhenReady
            activePlayer.setMediaItems(
                queueCoordinator.activeQueue.map { it.toMediaItem() },
                queueCoordinator.currentIndex,
                pos
            )
            activePlayer.shuffleModeEnabled = false
            activePlayer.repeatMode = queueCoordinator.repeatMode.toPlayerRepeatMode()
            activePlayer.pauseAtEndOfMediaItems = sleepEndOfTrack
            activePlayer.prepare()
            activePlayer.playWhenReady = playing
        }
        syncPlaybackSnapshot()
    }

    fun setRepeatMode(mode: RepeatMode) {
        queueCoordinator.setRepeatMode(mode)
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
        if (currentVideo != null || queueCoordinator.isEmpty) return

        val pos = activePlayer.currentPosition.coerceAtLeast(0L)
        val playing = activePlayer.playWhenReady
        cancelCrossfade()
        if (clamped > 0 && wasZero) {
            activePlayer.setMediaItem(queueCoordinator.currentTrack!!.toMediaItem(), pos)
            activePlayer.repeatMode = if (queueCoordinator.repeatMode == RepeatMode.ONE) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            activePlayer.pauseAtEndOfMediaItems = sleepEndOfTrack
            activePlayer.prepare()
            activePlayer.playWhenReady = playing
        } else if (clamped == 0) {
            activePlayer.setMediaItems(
                queueCoordinator.activeQueue.map { it.toMediaItem() },
                queueCoordinator.currentIndex,
                pos
            )
            activePlayer.shuffleModeEnabled = false
            activePlayer.repeatMode = queueCoordinator.repeatMode.toPlayerRepeatMode()
            activePlayer.pauseAtEndOfMediaItems = sleepEndOfTrack
            activePlayer.prepare()
            activePlayer.playWhenReady = playing
        }
        syncPlaybackSnapshot()
    }

    fun applyAudioMod(params: AudioModParams) {
        audioModParams = params
        applyAudioModToDecks()
    }

    fun applyEqualizer(eq: EqualizerParams) {
        equalizerParams = eq
        processorA.updateEqualizer(eq)
        processorB.updateEqualizer(eq)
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
        processorA.updateEqualizer(equalizerParams)
        processorB.updateEqualizer(equalizerParams)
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
        val prevTrack = queueCoordinator.currentTrack
        val track = queueCoordinator.jumpTo(index) ?: return
        pausedAtEndBySleepTimer = false
        bumpPlayToken(recordStarted = autoPlay)
        val player = activePlayer
        val continuous = isContinuousGaplessPair(prevTrack, track)
        val incomingAnalysis = intelligenceStore.analysisForUri(track.uri)
        val startOffsetMs = if (!continuous && crossfadeSeconds > 0 && incomingAnalysis != null && track.durationMs > 4_000L) {
            incomingAnalysis.leadingSilenceMs.coerceIn(0L, (track.durationMs - 2_000L).coerceAtLeast(0L))
        } else {
            0L
        }
        player.setMediaItem(track.toMediaItem(), startOffsetMs)
        player.repeatMode = if (crossfadeSeconds > 0) {
            if (queueCoordinator.repeatMode == RepeatMode.ONE) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        } else {
            queueCoordinator.repeatMode.toPlayerRepeatMode()
        }
        player.pauseAtEndOfMediaItems = sleepEndOfTrack && currentVideo == null
        player.volume = effectiveVolume(track, snapGain = true)
        player.prepare()
        player.playWhenReady = autoPlay && requestAudioFocusForPlayback()
        if (player.playWhenReady) {
            ensurePositionTickerRunning()
        }
        applyAudioModToDecks()
        rebindSession(player, forceNotify = true)
        saveCurrentMusicPositionAsync(track.uri, startOffsetMs)
        PlaybackEngineBridge.updatePosition(startOffsetMs)
        syncPlaybackSnapshot(posMs = startOffsetMs)
    }

    private fun handleNaturalTrackEnd() {
        val prev = queueCoordinator.currentTrack
        val nextIdx = queueCoordinator.resolveNaturalEndIndex(sleepEndOfTrack = sleepEndOfTrack)
        if (nextIdx != null) {
            val incoming = queueCoordinator.activeQueue.getOrNull(nextIdx)
            reportTransition(prev, incoming)
            loadSingleTrackOnActiveDeck(nextIdx, autoPlay = true)
        }
    }

    internal var positionTickerTicksForTesting: Int = 0
        private set
    internal val isPositionTickerActiveForTesting: Boolean
        get() = positionTickerJob?.isActive == true

    private fun ensurePositionTickerRunning() {
        val player = activePlayer
        val shouldRun = player.isPlaying ||
            player.playWhenReady ||
            player.playbackState == Player.STATE_BUFFERING ||
            (isCrossfading && !crossfadePaused)
        if (!shouldRun) return
        if (positionTickerJob?.isActive == true) return
        positionTickerJob = serviceScope.launch {
            while (true) {
                val p = activePlayer
                val playing = p.isPlaying
                val buffering = p.playbackState == Player.STATE_BUFFERING
                val active = playing || buffering || (isCrossfading && !crossfadePaused)
                if (!active) {
                    activeProcessor.setTailSilenceDetectionEnabled(false)
                    standbyProcessor.setTailSilenceDetectionEnabled(false)
                    break
                }

                positionTickerTicksForTesting++
                val pos = p.currentPosition.coerceAtLeast(0L)
                val dur = p.duration.coerceAtLeast(0L)
                PlaybackEngineBridge.updatePosition(pos)

                // Periodically save active resume position (~every 5s)
                if (playing) {
                    val now = System.currentTimeMillis()
                    val track = queueCoordinator.currentTrack
                    if (track != null && shouldSavePeriodicPlayback(lastMusicSavedAtMs, now)) {
                        saveCurrentMusicPositionAsync(track.uri, pos)
                    }
                }

                // Arm live trailing-silence RMS detector ONLY inside final 5s when unanalyzed & not continuous
                val outgoing = queueCoordinator.currentTrack
                val nextIdxForCheck = queueCoordinator.resolveNaturalEndIndex(sleepEndOfTrack = sleepEndOfTrack)
                val incomingForCheck = nextIdxForCheck?.let { queueCoordinator.activeQueue.getOrNull(it) }
                val outgoingAnalysis = outgoing?.let { intelligenceStore.analysisForUri(it.uri) }
                val isContinuous = isContinuousGaplessPair(outgoing, incomingForCheck)

                val canMonitorTail = playing &&
                    currentVideo == null &&
                    crossfadeSeconds > 0 &&
                    !isCrossfading &&
                    !sleepEndOfTrack &&
                    !isContinuous &&
                    outgoingAnalysis == null &&
                    queueCoordinator.size > 1 &&
                    queueCoordinator.repeatMode != RepeatMode.ONE &&
                    dur >= 4_000L &&
                    (dur - pos) in 1L..5_000L
                activeProcessor.setTailSilenceDetectionEnabled(canMonitorTail)
                standbyProcessor.setTailSilenceDetectionEnabled(false)

                // Trigger equal-power dual-deck crossfade when eligible and pair is not continuous/gapless
                if (playing && currentVideo == null && !isContinuous) {
                    val tailQuiet = if (PlaybackEngineBridge.smartCrossfadeEnabled && outgoing != null) {
                        outgoingAnalysis?.tailIsQuiet ?: false
                    } else false
                    val effectiveDur = if (crossfadeSeconds > 0 && outgoingAnalysis != null && dur > 4_000L) {
                        val trimMs = outgoingAnalysis.trailingSilenceMs.coerceIn(0L, (dur - 2_000L).coerceAtLeast(0L))
                        (dur - trimMs).coerceAtLeast(4_000L)
                    } else dur
                    val xf = queueCoordinator.crossfadeTarget(
                        crossfadeSeconds = crossfadeSeconds,
                        durationMs = effectiveDur,
                        positionMs = pos,
                        isCrossfading = isCrossfading,
                        sleepEndOfTrack = sleepEndOfTrack,
                        tailIsQuiet = tailQuiet
                    )
                    if (xf != null) {
                        beginCrossfade(xf.first, xf.second)
                    }
                }

                delay(if (playing) 120L else 250L)
            }
            positionTickerJob = null
        }
    }

    private fun handleQuietEndingDetected(isDeckA: Boolean) {
        if (isDeckA != activeDeckIsA || currentVideo != null) return
        val player = activePlayer
        if (!player.isPlaying || isCrossfading) return
        val outgoing = queueCoordinator.currentTrack
        val nextIdx = queueCoordinator.resolveNaturalEndIndex(sleepEndOfTrack = sleepEndOfTrack)
        val incoming = nextIdx?.let { queueCoordinator.activeQueue.getOrNull(it) }
        if (isContinuousGaplessPair(outgoing, incoming)) return
        val dur = player.duration.coerceAtLeast(outgoing?.durationMs ?: 0L)
        val pos = player.currentPosition.coerceAtLeast(0L)
        if (dur <= 0L || dur - pos > 5_500L) return
        val xf = queueCoordinator.resolveImmediateCrossfadeTarget(
            crossfadeSeconds = crossfadeSeconds,
            durationMs = dur,
            isCrossfading = isCrossfading,
            sleepEndOfTrack = sleepEndOfTrack
        ) ?: return
        activeProcessor.setTailSilenceDetectionEnabled(false)
        beginCrossfade(xf.first, xf.second)
    }

    private fun beginCrossfade(nextIdx: Int, durationMs: Long) {
        val nextTrack = queueCoordinator.activeQueue.getOrNull(nextIdx) ?: return
        val outgoing = activePlayer
        val incoming = standbyPlayer
        val outgoingTrack = queueCoordinator.currentTrack

        isCrossfading = true
        crossfadePaused = false
        crossfadeTargetIdx = nextIdx
        crossfadeDurationMs = durationMs.coerceAtLeast(1L)
        crossfadeElapsedMs = 0L

        val incomingAnalysis = intelligenceStore.analysisForUri(nextTrack.uri)
        val startOffsetMs = if (!isContinuousGaplessPair(outgoingTrack, nextTrack) &&
            crossfadeSeconds > 0 && incomingAnalysis != null && nextTrack.durationMs > 4_000L
        ) {
            incomingAnalysis.leadingSilenceMs.coerceIn(0L, (nextTrack.durationMs - 2_000L).coerceAtLeast(0L))
        } else {
            0L
        }
        incoming.setMediaItem(nextTrack.toMediaItem(), startOffsetMs)
        standbyProcessor.setVideoBypass(false)
        standbyProcessor.updateParams(audioModParams)
        standbyProcessor.updateEqualizer(equalizerParams)
        incoming.playbackParameters = outgoing.playbackParameters
        incoming.volume = 0f
        incoming.prepare()
        incoming.playWhenReady = outgoing.isPlaying

        crossfadeJob?.cancel()
        crossfadeJob = serviceScope.launch {
            activeProcessor.setNormalizationGain(trackGainMultiplier(outgoingTrack), snap = false)
            standbyProcessor.setNormalizationGain(trackGainMultiplier(nextTrack), snap = true)
            var lastTickMs = System.currentTimeMillis()
            while (true) {
                val now = System.currentTimeMillis()
                val delta = (now - lastTickMs).coerceIn(0L, 250L)
                lastTickMs = now

                if (!crossfadePaused) {
                    crossfadeElapsedMs += delta
                    val progress = (crossfadeElapsedMs.toFloat() / crossfadeDurationMs.toFloat()).coerceIn(0f, 1f)
                    val (outGain, inGain) = TempoDspMath.equalPowerGains(progress)
                    outgoing.volume = (outGain * sleepGainMultiplier * duckGainMultiplier).coerceIn(0f, 1f)
                    incoming.volume = (inGain * sleepGainMultiplier * duckGainMultiplier).coerceIn(0f, 1f)
                    PlaybackEngineBridge.updateCrossfadeProgress(progress)
                    if (progress >= 1f) break
                }
                delay(40L)
            }

            // Record natural completion & Vibe Graph transition once
            reportListenOutcomeOnce(isManualSkip = false, forceFullDuration = true)
            reportTransition(outgoingTrack, nextTrack)

            outgoing.stop()
            outgoing.clearMediaItems()
            outgoing.volume = effectiveVolume()

            activeDeckIsA = !activeDeckIsA
            queueCoordinator.jumpTo(crossfadeTargetIdx)
            bumpPlayToken(recordStarted = true)

            isCrossfading = false
            crossfadePaused = false
            crossfadeTargetIdx = -1
            incoming.pauseAtEndOfMediaItems = sleepEndOfTrack && currentVideo == null
            incoming.volume = effectiveVolume(nextTrack)
            saveCurrentMusicPositionAsync(nextTrack.uri, incoming.currentPosition)
            rebindSession(activePlayer, forceNotify = true)
            ensurePositionTickerRunning()
            PlaybackEngineBridge.updateCrossfadeProgress(0f)
            PlaybackEngineBridge.updateState { it.copy(isCrossfading = false) }
            syncPlaybackSnapshot()
        }
    }

    private fun cancelCrossfade() {
        if (!isCrossfading && crossfadeJob == null) return
        crossfadeJob?.cancel()
        crossfadeJob = null
        isCrossfading = false
        crossfadePaused = false
        crossfadeTargetIdx = -1
        crossfadeElapsedMs = 0L
        standbyPlayer.stop()
        standbyPlayer.clearMediaItems()
        activePlayer.volume = effectiveVolume()
        PlaybackEngineBridge.updateCrossfadeProgress(0f)
        PlaybackEngineBridge.updateState { it.copy(isCrossfading = false) }
    }

    fun startSleepTimerMinutes(minutes: Int) {
        sleepTimerJob?.cancel()
        sleepEndOfTrack = false
        pausedAtEndBySleepTimer = false
        activePlayer.pauseAtEndOfMediaItems = false
        standbyPlayer.pauseAtEndOfMediaItems = false
        val totalMs = minutes.coerceAtLeast(1) * 60_000L
        sleepTimerJob = serviceScope.launch {
            var remaining = totalMs
            while (remaining > 0L) {
                sleepGainMultiplier = TempoDspMath.sleepFadeGain(remaining)
                if (!isCrossfading) {
                    activePlayer.volume = effectiveVolume()
                }
                PlaybackEngineBridge.updateState {
                    it.copy(sleepTimerRemainingMs = remaining, sleepTimerEndOfTrack = false)
                }
                delay(250L)
                remaining -= 250L
            }
            pausePlaybackInternal()
            sleepGainMultiplier = 1f
            refreshActiveVolume()
            PlaybackEngineBridge.updateState {
                it.copy(sleepTimerRemainingMs = null, sleepTimerEndOfTrack = false)
            }
        }
    }

    fun startSleepTimerEndOfTrack() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        sleepEndOfTrack = true
        pausedAtEndBySleepTimer = false
        if (currentVideo == null) {
            activePlayer.pauseAtEndOfMediaItems = true
        }
        standbyPlayer.pauseAtEndOfMediaItems = false
        sleepGainMultiplier = 1f
        refreshActiveVolume()
        PlaybackEngineBridge.updateState {
            it.copy(sleepTimerRemainingMs = null, sleepTimerEndOfTrack = true)
        }
    }

    fun cancelSleepTimer() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        sleepEndOfTrack = false
        pausedAtEndBySleepTimer = false
        activePlayer.pauseAtEndOfMediaItems = false
        standbyPlayer.pauseAtEndOfMediaItems = false
        sleepGainMultiplier = 1f
        refreshActiveVolume()
        PlaybackEngineBridge.updateState {
            it.copy(sleepTimerRemainingMs = null, sleepTimerEndOfTrack = false)
        }
    }

    internal fun rebindSession(player: ExoPlayer, forceNotify: Boolean = false) {
        val deckSwitched = PlaybackEngineBridge.activePlayerRef !== player
        PlaybackEngineBridge.activePlayerRef = player
        activeDeckIsA = (player === deckA)
        if (deckSwitched || forceNotify) {
            TempoDiag.d("rebindSession deck=${if (activeDeckIsA) "A" else "B"} switched=$deckSwitched force=$forceNotify playing=${player.isPlaying}")
            sessionPlayer.notifyActiveDeckState()
            runCatching { mediaSession?.let { onUpdateNotification(it, false) } }
        }
    }

    private fun syncPlaybackSnapshot(
        posMs: Long = activePlayer.currentPosition.coerceAtLeast(0L),
        durMs: Long = activePlayer.duration.coerceAtLeast(0L)
    ) {
        val player = activePlayer
        val track = if (currentVideo == null) queueCoordinator.currentTrack else null
        PlaybackEngineBridge.updatePosition(posMs)
        PlaybackEngineBridge.updateState {
            it.copy(
                currentTrack = track,
                currentVideo = currentVideo,
                queue = queueCoordinator.activeQueue,
                currentIndex = queueCoordinator.currentIndex,
                isPlaying = player.isPlaying,
                isBuffering = player.playbackState == Player.STATE_BUFFERING,
                durationMs = if (durMs > 0L) durMs else (track?.durationMs ?: currentVideo?.durationMs ?: 0L),
                shuffleEnabled = queueCoordinator.shuffleEnabled,
                repeatMode = queueCoordinator.repeatMode,
                isCrossfading = isCrossfading,
                videoSpeed = videoSpeed,
                sleepTimerEndOfTrack = sleepEndOfTrack
            )
        }
    }

    /**
     * Single persistent MediaSession Player instance routing all notification, lock-screen,
     * Bluetooth, and external MediaController reads/writes dynamically to whichever ExoPlayer
     * deck (`deckA` or `deckB`) is currently active — never reassigning `mediaSession.player`.
     */
    private inner class SessionRoutingPlayer(initialPlayer: Player) : ForwardingPlayer(initialPlayer) {

        private val listeners = java.util.concurrent.CopyOnWriteArraySet<Player.Listener>()
        private val deck: ExoPlayer get() = this@TempoPlaybackService.activePlayer

        private fun mergeAvailableCommands(base: Player.Commands): Player.Commands {
            return base.buildUpon()
                .add(Player.COMMAND_PLAY_PAUSE)
                .add(Player.COMMAND_GET_CURRENT_MEDIA_ITEM)
                .add(Player.COMMAND_GET_METADATA)
                .add(Player.COMMAND_GET_TIMELINE)
                .add(Player.COMMAND_SEEK_TO_NEXT)
                .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                .add(Player.COMMAND_SEEK_TO_PREVIOUS)
                .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                .add(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
                .build()
        }

        fun notifyMetadataChanged() {
            val enriched = getMediaMetadata()
            listeners.forEach { it.onMediaMetadataChanged(enriched) }
        }

        fun createDeckForwardListener(isDeckA: Boolean): Player.Listener = object : Player.Listener {
            override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
                if (isDeckA == activeDeckIsA) listeners.forEach { it.onTimelineChanged(timeline, reason) }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (isDeckA == activeDeckIsA) listeners.forEach { it.onMediaItemTransition(mediaItem, reason) }
            }

            override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                if (isDeckA == activeDeckIsA) {
                    val enriched = enrichMediaMetadata(mediaMetadata, queueCoordinator.currentTrack)
                    listeners.forEach { it.onMediaMetadataChanged(enriched) }
                }
            }

            override fun onPlaylistMetadataChanged(mediaMetadata: MediaMetadata) {
                if (isDeckA == activeDeckIsA) listeners.forEach { it.onPlaylistMetadataChanged(mediaMetadata) }
            }

            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                if (isDeckA == activeDeckIsA) listeners.forEach { it.onTracksChanged(tracks) }
            }

            override fun onIsLoadingChanged(isLoading: Boolean) {
                if (isDeckA == activeDeckIsA) listeners.forEach { it.onIsLoadingChanged(isLoading) }
            }

            override fun onAvailableCommandsChanged(availableCommands: Player.Commands) {
                if (isDeckA == activeDeckIsA) {
                    val merged = mergeAvailableCommands(availableCommands)
                    listeners.forEach { it.onAvailableCommandsChanged(merged) }
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (isDeckA == activeDeckIsA) listeners.forEach { it.onPlaybackStateChanged(playbackState) }
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (isDeckA == activeDeckIsA) listeners.forEach { it.onPlayWhenReadyChanged(playWhenReady, reason) }
            }

            override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
                if (isDeckA == activeDeckIsA) listeners.forEach { it.onPlaybackSuppressionReasonChanged(playbackSuppressionReason) }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isDeckA == activeDeckIsA) listeners.forEach { it.onIsPlayingChanged(isPlaying) }
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                if (isDeckA == activeDeckIsA) listeners.forEach { it.onRepeatModeChanged(repeatMode) }
            }

            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                if (isDeckA == activeDeckIsA) listeners.forEach { it.onShuffleModeEnabledChanged(shuffleModeEnabled) }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (isDeckA == activeDeckIsA) listeners.forEach { it.onPlayerError(error) }
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                if (isDeckA == activeDeckIsA) listeners.forEach { it.onPositionDiscontinuity(oldPosition, newPosition, reason) }
            }

            override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
                if (isDeckA == activeDeckIsA) listeners.forEach { it.onPlaybackParametersChanged(playbackParameters) }
            }

            override fun onAudioAttributesChanged(audioAttributes: AudioAttributes) {
                if (isDeckA == activeDeckIsA) listeners.forEach { it.onAudioAttributesChanged(audioAttributes) }
            }

            override fun onVolumeChanged(volume: Float) {
                if (isDeckA == activeDeckIsA) listeners.forEach { it.onVolumeChanged(volume) }
            }

            override fun onEvents(player: Player, events: Player.Events) {
                if (isDeckA == activeDeckIsA) listeners.forEach { it.onEvents(this@SessionRoutingPlayer, events) }
            }
        }

        fun notifyActiveDeckState() {
            val d = deck
            val timeline = d.currentTimeline
            val item = d.currentMediaItem
            val meta = enrichMediaMetadata(d.mediaMetadata, queueCoordinator.currentTrack)
            val state = d.playbackState
            val pwr = d.playWhenReady
            val playing = d.isPlaying
            val cmds = mergeAvailableCommands(d.availableCommands)
            listeners.forEach { listener ->
                listener.onTimelineChanged(timeline, Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED)
                listener.onMediaItemTransition(item, Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED)
                listener.onMediaMetadataChanged(meta)
                listener.onPlaybackStateChanged(state)
                listener.onPlayWhenReadyChanged(pwr, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                listener.onIsPlayingChanged(playing)
                listener.onAvailableCommandsChanged(cmds)
            }
        }

        override fun addListener(listener: Player.Listener) {
            listeners.add(listener)
        }

        override fun removeListener(listener: Player.Listener) {
            listeners.remove(listener)
        }

        override fun getApplicationLooper(): android.os.Looper = deck.applicationLooper
        override fun getAudioAttributes(): AudioAttributes = deck.audioAttributes
        override fun getAvailableCommands(): Player.Commands = mergeAvailableCommands(deck.availableCommands)
        override fun isCommandAvailable(command: Int): Boolean = availableCommands.contains(command)
        override fun getPlaybackState(): Int = deck.playbackState
        override fun getPlaybackSuppressionReason(): Int = deck.playbackSuppressionReason
        override fun isPlaying(): Boolean = deck.isPlaying || (isCrossfading && !crossfadePaused)
        override fun getPlayerError(): PlaybackException? = deck.playerError
        override fun getPlayWhenReady(): Boolean = deck.playWhenReady
        override fun getPlaybackParameters(): PlaybackParameters = deck.playbackParameters
        override fun setPlaybackParameters(playbackParameters: PlaybackParameters) {
            deck.playbackParameters = playbackParameters
        }
        override fun getRepeatMode(): Int = deck.repeatMode
        override fun setRepeatMode(repeatMode: Int) {
            deck.repeatMode = repeatMode
        }
        override fun getShuffleModeEnabled(): Boolean = deck.shuffleModeEnabled
        override fun setShuffleModeEnabled(shuffleModeEnabled: Boolean) {
            deck.shuffleModeEnabled = shuffleModeEnabled
        }
        override fun isLoading(): Boolean = deck.isLoading
        override fun getSeekBackIncrement(): Long = deck.seekBackIncrement
        override fun getSeekForwardIncrement(): Long = deck.seekForwardIncrement
        override fun getMaxSeekToPreviousPosition(): Long = deck.maxSeekToPreviousPosition
        override fun getCurrentTimeline(): androidx.media3.common.Timeline = deck.currentTimeline
        override fun getCurrentPeriodIndex(): Int = deck.currentPeriodIndex
        override fun getCurrentMediaItemIndex(): Int = deck.currentMediaItemIndex
        override fun getNextMediaItemIndex(): Int = deck.nextMediaItemIndex
        override fun getPreviousMediaItemIndex(): Int = deck.previousMediaItemIndex
        override fun getCurrentMediaItem(): MediaItem? = deck.currentMediaItem
        override fun getMediaItemCount(): Int = deck.mediaItemCount
        override fun getMediaItemAt(index: Int): MediaItem = deck.getMediaItemAt(index)
        override fun getDuration(): Long {
            val d = deck.duration
            if (d > 0L && d != androidx.media3.common.C.TIME_UNSET) return d
            val fallback = queueCoordinator.currentTrack?.durationMs ?: currentVideo?.durationMs ?: 0L
            return if (fallback > 0L) fallback else d
        }
        override fun getCurrentPosition(): Long = deck.currentPosition
        override fun getBufferedPosition(): Long = deck.bufferedPosition
        override fun getBufferedPercentage(): Int = deck.bufferedPercentage
        override fun getTotalBufferedDuration(): Long = deck.totalBufferedDuration
        override fun isCurrentMediaItemDynamic(): Boolean = deck.isCurrentMediaItemDynamic
        override fun isCurrentMediaItemLive(): Boolean = deck.isCurrentMediaItemLive
        override fun getCurrentLiveOffset(): Long = deck.currentLiveOffset
        override fun isCurrentMediaItemSeekable(): Boolean =
            deck.isCurrentMediaItemSeekable ||
                (queueCoordinator.currentTrack?.durationMs ?: currentVideo?.durationMs ?: 0L) > 0L
        override fun isPlayingAd(): Boolean = deck.isPlayingAd
        override fun getCurrentAdGroupIndex(): Int = deck.currentAdGroupIndex
        override fun getCurrentAdIndexInAdGroup(): Int = deck.currentAdIndexInAdGroup
        override fun getContentDuration(): Long {
            val d = deck.contentDuration
            if (d > 0L && d != androidx.media3.common.C.TIME_UNSET) return d
            val fallback = queueCoordinator.currentTrack?.durationMs ?: currentVideo?.durationMs ?: 0L
            return if (fallback > 0L) fallback else d
        }
        override fun getContentPosition(): Long = deck.contentPosition
        override fun getContentBufferedPosition(): Long = deck.contentBufferedPosition
        override fun getTrackSelectionParameters(): androidx.media3.common.TrackSelectionParameters = deck.trackSelectionParameters
        override fun setTrackSelectionParameters(parameters: androidx.media3.common.TrackSelectionParameters) {
            deck.trackSelectionParameters = parameters
        }
        override fun getMediaMetadata(): MediaMetadata =
            enrichMediaMetadata(deck.mediaMetadata, queueCoordinator.currentTrack)
        override fun getPlaylistMetadata(): MediaMetadata = deck.playlistMetadata
        override fun setPlaylistMetadata(mediaMetadata: MediaMetadata) {
            deck.playlistMetadata = mediaMetadata
        }
        override fun getCurrentTracks(): androidx.media3.common.Tracks = deck.currentTracks
        override fun getVideoSize(): androidx.media3.common.VideoSize = deck.videoSize
        override fun getVolume(): Float = deck.volume
        override fun setVolume(volume: Float) {
            deck.volume = volume
        }
        override fun getDeviceInfo(): androidx.media3.common.DeviceInfo = deck.deviceInfo
        override fun getDeviceVolume(): Int = deck.deviceVolume
        override fun isDeviceMuted(): Boolean = deck.isDeviceMuted
        @Suppress("OVERRIDE_DEPRECATION")
        override fun setDeviceVolume(volume: Int) {
            deck.setDeviceVolume(volume)
        }
        @Suppress("OVERRIDE_DEPRECATION")
        override fun increaseDeviceVolume() {
            deck.increaseDeviceVolume()
        }
        @Suppress("OVERRIDE_DEPRECATION")
        override fun decreaseDeviceVolume() {
            deck.decreaseDeviceVolume()
        }
        @Suppress("OVERRIDE_DEPRECATION")
        override fun setDeviceMuted(muted: Boolean) {
            deck.setDeviceMuted(muted)
        }

        override fun prepare() = deck.prepare()
        override fun stop() = deck.stop()
        override fun seekBack() = this@TempoPlaybackService.seekRelative(-deck.seekBackIncrement)
        override fun seekForward() = this@TempoPlaybackService.seekRelative(deck.seekForwardIncrement)
        override fun seekToDefaultPosition() = this@TempoPlaybackService.seekTo(0L)
        override fun seekToDefaultPosition(mediaItemIndex: Int) = this@TempoPlaybackService.jumpToQueueIndex(mediaItemIndex)
        override fun seekTo(mediaItemIndex: Int, positionMs: Long) {
            if (mediaItemIndex == deck.currentMediaItemIndex) {
                this@TempoPlaybackService.seekTo(positionMs)
            } else {
                this@TempoPlaybackService.jumpToQueueIndex(mediaItemIndex)
            }
        }

        override fun play() = resumePlaybackInternal().also { syncPlaybackSnapshot() }
        override fun pause() = pausePlaybackInternal().also { syncPlaybackSnapshot() }
        override fun setPlayWhenReady(playWhenReady: Boolean) {
            if (playWhenReady) resumePlaybackInternal() else pausePlaybackInternal()
            syncPlaybackSnapshot()
        }

        override fun seekTo(positionMs: Long) = this@TempoPlaybackService.seekTo(positionMs)
        override fun seekToNext() = skipNext()
        override fun seekToNextMediaItem() = skipNext()
        override fun seekToPrevious() = skipPrevious()
        override fun seekToPreviousMediaItem() = skipPrevious()
        override fun hasNextMediaItem(): Boolean =
            currentVideo == null && queueCoordinator.resolveSkipNextIndex() != null
        override fun hasPreviousMediaItem(): Boolean =
            currentVideo == null && !queueCoordinator.isEmpty
    }

    internal val sessionPlayerForTesting: Player get() = sessionPlayer
    internal val wrappedDeckPlayerForTesting: Player get() = activePlayer
    internal val standbyDeckPlayerForTesting: ExoPlayer get() = standbyPlayer

    private val fetchedArtworkBytesByUri = java.util.concurrent.ConcurrentHashMap<String, ByteArray>()

    private val fetchedArtworkUriByUri = java.util.concurrent.ConcurrentHashMap<String, String>()

    private val artworkCacheDir: java.io.File
        get() = java.io.File(cacheDir, "artwork").apply { if (!exists()) mkdirs() }

    private fun artworkFileProviderUri(file: java.io.File): Uri? = runCatching {
        androidx.core.content.FileProvider.getUriForFile(this, "${packageName}.fileprovider", file)
    }.getOrNull()

    private val defaultArtworkUri: Uri? by lazy {
        runCatching {
            val dest = java.io.File(artworkCacheDir, "default_artwork.png")
            if (!dest.exists() || dest.length() == 0L) {
                dest.writeBytes(defaultArtworkBytes)
            }
            artworkFileProviderUri(dest)
        }.getOrNull()
    }

    private fun persistFetchedArtworkUriAsync(trackUri: String, bytes: ByteArray) {
        serviceScope.launch(Dispatchers.IO) {
            runCatching {
                val digest = java.security.MessageDigest.getInstance("SHA-1")
                    .digest(trackUri.toByteArray(Charsets.UTF_8))
                val key = digest.take(10).joinToString("") { "%02x".format(it) }
                val dest = java.io.File(artworkCacheDir, "fetched_$key.img")
                dest.writeBytes(bytes)
                val uri = artworkFileProviderUri(dest)?.toString()
                if (uri != null) {
                    fetchedArtworkUriByUri[trackUri] = uri
                }
            }
        }
    }

    private val defaultArtworkBytes: ByteArray by lazy {
        val size = 512
        val bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        val bgPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            shader = android.graphics.LinearGradient(
                0f, 0f, size.toFloat(), size.toFloat(),
                android.graphics.Color.parseColor("#2A2D38"),
                android.graphics.Color.parseColor("#181A22"),
                android.graphics.Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), bgPaint)
        runCatching {
            val d = androidx.core.content.ContextCompat.getDrawable(this, R.drawable.ic_ui_music_note)?.mutate()
            if (d != null) {
                d.setTint(android.graphics.Color.parseColor("#E8EAF2"))
                val pad = (size * 0.24f).toInt()
                d.setBounds(pad, pad, size - pad, size - pad)
                d.draw(canvas)
            }
        }
        java.io.ByteArrayOutputStream().use { out ->
            bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 92, out)
            bmp.recycle()
            out.toByteArray()
        }
    }

    private fun enrichMediaMetadata(base: MediaMetadata, track: Track?): MediaMetadata {
        val builder = base.buildUpon()
        if (track != null) {
            if (base.title.isNullOrBlank()) builder.setTitle(track.title)
            if (base.artist.isNullOrBlank()) builder.setArtist(track.artist)
            if (base.albumTitle.isNullOrBlank()) builder.setAlbumTitle(track.album)
            val durMs = track.durationMs
            if (durMs > 0L && (base.durationMs == null || base.durationMs == androidx.media3.common.C.TIME_UNSET || base.durationMs!! <= 0L)) {
                builder.setDurationMs(durMs)
            }
            val fetchedBytes = fetchedArtworkBytesByUri[track.uri]
            val fetchedUri = fetchedArtworkUriByUri[track.uri]
            when {
                fetchedBytes != null && fetchedBytes.isNotEmpty() -> {
                    builder.setArtworkData(fetchedBytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                    builder.setArtworkUri(fetchedUri?.let(Uri::parse))
                }
                base.artworkData == null && base.artworkUri == null && !track.albumArtUri.isNullOrBlank() -> {
                    builder.setArtworkUri(Uri.parse(track.albumArtUri))
                }
                base.artworkData == null && base.artworkUri == null -> {
                    val defUri = defaultArtworkUri
                    if (defUri != null) {
                        builder.setArtworkUri(defUri)
                    } else {
                        builder.setArtworkData(defaultArtworkBytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                    }
                }
            }
        } else if (base.artworkData == null && base.artworkUri == null) {
            val defUri = defaultArtworkUri
            if (defUri != null) {
                builder.setArtworkUri(defUri)
            } else {
                builder.setArtworkData(defaultArtworkBytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
            }
        }
        return builder.build()
    }

    private fun Track.toMediaItem(): MediaItem {
        val artworkUriStr = resolveQueueArtworkUri(
            fetchedArtworkUri = fetchedArtworkUriByUri[uri],
            albumArtUri = albumArtUri,
            defaultArtworkUri = defaultArtworkUri?.toString()
        )
        val metaBuilder = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album)
        if (durationMs > 0L) {
            metaBuilder.setDurationMs(durationMs)
        }
        if (!artworkUriStr.isNullOrBlank()) {
            metaBuilder.setArtworkUri(Uri.parse(artworkUriStr))
        }
        return MediaItem.Builder()
            .setMediaId(id)
            .setUri(Uri.parse(uri))
            .setMediaMetadata(metaBuilder.build())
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
        internal const val PERIODIC_SAVE_INTERVAL_MS = 5_000L
        internal const val ASYNC_QUEUE_THRESHOLD = 128

        internal fun resolveQueueArtworkUri(
            fetchedArtworkUri: String?,
            albumArtUri: String?,
            defaultArtworkUri: String?
        ): String? = when {
            !fetchedArtworkUri.isNullOrBlank() -> fetchedArtworkUri
            !albumArtUri.isNullOrBlank() -> albumArtUri
            !defaultArtworkUri.isNullOrBlank() -> defaultArtworkUri
            else -> null
        }

        internal fun shouldSavePeriodicPlayback(
            lastSavedAtMs: Long,
            nowMs: Long,
            intervalMs: Long = PERIODIC_SAVE_INTERVAL_MS
        ): Boolean = nowMs - lastSavedAtMs >= intervalMs
    }
}
