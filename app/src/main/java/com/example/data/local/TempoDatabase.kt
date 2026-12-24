package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        PlaylistEntity::class,
        PlaylistTrackEntity::class,
        CustomAudioModEntity::class,
        VideoEntity::class,
        FavoriteTrackEntity::class,
        ImportedAudioEntity::class,
        CachedAudioEntity::class,
        VideoPlaylistEntity::class,
        VideoPlaylistItemEntity::class
    ],
    version = 3,
    exportSchema = true
)
abstract class TempoDatabase : RoomDatabase() {
    abstract fun tempoDao(): TempoDao

    companion object {
        @Volatile
        private var INSTANCE: TempoDatabase? = null

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `videos` ADD COLUMN `folderName` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `videos` ADD COLUMN `mimeType` TEXT NOT NULL DEFAULT 'video/*'")
                db.execSQL("ALTER TABLE `videos` ADD COLUMN `lastModifiedMs` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `videos` ADD COLUMN `thumbnailUri` TEXT")
                db.execSQL("ALTER TABLE `videos` ADD COLUMN `sourceTreeUri` TEXT")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `cached_audio` (
                        `id` TEXT NOT NULL,
                        `uri` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `album` TEXT NOT NULL,
                        `albumId` INTEGER NOT NULL,
                        `albumArtUri` TEXT,
                        `durationMs` INTEGER NOT NULL,
                        `dateAdded` INTEGER NOT NULL,
                        `mimeType` TEXT NOT NULL,
                        `folderName` TEXT NOT NULL,
                        `sizeBytes` INTEGER NOT NULL,
                        `lastModifiedMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `video_playlists` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `coverArtUri` TEXT,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `video_playlist_items` (
                        `playlistId` INTEGER NOT NULL,
                        `videoId` TEXT NOT NULL,
                        `position` INTEGER NOT NULL,
                        PRIMARY KEY(`playlistId`, `position`),
                        FOREIGN KEY(`playlistId`) REFERENCES `video_playlists`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_video_playlist_items_playlistId` ON `video_playlist_items` (`playlistId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_video_playlist_items_videoId` ON `video_playlist_items` (`videoId`)")
            }
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `imported_audio` ADD COLUMN `sizeBytes` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `imported_audio` ADD COLUMN `lastModifiedMs` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `imported_audio` ADD COLUMN `sourceTreeUri` TEXT")
            }
        }

        fun getInstance(context: Context): TempoDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    TempoDatabase::class.java,
                    "tempo_local.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
