package com.example.data.model

enum class AudioSortOrder(val label: String) {
    TITLE_ASC("Title (A–Z)"),
    TITLE_DESC("Title (Z–A)"),
    ARTIST_ASC("Artist"),
    DATE_ADDED_DESC("Recently Added"),
    DURATION_DESC("Duration (Longest)"),
    MOST_PLAYED("Most Played")
}

enum class VideoSortOrder(val label: String) {
    NAME_ASC("Name (A–Z)"),
    DATE_DESC("Date (Newest)"),
    DURATION_DESC("Duration (Longest)"),
    DURATION_ASC("Duration (Shortest)"),
    SIZE_DESC("File Size")
}
