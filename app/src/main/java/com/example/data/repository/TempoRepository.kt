package com.example.data.repository

import android.app.RecoverableSecurityException
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.example.data.local.AppPreferences
import com.example.data.local.CachedAudioEntity
import com.example.data.local.CustomAudioModEntity
import com.example.data.local.FavoriteTrackEntity
import com.example.data.local.PlaylistEntity
import com.example.data.local.PreferencesRepository
import com.example.data.local.TempoDao
import com.example.data.local.TempoDatabase
import com.example.data.local.VideoEntity
import com.example.data.local.VideoPlaylistEntity
import com.example.data.media.AudioImportReport
import com.example.data.media.LocalMediaScanner
import com.example.data.media.TrackDetailsInfo
import com.example.data.media.VideoImportReport
import com.example.data.model.AudioModParams
import com.example.data.model.AudioModPreset
import com.example.data.model.BuiltInPresets
import com.example.data.model.PlaylistSummary
import com.example.data.model.Track
import com.example.data.model.VideoItem
import com.example.data.model.VideoPlaylistSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class TempoRepository(private val context: Context) {
    private val db = TempoDatabase.getInstance(context)
    internal val dao: TempoDao = db.tempoDao()
    val preferencesRepository = PreferencesRepository(context)
    private val scanner = LocalMediaScanner(context)

    val preferences: Flow<AppPreferences> = preferencesRepository.preferences

    val favorites: Flow<Set<String>> = dao.observeFavorites()
        .map { list -> list.map { it.trackUri }.toSet() }

    /**
     * Immediately emits cached device audio from Room on startup (zero cold-start lag)
     * before background delta sync runs.
     */
    val cachedDeviceAudioTracks: Flow<List<Track>> = dao.observeCachedAudio()
        .map { items -> items.map { it.toDomain() } }

    val importedAudioTracks: Flow<List<Track>> = dao.observeImportedAudio()
        .map { items ->
            items.map { entity ->
                Track(
                    id = "saf_${entity.uri.hashCode()}",
                    uri = entity.uri,
                    title = entity.title,
                    artist = entity.artist,
                    album = entity.album,
                    albumArtUri = scanner.cachedArtworkUri(entity.uri) ?: scanner.ensureArtworkUri(entity.uri),
                    durationMs = entity.durationMs,
                    dateAdded = entity.addedAt / 1000L,
                    mimeType = entity.mimeType,
                    isImportedSaf = true,
                    folderName = "Imported Audio"
                )
            }
        }
        .flowOn(Dispatchers.IO)

    /**
     * One-shot non-blocking Room snapshot on Dispatchers.IO for frame-1 cold start
     * without waiting on reactive Flow invalidation or MediaMetadataRetriever extraction.
     */
    suspend fun loadStartupAudioSnapshot(): List<Track> = withContext(Dispatchers.IO) {
        val cached = dao.getCachedAudioSnapshot().map { it.toDomain() }
        val imported = dao.getImportedAudioSnapshot().map { entity ->
            Track(
                id = "saf_${entity.uri.hashCode()}",
                uri = entity.uri,
                title = entity.title,
                artist = entity.artist,
                album = entity.album,
                albumArtUri = scanner.cachedArtworkUri(entity.uri),
                durationMs = entity.durationMs,
                dateAdded = entity.addedAt / 1000L,
                mimeType = entity.mimeType,
                isImportedSaf = true,
                folderName = "Imported Audio"
            )
        }
        val seenUris = HashSet<String>(cached.size + imported.size)
        val merged = ArrayList<Track>(cached.size + imported.size)
        for (t in cached) {
            if (seenUris.add(t.uri)) merged.add(t)
        }
        for (t in imported) {
            if (seenUris.add(t.uri)) merged.add(t)
        }
        merged.sortBy { it.title.lowercase() }
        merged
    }

    val playlists: Flow<List<PlaylistSummary>> = combine(
        dao.observePlaylists(),
        dao.observeAllPlaylistTracks()
    ) { playlists, entries ->
        val byPlaylist = entries.groupBy { it.playlistId }
        playlists.map { pl ->
            val uris = byPlaylist[pl.id].orEmpty().sortedBy { it.position }.map { it.trackUri }
            PlaylistSummary(
                id = pl.id,
                name = pl.name,
                trackUris = uris,
                coverArtUri = pl.coverArtUri,
                createdAt = pl.createdAt
            )
        }
    }

    val videoPlaylists: Flow<List<VideoPlaylistSummary>> = combine(
        dao.observeVideoPlaylists(),
        dao.observeAllVideoPlaylistItems()
    ) { playlists, entries ->
        val byPlaylist = entries.groupBy { it.playlistId }
        playlists.map { pl ->
            val ids = byPlaylist[pl.id].orEmpty().sortedBy { it.position }.map { it.videoId }
            VideoPlaylistSummary(
                id = pl.id,
                name = pl.name,
                videoIds = ids,
                coverArtUri = pl.coverArtUri,
                createdAt = pl.createdAt
            )
        }
    }

    val customAudioMods: Flow<List<AudioModPreset>> = dao.observeCustomMods()
        .map { entities ->
            entities.map { entity ->
                val params = AudioModParams(
                    enabled = true,
                    tapeMode = entity.tapeMode,
                    speedPercent = entity.speedPercent,
                    pitchSemitones = entity.pitchSemitones,
                    reverbAmount = entity.reverbAmount,
                    echoAmount = entity.echoAmount,
                    bassBoostAmount = entity.bassBoostAmount,
                    lowPassHz = entity.lowPassHz,
                    highPassHz = entity.highPassHz,
                    saturationAmount = entity.saturationAmount
                )
                val subtitle = buildString {
                    append("${entity.speedPercent}%")
                    if (!entity.tapeMode) {
                        val st = entity.pitchSemitones
                        val sign = if (st > 0f) "+" else ""
                        append(" • $sign${"%.0f".format(st)} st")
                    }
                    if (entity.reverbAmount > 0) append(" • Rev ${entity.reverbAmount}")
                }
                AudioModPreset(
                    id = entity.id,
                    name = entity.name,
                    subtitle = subtitle,
                    params = params,
                    isBuiltIn = false
                )
            }
        }

    val videos: Flow<List<VideoItem>> = dao.observeVideos()
        .map { entities -> entities.map { it.toDomain() } }

    suspend fun removeImportedAudio(uri: String) {
        dao.deleteImportedAudio(uri)
        dao.removeFavorite(uri)
    }

    suspend fun getTrackDetails(track: Track): TrackDetailsInfo = scanner.extractTrackDetails(track)

    suspend fun prepareShareableUri(track: Track): Uri? = withContext(Dispatchers.IO) {
        runCatching {
            val parsed = Uri.parse(track.uri)
            if (track.uri.startsWith("android.resource://")) {
                val sharedDir = File(context.cacheDir, "shared").apply { if (!exists()) mkdirs() }
                val safeName = track.title.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "tempo_track" }
                val dest = File(sharedDir, "$safeName.mp3")
                if (!dest.exists() || dest.length() == 0L) {
                    context.contentResolver.openInputStream(parsed)?.use { input ->
                        dest.outputStream().use { output -> input.copyTo(output) }
                    }
                }
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", dest)
            } else {
                parsed
            }
        }.getOrNull()
    }

    /**
     * Quietly scans device MediaStore audio in IO and reconciles ONLY delta additions,
     * metadata edits, and deletions into [CachedAudioEntity].
     */
    suspend fun reconcileDeviceAudioDelta(): List<Track> = withContext(Dispatchers.IO) {
        val scanned = scanner.scanDeviceAudio()
        val cached = dao.getCachedAudioOnce()
        val cachedById = cached.associateBy { it.id }
        val scannedIds = scanned.map { it.id }.toHashSet()

        val staleIds = cached.filter { it.id !in scannedIds }.map { it.id }
        if (staleIds.isNotEmpty()) {
            dao.deleteCachedAudioByIds(staleIds)
        }

        val toUpsert = scanned.mapNotNull { track ->
            val prev = cachedById[track.id]
            val mergedTrack = if (track.albumArtUri == null && prev?.albumArtUri != null) {
                track.copy(albumArtUri = prev.albumArtUri)
            } else {
                track
            }
            val entity = scanner.trackToCachedEntity(mergedTrack)
            if (prev == null || prev != entity) entity else null
        }
        if (toUpsert.isNotEmpty()) {
            dao.upsertCachedAudio(toUpsert)
        }
        scanned.map { track ->
            val prev = cachedById[track.id]
            if (track.albumArtUri == null && prev?.albumArtUri != null) {
                track.copy(albumArtUri = prev.albumArtUri)
            } else {
                track
            }
        }
    }

    suspend fun fillMissingArtworkInBackground(tracks: List<Track>) = withContext(Dispatchers.IO) {
        scanner.fillMissingArtwork(tracks) { id, artUri ->
            dao.updateCachedAudioArtworkUri(id, artUri)
        }
    }

    suspend fun scanDeviceAudio(): List<Track> = reconcileDeviceAudioDelta()

    suspend fun importAudioUris(uris: List<Uri>): AudioImportReport = withContext(Dispatchers.IO) {
        val entities = mutableListOf<com.example.data.local.ImportedAudioEntity>()
        var failed = 0
        var firstReason: String? = null
        for (uri in uris) {
            takePersistableRead(uri)
            try {
                val meta = scanner.extractAudioMetadata(uri)
                if (meta != null) {
                    entities.add(meta)
                } else {
                    failed++
                    if (firstReason == null) firstReason = "Unreadable audio metadata"
                }
            } catch (e: Exception) {
                failed++
                if (firstReason == null) firstReason = e.message ?: "Access denied"
            }
        }
        if (entities.isNotEmpty()) {
            dao.upsertImportedAudio(entities)
        }
        AudioImportReport(
            importedCount = entities.size,
            failedCount = failed,
            failureSampleReason = firstReason
        )
    }

    suspend fun importAudioFolder(treeUri: Uri): AudioImportReport = withContext(Dispatchers.IO) {
        takePersistableRead(treeUri)
        val treeStr = treeUri.toString()
        preferencesRepository.addAudioTreeUri(treeStr)
        val scan = scanner.scanDocumentTreeForAudioEntries(treeUri)
        val existingByUri = dao.getImportedAudioOnce().associateBy { it.uri }
        val toUpsert = mutableListOf<com.example.data.local.ImportedAudioEntity>()
        var failed = 0
        var firstReason: String? = null
        for (entry in scan.entries) {
            try {
                val prev = existingByUri[entry.uri.toString()]
                val meta = if (prev != null &&
                    prev.sizeBytes == entry.sizeBytes &&
                    prev.lastModifiedMs == entry.lastModifiedMs &&
                    prev.durationMs > 0L
                ) {
                    prev.copy(sourceTreeUri = treeStr)
                } else {
                    scanner.extractAudioMetadata(
                        uri = entry.uri,
                        sourceTreeUri = treeStr,
                        sizeOverride = entry.sizeBytes,
                        lastModifiedOverride = entry.lastModifiedMs,
                        mimeOverride = entry.mimeType
                    )
                }
                if (meta != null) {
                    toUpsert.add(meta)
                } else {
                    failed++
                    if (firstReason == null) firstReason = "Unreadable audio metadata"
                }
            } catch (e: Exception) {
                failed++
                if (firstReason == null) firstReason = e.message ?: "Access denied"
            }
        }
        if (toUpsert.isNotEmpty()) {
            dao.upsertImportedAudio(toUpsert)
        }
        AudioImportReport(
            importedCount = toUpsert.size,
            failedCount = failed,
            failureSampleReason = firstReason,
            hitFileLimit = scan.hitFileLimit,
            hitDepthLimit = scan.hitDepthLimit
        )
    }

    /**
     * Quietly reconciles all saved SAF audio folder trees: skips unchanged (uri, sizeBytes, lastModifiedMs),
     * extracts metadata only for new/modified files, and deletes stale entries removed from disk.
     */
    suspend fun reconcileSavedAudioTreesDelta(): Int = withContext(Dispatchers.IO) {
        val savedTrees = preferencesRepository.current().savedAudioTreeUris
        if (savedTrees.isEmpty()) return@withContext 0
        val existing = dao.getImportedAudioOnce()
        val existingByUri = existing.associateBy { it.uri }
        val toUpsert = mutableListOf<com.example.data.local.ImportedAudioEntity>()
        val activeTreeUris = hashSetOf<String>()

        for (treeStr in savedTrees) {
            val treeUri = runCatching { Uri.parse(treeStr) }.getOrNull() ?: continue
            val scan = scanner.scanDocumentTreeForAudioEntries(treeUri)
            for (entry in scan.entries) {
                val uriStr = entry.uri.toString()
                activeTreeUris.add(uriStr)
                val prev = existingByUri[uriStr]
                if (prev != null &&
                    prev.sizeBytes == entry.sizeBytes &&
                    prev.lastModifiedMs == entry.lastModifiedMs &&
                    prev.durationMs > 0L
                ) {
                    if (prev.sourceTreeUri != treeStr) {
                        toUpsert.add(prev.copy(sourceTreeUri = treeStr))
                    }
                } else {
                    val fresh = scanner.extractAudioMetadata(
                        uri = entry.uri,
                        sourceTreeUri = treeStr,
                        sizeOverride = entry.sizeBytes,
                        lastModifiedOverride = entry.lastModifiedMs,
                        mimeOverride = entry.mimeType
                    )
                    if (fresh != null) toUpsert.add(fresh)
                }
            }
        }

        val staleUris = existing.filter {
            it.sourceTreeUri != null && (it.sourceTreeUri !in savedTrees || it.uri !in activeTreeUris)
        }.map { it.uri }

        if (staleUris.isNotEmpty()) {
            dao.deleteImportedAudioByUris(staleUris)
        }
        if (toUpsert.isNotEmpty()) {
            dao.upsertImportedAudio(toUpsert)
        }
        toUpsert.size
    }

    suspend fun removeSavedAudioFolder(treeUri: String) = withContext(Dispatchers.IO) {
        preferencesRepository.removeAudioTreeUri(treeUri)
        val staleUris = dao.getImportedAudioOnce().filter { it.sourceTreeUri == treeUri }.map { it.uri }
        if (staleUris.isNotEmpty()) {
            dao.deleteImportedAudioByUris(staleUris)
        }
    }

    /**
     * Quietly scans both MediaStore Video and all user-added SAF video folders,
     * applying delta upserts & deletions while preserving playback positions and thumbnails.
     */
    suspend fun reconcileDeviceVideosDelta(): List<VideoItem> = withContext(Dispatchers.IO) {
        val existing = dao.getVideosOnce()
        val existingByUri = existing.associateBy { it.uri }

        // 1. Device MediaStore videos
        val mediaStoreScanned = scanner.scanDeviceVideos()
        val scannedMediaStoreIds = mediaStoreScanned.map { it.id }.toHashSet()
        val staleMsIds = existing.filter { it.id.startsWith("msvid_") && it.id !in scannedMediaStoreIds }.map { it.id }

        // 2. Saved SAF video folder trees
        val savedTrees = preferencesRepository.current().savedVideoTreeUris
        val safEntities = mutableListOf<VideoEntity>()
        val activeSafIds = hashSetOf<String>()
        for (treeStr in savedTrees) {
            val treeUri = runCatching { Uri.parse(treeStr) }.getOrNull() ?: continue
            val scan = scanner.scanDocumentTreeForVideos(treeUri)
            for (entry in scan.entries) {
                val uriStr = entry.uri.toString()
                val prev = existingByUri[uriStr]
                if (prev != null &&
                    prev.sizeBytes == entry.sizeBytes &&
                    prev.lastModifiedMs == entry.lastModifiedMs &&
                    prev.durationMs > 0L
                ) {
                    val unchanged = prev.copy(
                        folderName = entry.folderName.ifBlank { prev.folderName },
                        sourceTreeUri = treeStr
                    )
                    safEntities.add(unchanged)
                    activeSafIds.add(unchanged.id)
                } else {
                    val fresh = scanner.extractVideoMetadata(
                        uri = entry.uri,
                        folderNameOverride = entry.folderName,
                        sourceTreeUri = treeStr,
                        sizeOverride = entry.sizeBytes,
                        lastModifiedOverride = entry.lastModifiedMs,
                        mimeOverride = entry.mimeType
                    )
                    val merged = fresh.copy(
                        lastPositionMs = prev?.lastPositionMs ?: 0L,
                        thumbnailUri = prev?.thumbnailUri ?: fresh.thumbnailUri
                    )
                    safEntities.add(merged)
                    activeSafIds.add(merged.id)
                }
            }
        }

        // Remove stale entries belonging to saved trees (deleted files) while keeping individual manually picked videos
        val staleSafIds = existing.filter {
            it.sourceTreeUri != null && (it.sourceTreeUri !in savedTrees || it.id !in activeSafIds)
        }.map { it.id }

        val toDelete = (staleMsIds + staleSafIds).distinct()
        if (toDelete.isNotEmpty()) {
            dao.deleteVideosByIds(toDelete)
        }

        val combined = (mediaStoreScanned + safEntities).distinctBy { it.id }
        val toUpsert = combined.mapNotNull { entity ->
            val prev = existingByUri[entity.uri]
            val merged = if (prev != null) {
                entity.copy(
                    lastPositionMs = prev.lastPositionMs,
                    thumbnailUri = entity.thumbnailUri ?: prev.thumbnailUri
                )
            } else entity
            if (prev == null || prev != merged) merged else null
        }

        if (toUpsert.isNotEmpty()) {
            dao.upsertVideos(toUpsert)
        }

        // Quietly warm up missing thumbnails without blocking UI
        val missingThumbs = (toUpsert + combined).distinctBy { it.id }.filter { it.thumbnailUri.isNullOrBlank() }.take(40)
        for (item in missingThumbs) {
            val thumb = scanner.getOrCreateVideoThumbnail(item.uri)
            if (thumb != null) {
                dao.updateVideoThumbnail(item.id, thumb)
            }
        }

        dao.getVideosOnce().map { it.toDomain() }
    }

    suspend fun scanDeviceVideos(): List<VideoItem> = reconcileDeviceVideosDelta()

    suspend fun importVideoFolder(treeUri: Uri): VideoImportReport = withContext(Dispatchers.IO) {
        takePersistableRead(treeUri)
        val treeStr = treeUri.toString()
        preferencesRepository.addVideoTreeUri(treeStr)
        val scan = scanner.scanDocumentTreeForVideos(treeUri)
        val existingByUri = dao.getVideosOnce().associateBy { it.uri }

        val toUpsert = mutableListOf<VideoEntity>()
        var failed = 0
        for (entry in scan.entries) {
            try {
                val prev = existingByUri[entry.uri.toString()]
                val meta = if (prev != null && prev.sizeBytes == entry.sizeBytes && prev.lastModifiedMs == entry.lastModifiedMs && prev.durationMs > 0L) {
                    prev.copy(folderName = entry.folderName, sourceTreeUri = treeStr)
                } else {
                    scanner.extractVideoMetadata(
                        uri = entry.uri,
                        folderNameOverride = entry.folderName,
                        sourceTreeUri = treeStr,
                        sizeOverride = entry.sizeBytes,
                        lastModifiedOverride = entry.lastModifiedMs,
                        mimeOverride = entry.mimeType
                    ).let { fresh ->
                        if (prev != null) fresh.copy(
                            lastPositionMs = prev.lastPositionMs,
                            thumbnailUri = prev.thumbnailUri ?: fresh.thumbnailUri
                        ) else fresh
                    }
                }
                toUpsert.add(meta)
            } catch (_: Exception) {
                failed++
            }
        }
        if (toUpsert.isNotEmpty()) {
            dao.upsertVideos(toUpsert)
            toUpsert.filter { it.thumbnailUri.isNullOrBlank() }.take(30).forEach { entity ->
                scanner.getOrCreateVideoThumbnail(entity.uri)?.let { thumb ->
                    dao.updateVideoThumbnail(entity.id, thumb)
                }
            }
        }
        VideoImportReport(
            importedCount = toUpsert.size,
            failedCount = failed,
            folderName = scan.folderLabel,
            hitFileLimit = scan.hitFileLimit,
            hitDepthLimit = scan.hitDepthLimit
        )
    }

    suspend fun removeSavedVideoFolder(treeUri: String) = withContext(Dispatchers.IO) {
        preferencesRepository.removeVideoTreeUri(treeUri)
        val staleIds = dao.getVideosOnce().filter { it.sourceTreeUri == treeUri }.map { it.id }
        if (staleIds.isNotEmpty()) {
            dao.deleteVideosByIds(staleIds)
        }
    }

    fun resolveTreeDisplayName(treeUri: String): String =
        runCatching { scanner.resolveTreeDisplayName(Uri.parse(treeUri)) }.getOrDefault("Folder")

    suspend fun getVideoThumbnailUri(videoUri: String): String? {
        val uri = scanner.getOrCreateVideoThumbnail(videoUri) ?: return null
        val vid = dao.getVideosOnce().firstOrNull { it.uri == videoUri }
        if (vid != null && vid.thumbnailUri.isNullOrBlank()) {
            dao.updateVideoThumbnail(vid.id, uri)
        }
        return uri
    }

    private fun copyAndValidateImageAtomic(dir: File, prefix: String, sourceUri: Uri): String? {
        if (!dir.exists()) dir.mkdirs()
        val tmp = File(dir, "${prefix}_tmp_${System.currentTimeMillis()}.tmp")
        val finalFile = File(dir, "${prefix}_${System.currentTimeMillis()}.jpg")
        val copied = runCatching {
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                tmp.outputStream().use { output -> input.copyTo(output) }
            } ?: return@runCatching false
            tmp.exists() && tmp.length() > 0L
        }.getOrDefault(false)
        if (!copied) {
            runCatching { tmp.delete() }
            return null
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val valid = runCatching {
            BitmapFactory.decodeFile(tmp.absolutePath, bounds)
            bounds.outWidth > 0 && bounds.outHeight > 0
        }.getOrDefault(false)
        if (!valid) {
            runCatching { tmp.delete() }
            return null
        }
        val moved = tmp.renameTo(finalFile) || runCatching {
            tmp.copyTo(finalFile, overwrite = true)
            tmp.delete()
            true
        }.getOrDefault(false)
        if (!moved) {
            runCatching { tmp.delete() }
            return null
        }
        dir.listFiles { f -> f.name.startsWith("${prefix}_") && f.absolutePath != finalFile.absolutePath && !f.name.endsWith(".tmp") }
            ?.forEach { runCatching { it.delete() } }
        return finalFile.toURI().toString()
    }

    suspend fun saveCustomBackgroundImage(sourceUri: Uri): String? = withContext(Dispatchers.IO) {
        copyAndValidateImageAtomic(context.filesDir, "custom_app_bg", sourceUri)
    }

    suspend fun clearCustomBackgroundImage() = withContext(Dispatchers.IO) {
        context.filesDir.listFiles { f -> f.name.startsWith("custom_app_bg_") }
            ?.forEach { runCatching { it.delete() } }
    }

    suspend fun updatePlaylistCover(playlistId: Long, sourceUri: Uri): String? = withContext(Dispatchers.IO) {
        val dir = File(context.filesDir, "playlist_covers")
        val savedUri = copyAndValidateImageAtomic(dir, "pl_${playlistId}", sourceUri)
        if (savedUri != null) {
            dao.updatePlaylistCover(playlistId, savedUri)
        }
        savedUri
    }

    suspend fun clearPlaylistCover(playlistId: Long) {
        withContext(Dispatchers.IO) {
            val dir = File(context.filesDir, "playlist_covers")
            dir.listFiles { f -> f.name.startsWith("pl_${playlistId}_") }
                ?.forEach { runCatching { it.delete() } }
        }
        dao.updatePlaylistCover(playlistId, null)
    }

    suspend fun importVideoUris(uris: List<Uri>): Int {
        val entities = uris.map { uri ->
            takePersistableRead(uri)
            scanner.extractVideoMetadata(uri)
        }
        if (entities.isNotEmpty()) {
            dao.upsertVideos(entities)
            withContext(Dispatchers.IO) {
                entities.forEach { entity ->
                    scanner.getOrCreateVideoThumbnail(entity.uri)?.let { thumb ->
                        dao.updateVideoThumbnail(entity.id, thumb)
                    }
                }
            }
        }
        return entities.size
    }

    suspend fun updateVideoPosition(videoId: String, positionMs: Long) {
        dao.updateVideoPosition(videoId, positionMs.coerceAtLeast(0L))
    }

    suspend fun deleteVideo(videoId: String) {
        dao.deleteVideo(videoId)
    }

    sealed class VideoFileDeleteResult {
        data object Deleted : VideoFileDeleteResult()
        data class NeedsUserConsent(val intentSender: IntentSender, val videoId: String) : VideoFileDeleteResult()
        data object Failed : VideoFileDeleteResult()
    }

    suspend fun deleteVideoFile(video: VideoItem): VideoFileDeleteResult = withContext(Dispatchers.IO) {
        val uri = runCatching { Uri.parse(video.uri) }.getOrNull() ?: return@withContext VideoFileDeleteResult.Failed

        // 1. Direct SAF DocumentFile delete for tree/document URIs
        if (uri.scheme == ContentResolver.SCHEME_CONTENT &&
            (uri.authority?.contains("documents", ignoreCase = true) == true)
        ) {
            val docDeleted = runCatching {
                DocumentsContract.isDocumentUri(context, uri) &&
                    DocumentsContract.deleteDocument(context.contentResolver, uri)
            }.getOrDefault(false)
            if (docDeleted) {
                dao.deleteVideo(video.id)
                return@withContext VideoFileDeleteResult.Deleted
            }
        }

        // 2. Direct file:// delete
        if (uri.scheme == ContentResolver.SCHEME_FILE) {
            val deleted = runCatching {
                val f = File(uri.path ?: return@runCatching false)
                f.exists() && f.delete()
            }.getOrDefault(false)
            if (deleted) {
                dao.deleteVideo(video.id)
                return@withContext VideoFileDeleteResult.Deleted
            }
        }

        // 3. MediaStore contentResolver.delete with API 29+ / 30+ user consent fallback
        try {
            val rows = context.contentResolver.delete(uri, null, null)
            if (rows > 0) {
                dao.deleteVideo(video.id)
                return@withContext VideoFileDeleteResult.Deleted
            }
        } catch (sec: SecurityException) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val sender = runCatching {
                    MediaStore.createDeleteRequest(context.contentResolver, listOf(uri)).intentSender
                }.getOrNull()
                if (sender != null) {
                    return@withContext VideoFileDeleteResult.NeedsUserConsent(sender, video.id)
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && sec is RecoverableSecurityException) {
                return@withContext VideoFileDeleteResult.NeedsUserConsent(
                    sec.userAction.actionIntent.intentSender,
                    video.id
                )
            }
        } catch (_: Throwable) {
            // Fall through to createDeleteRequest on API 30+ if MediaStore rejected direct delete
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && uri.scheme == ContentResolver.SCHEME_CONTENT) {
            val sender = runCatching {
                MediaStore.createDeleteRequest(context.contentResolver, listOf(uri)).intentSender
            }.getOrNull()
            if (sender != null) {
                return@withContext VideoFileDeleteResult.NeedsUserConsent(sender, video.id)
            }
        }

        VideoFileDeleteResult.Failed
    }

    // Video Playlist CRUD
    suspend fun createVideoPlaylist(name: String, initialVideoIds: List<String> = emptyList(), coverArtUri: String? = null): Long {
        val cleanName = name.trim().ifEmpty { "Video Playlist" }
        val id = dao.insertVideoPlaylist(VideoPlaylistEntity(name = cleanName, coverArtUri = coverArtUri))
        if (initialVideoIds.isNotEmpty()) {
            dao.replaceVideoPlaylistItems(id, initialVideoIds.distinct())
        }
        return id
    }

    suspend fun renameVideoPlaylist(playlistId: Long, newName: String) {
        val clean = newName.trim()
        if (clean.isNotEmpty()) {
            dao.renameVideoPlaylist(playlistId, clean)
        }
    }

    suspend fun deleteVideoPlaylist(playlistId: Long) {
        dao.deleteVideoPlaylist(playlistId)
    }

    suspend fun addVideosToPlaylist(playlistId: Long, videoIds: List<String>) {
        if (videoIds.isEmpty()) return
        val existing = dao.getVideoPlaylistItems(playlistId).map { it.videoId }.toMutableList()
        val existingSet = existing.toHashSet()
        var changed = false
        for (vidId in videoIds) {
            if (existingSet.add(vidId)) {
                existing.add(vidId)
                changed = true
            }
        }
        if (changed) {
            dao.replaceVideoPlaylistItems(playlistId, existing)
        }
    }

    suspend fun removeVideoFromPlaylist(playlistId: Long, videoId: String) {
        val updated = dao.getVideoPlaylistItems(playlistId).map { it.videoId }.filterNot { it == videoId }
        dao.replaceVideoPlaylistItems(playlistId, updated)
    }

    suspend fun toggleFavorite(trackUri: String, currentlyFavorite: Boolean) {
        if (currentlyFavorite) {
            dao.removeFavorite(trackUri)
        } else {
            dao.addFavorite(FavoriteTrackEntity(trackUri))
        }
    }

    suspend fun createPlaylist(name: String, initialTrackUris: List<String> = emptyList(), coverArtUri: String? = null): Long {
        val cleanName = name.trim().ifEmpty { "New Playlist" }
        val id = dao.insertPlaylist(
            PlaylistEntity(name = cleanName, coverArtUri = coverArtUri)
        )
        if (initialTrackUris.isNotEmpty()) {
            dao.replacePlaylistTracks(id, initialTrackUris)
        }
        return id
    }

    suspend fun renamePlaylist(playlistId: Long, newName: String) {
        val clean = newName.trim()
        if (clean.isNotEmpty()) {
            dao.renamePlaylist(playlistId, clean)
        }
    }

    suspend fun deletePlaylist(playlistId: Long) {
        clearPlaylistCover(playlistId)
        dao.deletePlaylist(playlistId)
    }

    suspend fun addTrackToPlaylist(playlistId: Long, trackUri: String, coverArtUri: String? = null) {
        val existing = dao.getPlaylistTracks(playlistId).map { it.trackUri }.toMutableList()
        if (trackUri !in existing) {
            existing.add(trackUri)
            dao.replacePlaylistTracks(playlistId, existing)
            if (existing.size == 1 && coverArtUri != null) {
                dao.updatePlaylistCover(playlistId, coverArtUri)
            }
        }
    }

    suspend fun addTracksToPlaylist(playlistId: Long, trackUris: List<String>, fallbackCoverUri: String? = null) {
        if (trackUris.isEmpty()) return
        val existing = dao.getPlaylistTracks(playlistId).map { it.trackUri }.toMutableList()
        val existingSet = existing.toHashSet()
        var added = false
        for (uri in trackUris) {
            if (existingSet.add(uri)) {
                existing.add(uri)
                added = true
            }
        }
        if (added) {
            dao.replacePlaylistTracks(playlistId, existing)
            if (fallbackCoverUri != null) {
                val existingCover = dao.observePlaylists().first()
                    .firstOrNull { it.id == playlistId }?.coverArtUri
                if (existingCover.isNullOrBlank()) {
                    dao.updatePlaylistCover(playlistId, fallbackCoverUri)
                }
            }
        }
    }

    suspend fun removeTrackFromPlaylist(playlistId: Long, trackUri: String) {
        val updated = dao.getPlaylistTracks(playlistId).map { it.trackUri }.filterNot { it == trackUri }
        dao.replacePlaylistTracks(playlistId, updated)
    }

    suspend fun moveTrackInPlaylist(playlistId: Long, fromIndex: Int, toIndex: Int) {
        val current = dao.getPlaylistTracks(playlistId).map { it.trackUri }
        val reordered = com.example.ui.components.moveListItem(current, fromIndex, toIndex)
        if (reordered !== current) {
            dao.replacePlaylistTracks(playlistId, reordered)
        }
    }

    class ModAlreadyExistsException(val modName: String) :
        IllegalStateException("A custom mod named \"$modName\" already exists.")

    suspend fun hasCustomModNamed(name: String): Boolean {
        val clean = name.trim()
        if (clean.isEmpty()) return false
        return dao.getCustomModByName(clean) != null
    }

    suspend fun saveCustomMod(
        name: String,
        params: AudioModParams,
        overwrite: Boolean = false
    ): Result<String> {
        val clean = name.trim()
        if (clean.isEmpty() || clean.length > 40) {
            return Result.failure(IllegalArgumentException("Name must be 1–40 characters."))
        }
        if (clean.lowercase() in BuiltInPresets.builtInNamesLower) {
            return Result.failure(IllegalArgumentException("Choose a different name than a built-in preset."))
        }
        val existing = dao.getCustomModByName(clean)
        if (existing != null && !overwrite) {
            return Result.failure(ModAlreadyExistsException(existing.name))
        }
        val id = existing?.id ?: "custom_${UUID.randomUUID().toString().take(8)}"
        dao.upsertCustomMod(
            CustomAudioModEntity(
                id = id,
                name = clean,
                tapeMode = params.tapeMode,
                speedPercent = params.speedPercent.coerceIn(50, 200),
                pitchSemitones = params.pitchSemitones.coerceIn(-12f, 12f),
                reverbAmount = params.reverbAmount.coerceIn(0, 100),
                echoAmount = params.echoAmount.coerceIn(0, 100),
                bassBoostAmount = params.bassBoostAmount.coerceIn(0, 100),
                lowPassHz = params.lowPassHz,
                highPassHz = params.highPassHz,
                saturationAmount = params.saturationAmount.coerceIn(0, 100),
                updatedAt = System.currentTimeMillis()
            )
        )
        return Result.success(id)
    }

    suspend fun deleteCustomMod(id: String) {
        dao.deleteCustomMod(id)
        val prefs = preferencesRepository.current()
        if (prefs.activeSavedModId == id) {
            preferencesRepository.setActiveSavedModId(null)
        }
    }

    suspend fun resolveSavedModOnStartup(): AudioModPreset? {
        val prefs = preferencesRepository.current()
        if (!prefs.audioModStayOn) return null
        val savedId = prefs.activeSavedModId ?: return null
        BuiltInPresets.findById(savedId)?.let { return it }
        val custom = dao.getCustomModById(savedId) ?: run {
            preferencesRepository.setActiveSavedModId(null)
            return null
        }
        val params = AudioModParams(
            enabled = true,
            tapeMode = custom.tapeMode,
            speedPercent = custom.speedPercent,
            pitchSemitones = custom.pitchSemitones,
            reverbAmount = custom.reverbAmount,
            echoAmount = custom.echoAmount,
            bassBoostAmount = custom.bassBoostAmount,
            lowPassHz = custom.lowPassHz,
            highPassHz = custom.highPassHz,
            saturationAmount = custom.saturationAmount,
            peakLimiterEnabled = prefs.peakLimiterEnabled
        )
        return AudioModPreset(
            id = custom.id,
            name = custom.name,
            subtitle = "${custom.speedPercent}%",
            params = params,
            isBuiltIn = false
        )
    }

    suspend fun importTempModJson(rawJson: String, overwrite: Boolean = false): Result<String> {
        return when (val result = TempModCodec.decode(rawJson)) {
            is TempModParseResult.Error -> Result.failure(IllegalArgumentException(result.message))
            is TempModParseResult.Success -> saveCustomMod(
                name = result.mod.name,
                params = TempModCodec.toParams(result.mod),
                overwrite = overwrite
            )
        }
    }

    private fun takePersistableRead(uri: Uri) {
        try {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: SecurityException) {
        } catch (_: UnsupportedOperationException) {
        }
    }

    private fun CachedAudioEntity.toDomain(): Track = Track(
        id = id,
        uri = uri,
        title = title,
        artist = artist,
        album = album,
        albumId = albumId,
        albumArtUri = albumArtUri,
        durationMs = durationMs,
        dateAdded = dateAdded,
        mimeType = mimeType,
        folderName = folderName,
        sizeBytes = sizeBytes,
        lastModifiedMs = lastModifiedMs
    )

    private fun VideoEntity.toDomain(): VideoItem = VideoItem(
        id = id,
        uri = uri,
        title = title,
        durationMs = durationMs,
        width = width,
        height = height,
        sizeBytes = sizeBytes,
        addedAt = addedAt,
        lastPositionMs = lastPositionMs,
        folderName = folderName,
        mimeType = mimeType,
        lastModifiedMs = lastModifiedMs,
        thumbnailUri = thumbnailUri,
        sourceTreeUri = sourceTreeUri
    )
}
