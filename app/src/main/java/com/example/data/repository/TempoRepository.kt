package com.example.data.repository

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.R
import com.example.data.local.AppPreferences
import com.example.data.local.CustomAudioModEntity
import com.example.data.local.FavoriteTrackEntity
import com.example.data.local.PlaylistEntity
import com.example.data.local.PreferencesRepository
import com.example.data.local.TempoDao
import com.example.data.local.TempoDatabase
import android.graphics.BitmapFactory
import androidx.core.content.FileProvider
import com.example.data.media.AudioImportReport
import com.example.data.media.LocalMediaScanner
import com.example.data.media.TrackDetailsInfo
import com.example.data.model.AudioModParams
import com.example.data.model.AudioModPreset
import com.example.data.model.BuiltInPresets
import com.example.data.model.PlaylistSummary
import com.example.data.model.Track
import com.example.data.model.VideoItem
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
    private val dao: TempoDao = db.tempoDao()
    val preferencesRepository = PreferencesRepository(context)
    private val scanner = LocalMediaScanner(context)

    val preferences: Flow<AppPreferences> = preferencesRepository.preferences

    val favorites: Flow<Set<String>> = dao.observeFavorites()
        .map { list -> list.map { it.trackUri }.toSet() }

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
                    isImportedSaf = true
                )
            }
        }
        .flowOn(Dispatchers.IO)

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
        .map { entities ->
            entities.map {
                VideoItem(
                    id = it.id,
                    uri = it.uri,
                    title = it.title,
                    durationMs = it.durationMs,
                    width = it.width,
                    height = it.height,
                    sizeBytes = it.sizeBytes,
                    addedAt = it.addedAt,
                    lastPositionMs = it.lastPositionMs
                )
            }
        }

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

    suspend fun scanDeviceAudio(): List<Track> = scanner.scanDeviceAudio()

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
        val scan = scanner.scanDocumentTreeForAudio(treeUri)
        val report = importAudioUris(scan.uris)
        report.copy(
            hitFileLimit = scan.hitFileLimit,
            hitDepthLimit = scan.hitDepthLimit
        )
    }

    suspend fun scanDeviceVideos(): List<VideoItem> {
        val entities = scanner.scanDeviceVideos()
        val existing = dao.observeVideos().first()
        val existingByUri = existing.associateBy { it.uri }
        val scannedIds = entities.map { it.id }.toHashSet()

        // Remove stale MediaStore video entries deleted from the device while keeping manually imported vid_* rows!
        val staleMediaStoreIds = existing
            .filter { it.id.startsWith("msvid_") && it.id !in scannedIds }
            .map { it.id }
        if (staleMediaStoreIds.isNotEmpty()) {
            dao.deleteVideosByIds(staleMediaStoreIds)
        }

        if (entities.isNotEmpty()) {
            val merged = entities.map { entity ->
                val prev = existingByUri[entity.uri]
                if (prev != null && prev.lastPositionMs > 0L) {
                    entity.copy(lastPositionMs = prev.lastPositionMs)
                } else {
                    entity
                }
            }
            dao.upsertVideos(merged)
            return merged.map {
                VideoItem(
                    id = it.id,
                    uri = it.uri,
                    title = it.title,
                    durationMs = it.durationMs,
                    width = it.width,
                    height = it.height,
                    sizeBytes = it.sizeBytes,
                    addedAt = it.addedAt,
                    lastPositionMs = it.lastPositionMs
                )
            }
        }
        return emptyList()
    }

    suspend fun getVideoThumbnailUri(videoUri: String): String? =
        scanner.getOrCreateVideoThumbnail(videoUri)

    /**
     * Atomically copies a user-selected image to a temp file, validates its image bounds,
     * swaps it into place, and deletes the previous file ONLY after the new one is valid.
     */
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
        // Validate image header before replacing existing background/cover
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
        // Delete previous versions ONLY after new file succeeded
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
        }
        return entities.size
    }

    suspend fun updateVideoPosition(videoId: String, positionMs: Long) {
        dao.updateVideoPosition(videoId, positionMs.coerceAtLeast(0L))
    }

    suspend fun deleteVideo(videoId: String) {
        dao.deleteVideo(videoId)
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

    suspend fun hasCustomModNamed(name: String): Boolean {
        val clean = name.trim()
        if (clean.isEmpty()) return false
        return dao.getCustomModByName(clean) != null
    }

    suspend fun saveCustomMod(name: String, params: AudioModParams): Result<String> {
        val clean = name.trim()
        if (clean.isEmpty() || clean.length > 40) {
            return Result.failure(IllegalArgumentException("Name must be 1–40 characters."))
        }
        if (clean.lowercase() in BuiltInPresets.builtInNamesLower) {
            return Result.failure(IllegalArgumentException("Choose a different name than a built-in preset."))
        }
        val existing = dao.getCustomModByName(clean)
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
            // Deleted saved mod must not come back on cold start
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

    suspend fun importTempModJson(rawJson: String): Result<String> {
        return when (val result = TempModCodec.decode(rawJson)) {
            is TempModParseResult.Error -> Result.failure(IllegalArgumentException(result.message))
            is TempModParseResult.Success -> saveCustomMod(result.mod.name, TempModCodec.toParams(result.mod))
        }
    }

    private fun takePersistableRead(uri: Uri) {
        try {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: SecurityException) {
            // Photo Picker URIs may grant temporary/session read access cleanly without persistable flag
        } catch (_: UnsupportedOperationException) {
            // Safe to ignore
        }
    }
}
