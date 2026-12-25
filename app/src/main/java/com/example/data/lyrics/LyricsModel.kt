package com.example.data.lyrics

data class LyricLine(
    val timeMs: Long, // -1L for unsynced plain text
    val text: String
)

enum class LyricsSource {
    LOCAL_FILE,
    CACHED_OFFLINE,
    LRCLIB_ONLINE,
    NONE
}

data class TrackLyrics(
    val trackUri: String,
    val title: String,
    val artist: String,
    val isSynced: Boolean,
    val lines: List<LyricLine>,
    val source: LyricsSource,
    /** True when matched lyric duration differs from the track duration by more than 6 seconds. */
    val isApproximate: Boolean = false
)
