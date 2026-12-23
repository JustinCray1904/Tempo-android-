package com.example.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val coverArtUri: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "playlist_tracks",
    primaryKeys = ["playlistId", "position"],
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("playlistId"), Index("trackUri")]
)
data class PlaylistTrackEntity(
    val playlistId: Long,
    val trackUri: String,
    val position: Int
)

@Entity(tableName = "custom_audio_mods")
data class CustomAudioModEntity(
    @PrimaryKey val id: String,
    val name: String,
    val tapeMode: Boolean,
    val speedPercent: Int,
    val pitchSemitones: Float,
    val reverbAmount: Int,
    val echoAmount: Int,
    val bassBoostAmount: Int,
    val lowPassHz: Int,
    val highPassHz: Int,
    val saturationAmount: Int,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "videos")
data class VideoEntity(
    @PrimaryKey val id: String,
    val uri: String,
    val title: String,
    val durationMs: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val sizeBytes: Long = 0L,
    val addedAt: Long = System.currentTimeMillis(),
    val lastPositionMs: Long = 0L
)

@Entity(tableName = "favorite_tracks")
data class FavoriteTrackEntity(
    @PrimaryKey val trackUri: String,
    val addedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "imported_audio")
data class ImportedAudioEntity(
    @PrimaryKey val uri: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val mimeType: String,
    val addedAt: Long = System.currentTimeMillis()
)
