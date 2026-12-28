package com.example.playback

import com.example.data.model.RepeatMode
import com.example.data.model.Track
import com.example.intelligence.SmartQueueEngine
import kotlin.random.Random

/**
 * Pure, single-source-of-truth queue coordinator shared by TempoPlaybackService and unit tests.
 *
 * Guarantees:
 * - [activeQueue] is always the exact order played, displayed in "Up next", and mutated by edits.
 * - Under shuffle, [activeQueue] holds the materialized shuffled order (with current track kept
 *   at the active index) while [originalQueue] preserves the unshuffled order for restoration.
 * - Turning shuffle off restores [originalQueue] anchored on the currently playing track.
 * - [enqueueNext] always inserts immediately after [currentIndex] so "Play next" truly plays next.
 * - [shouldCrossfade] and [resolveNaturalEndIndex] cover quiet tails, short tracks, unknown
 *   duration, repeat-all with a single track, repeat-one, and sleep-at-end-of-track.
 */
class PlaybackQueueCoordinator(
    private val random: Random = Random.Default,
    private val useTrueShuffleProvider: () -> Boolean = { PlaybackEngineBridge.trueShuffleEnabled },
    private val lastPlayedMsProvider: (Track) -> Long = {
        PlaybackEngineBridge.trackLastPlayedMsProvider?.invoke(it) ?: 0L
    }
) {
    private var originalQueue: MutableList<Track> = mutableListOf()
    private val _activeQueue: MutableList<Track> = mutableListOf()
    private var _activeQueueSnapshot: List<Track> = emptyList()

    private fun refreshActiveQueueSnapshot() {
        _activeQueueSnapshot = if (_activeQueue.isEmpty()) emptyList() else _activeQueue.toList()
    }

    var currentIndex: Int = -1
        private set

    var shuffleEnabled: Boolean = false
        private set

    var repeatMode: RepeatMode = RepeatMode.OFF
        private set

    val activeQueue: List<Track> get() = _activeQueueSnapshot
    val size: Int get() = _activeQueue.size
    val currentTrack: Track? get() = _activeQueue.getOrNull(currentIndex)
    val isEmpty: Boolean get() = _activeQueue.isEmpty()

    fun setQueue(
        tracks: List<Track>,
        startIndex: Int,
        shuffle: Boolean = shuffleEnabled,
        repeat: RepeatMode = repeatMode
    ) {
        originalQueue = tracks.toMutableList()
        shuffleEnabled = shuffle
        repeatMode = repeat
        _activeQueue.clear()
        if (tracks.isEmpty()) {
            currentIndex = -1
            refreshActiveQueueSnapshot()
            return
        }
        val clampedStart = startIndex.coerceIn(0, tracks.lastIndex)
        if (shuffle && tracks.size > 1) {
            val anchor = tracks[clampedStart]
            if (useTrueShuffleProvider()) {
                val ordered = SmartQueueEngine.trueShuffle(
                    tracks = tracks,
                    startWith = anchor,
                    artistCooldown = 2,
                    lastPlayedMsFor = lastPlayedMsProvider,
                    random = random
                )
                _activeQueue.addAll(ordered)
            } else {
                val rest = tracks.filterIndexed { idx, _ -> idx != clampedStart }.shuffled(random)
                _activeQueue.add(anchor)
                _activeQueue.addAll(rest)
            }
            currentIndex = 0
        } else {
            _activeQueue.addAll(tracks)
            currentIndex = clampedStart
        }
        refreshActiveQueueSnapshot()
    }

    fun setPreShuffledQueue(
        originalTracks: List<Track>,
        shuffledTracks: List<Track>,
        repeat: RepeatMode = repeatMode
    ) {
        originalQueue = originalTracks.toMutableList()
        shuffleEnabled = true
        repeatMode = repeat
        _activeQueue.clear()
        _activeQueue.addAll(shuffledTracks)
        currentIndex = if (shuffledTracks.isEmpty()) -1 else 0
        refreshActiveQueueSnapshot()
    }

    fun getOriginalQueueSnapshot(): List<Track> = originalQueue.toList()

    fun restoreSnapshot(
        activeQueue: List<Track>,
        originalQueue: List<Track>,
        index: Int,
        shuffle: Boolean,
        repeat: RepeatMode
    ) {
        this.originalQueue = originalQueue.ifEmpty { activeQueue }.toMutableList()
        this._activeQueue.clear()
        this._activeQueue.addAll(activeQueue)
        this.shuffleEnabled = shuffle
        this.repeatMode = repeat
        this.currentIndex = if (activeQueue.isEmpty()) -1 else index.coerceIn(0, activeQueue.lastIndex)
        refreshActiveQueueSnapshot()
    }

    fun setShuffleEnabled(enabled: Boolean) {
        if (shuffleEnabled == enabled) return
        shuffleEnabled = enabled
        if (_activeQueue.isEmpty()) return

        val playing = currentTrack
        if (enabled) {
            if (_activeQueue.size <= 1) return
            val anchor = playing ?: _activeQueue.first()
            val snapshot = _activeQueue.toList()
            _activeQueue.clear()
            if (useTrueShuffleProvider()) {
                val ordered = SmartQueueEngine.trueShuffle(
                    tracks = snapshot,
                    startWith = anchor,
                    artistCooldown = 2,
                    lastPlayedMsFor = lastPlayedMsProvider,
                    random = random
                )
                _activeQueue.addAll(ordered)
            } else {
                val rest = snapshot.filterIndexed { idx, _ -> idx != currentIndex }.shuffled(random)
                _activeQueue.add(anchor)
                _activeQueue.addAll(rest)
            }
            currentIndex = 0
        } else {
            if (originalQueue.isEmpty()) return
            _activeQueue.clear()
            _activeQueue.addAll(originalQueue)
            currentIndex = if (playing != null) {
                val restoredIdx = _activeQueue.indexOfFirst { it.uri == playing.uri }
                if (restoredIdx >= 0) restoredIdx else 0
            } else {
                0
            }
        }
        refreshActiveQueueSnapshot()
    }

    fun setRepeatMode(mode: RepeatMode) {
        repeatMode = mode
    }

    fun enqueueNext(track: Track) {
        enqueueMultipleNext(listOf(track))
    }

    fun enqueueMultipleNext(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        if (_activeQueue.isEmpty()) {
            setQueue(tracks, 0, shuffle = shuffleEnabled, repeat = repeatMode)
            return
        }
        val insertIdx = (currentIndex + 1).coerceIn(0, _activeQueue.size)
        _activeQueue.addAll(insertIdx, tracks)
        val origAnchor = currentTrack?.let { cur -> originalQueue.indexOfFirst { it.uri == cur.uri } } ?: -1
        if (origAnchor >= 0) {
            originalQueue.addAll((origAnchor + 1).coerceIn(0, originalQueue.size), tracks)
        } else {
            originalQueue.addAll(tracks)
        }
        refreshActiveQueueSnapshot()
    }

    fun moveItem(from: Int, to: Int): Boolean {
        if (from !in _activeQueue.indices || to !in _activeQueue.indices || from == to) return false
        val item = _activeQueue.removeAt(from)
        _activeQueue.add(to, item)
        if (!shuffleEnabled && from in originalQueue.indices && to in originalQueue.indices) {
            val origItem = originalQueue.removeAt(from)
            originalQueue.add(to, origItem)
        }
        currentIndex = when {
            currentIndex == from -> to
            from < currentIndex && to >= currentIndex -> currentIndex - 1
            from > currentIndex && to <= currentIndex -> currentIndex + 1
            else -> currentIndex
        }
        refreshActiveQueueSnapshot()
        return true
    }

    data class RemoveResult(
        val removedCurrent: Boolean,
        val queueNowEmpty: Boolean,
        val newCurrentTrack: Track?
    )

    fun removeAt(index: Int): RemoveResult {
        if (index !in _activeQueue.indices) {
            return RemoveResult(removedCurrent = false, queueNowEmpty = _activeQueue.isEmpty(), newCurrentTrack = currentTrack)
        }
        val removed = _activeQueue.removeAt(index)
        val origIdx = originalQueue.indexOfFirst { it.uri == removed.uri }
        if (origIdx >= 0) originalQueue.removeAt(origIdx)

        val wasCurrent = index == currentIndex
        when {
            _activeQueue.isEmpty() -> currentIndex = -1
            index < currentIndex -> currentIndex--
            wasCurrent -> currentIndex = currentIndex.coerceAtMost(_activeQueue.lastIndex)
        }
        refreshActiveQueueSnapshot()
        return RemoveResult(
            removedCurrent = wasCurrent,
            queueNowEmpty = _activeQueue.isEmpty(),
            newCurrentTrack = currentTrack
        )
    }

    fun jumpTo(index: Int): Track? {
        if (index !in _activeQueue.indices) return null
        currentIndex = index
        return currentTrack
    }

    fun clear() {
        originalQueue.clear()
        _activeQueue.clear()
        currentIndex = -1
        refreshActiveQueueSnapshot()
    }

    /**
     * Resolves the next index when a track ends naturally (STATE_ENDED).
     * Always deterministic and strictly follows [activeQueue].
     * Returns null only when playback should stop (empty queue, sleepEndOfTrack, or end of queue with RepeatMode.OFF).
     */
    fun resolveNaturalEndIndex(sleepEndOfTrack: Boolean): Int? {
        if (_activeQueue.isEmpty() || sleepEndOfTrack) return null
        return when (repeatMode) {
            RepeatMode.ONE -> currentIndex.coerceIn(0, _activeQueue.lastIndex)
            RepeatMode.ALL -> {
                if (_activeQueue.size == 1) 0
                else (currentIndex + 1) % _activeQueue.size
            }
            RepeatMode.OFF -> {
                val next = currentIndex + 1
                if (next < _activeQueue.size) next else null
            }
        }
    }

    /**
     * Resolves the target track index when the user resumes playback after a sleep-at-end-of-track
     * pause kept the player & queue on the finished track.
     */
    fun resolveResumeAfterSleepEndIndex(): Int? = resolveNaturalEndIndex(sleepEndOfTrack = false)

    /**
     * Resolves manual Next button / Bluetooth skip target.
     */
    fun resolveSkipNextIndex(): Int? {
        if (_activeQueue.isEmpty()) return null
        return if (currentIndex + 1 < _activeQueue.size) {
            currentIndex + 1
        } else if (repeatMode == RepeatMode.ALL || repeatMode == RepeatMode.ONE) {
            0
        } else {
            null
        }
    }

    /**
     * Resolves manual Previous button target (caller handles > 3.5s restart-current check).
     */
    fun resolveSkipPreviousIndex(): Int? {
        if (_activeQueue.isEmpty()) return null
        return if (currentIndex > 0) {
            currentIndex - 1
        } else if (repeatMode == RepeatMode.ALL) {
            _activeQueue.lastIndex
        } else {
            0
        }
    }

    /**
     * Determines whether a crossfade should start now and returns the target next index + fade duration ms.
     * Supports short tracks (>= 4s) via capped effective fade duration, and blends quiet endings cleanly
     * instead of suppressing crossfade.
     */
    fun crossfadeTarget(
        crossfadeSeconds: Int,
        durationMs: Long,
        positionMs: Long,
        isCrossfading: Boolean,
        sleepEndOfTrack: Boolean,
        tailIsQuiet: Boolean
    ): Pair<Int, Long>? {
        if (isCrossfading || sleepEndOfTrack || crossfadeSeconds <= 0) return null
        if (repeatMode == RepeatMode.ONE) return null
        if (_activeQueue.size <= 1) return null
        if (durationMs < 4_000L) return null
        val requestedFadeMs = crossfadeSeconds.coerceIn(1, 12) * 1000L
        val effectiveFadeMs = minOf(requestedFadeMs, durationMs / 3L).coerceAtLeast(1_000L)
        val triggerWindowMs = if (tailIsQuiet) maxOf(effectiveFadeMs, 5_000L) else effectiveFadeMs
        if (positionMs < durationMs - triggerWindowMs) return null
        val nextIdx = resolveNaturalEndIndex(sleepEndOfTrack = false) ?: return null
        if (nextIdx == currentIndex) return null
        return nextIdx to effectiveFadeMs
    }

    /** Resolves an immediate crossfade target triggered by live trailing-silence RMS detection. */
    fun resolveImmediateCrossfadeTarget(
        crossfadeSeconds: Int,
        durationMs: Long,
        isCrossfading: Boolean,
        sleepEndOfTrack: Boolean
    ): Pair<Int, Long>? {
        if (isCrossfading || sleepEndOfTrack || crossfadeSeconds <= 0) return null
        if (repeatMode == RepeatMode.ONE || _activeQueue.size <= 1) return null
        if (durationMs < 4_000L) return null
        val requestedFadeMs = crossfadeSeconds.coerceIn(1, 12) * 1000L
        val effectiveFadeMs = minOf(requestedFadeMs, durationMs / 3L).coerceAtLeast(1_000L)
        val nextIdx = resolveNaturalEndIndex(sleepEndOfTrack = false) ?: return null
        if (nextIdx == currentIndex) return null
        return nextIdx to effectiveFadeMs
    }
}
