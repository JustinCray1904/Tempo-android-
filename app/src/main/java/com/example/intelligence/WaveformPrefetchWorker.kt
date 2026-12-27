package com.example.intelligence

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.data.local.PreferencesRepository
import com.example.data.local.TempoDatabase
import com.example.data.model.Track
import com.example.diagnostics.TempoDiag
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlin.coroutines.coroutineContext

/**
 * Low-priority WorkManager worker that caches waveform peaks ONLY for every song in the
 * library — including while music plays — with a single decoder, current & next song first,
 * skipping already-cached tracks, resuming cleanly after restarts, and pausing on low battery
 * or device overheating.
 */
class WaveformPrefetchWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val prefs = runCatching { PreferencesRepository(applicationContext).current() }.getOrNull()
        if (prefs != null && !prefs.waveformPrefetchEnabled) {
            TempoIntelligenceStore.getInstance(applicationContext).updateWaveformPrefetchProgress(
                WaveformPrefetchProgress(isRunning = false, pauseReason = "Off")
            )
            return Result.success()
        }

        val store = TempoIntelligenceStore.getInstance(applicationContext)
        store.ensureLoaded()

        var library = store.allIndexedTracks()
        if (library.isEmpty()) {
            // Hydrate from Room if started right after OS process restart
            val dbTracks = runCatching {
                val dao = TempoDatabase.getInstance(applicationContext).tempoDao()
                val cached = dao.getCachedAudioOnce().map { e ->
                    Track(
                        id = e.id,
                        uri = e.uri,
                        title = e.title,
                        artist = e.artist,
                        album = e.album,
                        albumId = e.albumId,
                        albumArtUri = e.albumArtUri,
                        durationMs = e.durationMs,
                        dateAdded = e.dateAdded,
                        mimeType = e.mimeType,
                        folderName = e.folderName,
                        sizeBytes = e.sizeBytes,
                        lastModifiedMs = e.lastModifiedMs
                    )
                }
                val imported = dao.getImportedAudioOnce().map { e ->
                    Track(
                        id = "saf_${e.uri.hashCode()}",
                        uri = e.uri,
                        title = e.title,
                        artist = e.artist,
                        album = e.album,
                        albumId = 0L,
                        albumArtUri = null,
                        durationMs = e.durationMs,
                        dateAdded = e.addedAt,
                        mimeType = e.mimeType,
                        folderName = "Imported",
                        sizeBytes = e.sizeBytes,
                        lastModifiedMs = e.lastModifiedMs
                    )
                }
                (cached + imported).distinctBy { it.uri }
            }.getOrNull().orEmpty()
            if (dbTracks.isNotEmpty()) {
                store.indexTracks(dbTracks)
                library = dbTracks
            }
        }
        if (library.isEmpty()) {
            store.updateWaveformPrefetchProgress(
                WaveformPrefetchProgress(cachedCount = 0, totalCount = 0, isRunning = false)
            )
            return Result.success()
        }

        val trackByUri = library.associateBy { it.uri }
        val total = library.size
        var cachedCount = 0
        val uncachedUris = WaveformPrefetchPlanner.orderedUncached(
            libraryUris = library.map { it.uri },
            currentUri = store.currentPlayingUri,
            nextUri = store.nextQueuedUri,
            isCached = { uri ->
                val t = trackByUri[uri] ?: return@orderedUncached true
                val cached = store.isWaveformCached(t)
                if (cached) cachedCount++
                cached
            }
        )

        store.updateWaveformPrefetchProgress(
            WaveformPrefetchProgress(
                cachedCount = cachedCount,
                totalCount = total,
                isRunning = uncachedUris.isNotEmpty(),
                pauseReason = null
            )
        )

        if (uncachedUris.isEmpty()) {
            TempoDiag.d("waveform worker complete cached=$cachedCount/$total")
            return Result.success()
        }

        for (uri in uncachedUris) {
            if (isStopped || !coroutineContext.isActive) {
                store.updateWaveformPrefetchProgress(
                    WaveformPrefetchProgress(
                        cachedCount = cachedCount,
                        totalCount = total,
                        isRunning = false,
                        pauseReason = "Paused"
                    )
                )
                return Result.retry()
            }

            val latestEnabled = runCatching {
                PreferencesRepository(applicationContext).current().waveformPrefetchEnabled
            }.getOrDefault(true)
            if (!latestEnabled) {
                store.updateWaveformPrefetchProgress(
                    WaveformPrefetchProgress(
                        cachedCount = cachedCount,
                        totalCount = total,
                        isRunning = false,
                        pauseReason = "Off"
                    )
                )
                return Result.success()
            }

            val pauseReason = AudioContextIntelligence.waveformPrefetchPauseReason(applicationContext)
            if (pauseReason != null) {
                TempoDiag.d("waveform worker paused reason=$pauseReason progress=$cachedCount/$total")
                store.updateWaveformPrefetchProgress(
                    WaveformPrefetchProgress(
                        cachedCount = cachedCount,
                        totalCount = total,
                        isRunning = false,
                        pauseReason = pauseReason
                    )
                )
                return Result.retry()
            }

            val track = trackByUri[uri] ?: continue
            // Skip if current track decoder or an earlier pass already cached it
            if (store.isWaveformCached(track)) {
                cachedCount++
                store.updateWaveformPrefetchProgress(
                    WaveformPrefetchProgress(cachedCount = cachedCount, totalCount = total, isRunning = true)
                )
                continue
            }

            val peaks = store.decodeAndCacheWaveformOnly(
                track = track,
                lowPriority = true,
                isCancelled = { isStopped || !coroutineContext.isActive }
            )
            if (peaks != null || store.isWaveformCached(track)) {
                cachedCount++
            }
            store.updateWaveformPrefetchProgress(
                WaveformPrefetchProgress(
                    cachedCount = cachedCount.coerceAtMost(total),
                    totalCount = total,
                    isRunning = true,
                    pauseReason = null
                )
            )
            // Small yield so sustained playback stays silky smooth
            delay(40L)
        }

        store.updateWaveformPrefetchProgress(
            WaveformPrefetchProgress(
                cachedCount = cachedCount.coerceAtMost(total),
                totalCount = total,
                isRunning = false,
                pauseReason = null
            )
        )
        TempoDiag.d("waveform worker finished cached=$cachedCount/$total")
        return Result.success()
    }

    companion object {
        const val UNIQUE_WORK_NAME = "tempo_waveform_prefetch"

        fun enqueue(context: Context, replace: Boolean = false) {
            val request = OneTimeWorkRequestBuilder<WaveformPrefetchWorker>()
                .addTag(UNIQUE_WORK_NAME)
                .build()
            val policy = if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP
            runCatching {
                WorkManager.getInstance(context.applicationContext)
                    .enqueueUniqueWork(UNIQUE_WORK_NAME, policy, request)
            }
        }

        fun cancel(context: Context) {
            runCatching {
                WorkManager.getInstance(context.applicationContext)
                    .cancelUniqueWork(UNIQUE_WORK_NAME)
            }
        }
    }
}
