package com.example.data.lyrics

import java.util.regex.Pattern

object LrcParser {
    // Matches [01:23.45] or [01:23.456] or [01:23]
    private val TIME_TAG_PATTERN = Pattern.compile("\\[(\\d{1,2}):(\\d{2})(?:\\.(\\d{1,3}))?\\]")

    fun parse(rawText: String): List<LyricLine> {
        if (rawText.isBlank()) return emptyList()

        val lines = rawText.lines()
        val parsed = mutableListOf<LyricLine>()
        var foundAnyTimestamp = false

        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.equals("null", ignoreCase = true)) continue

            val matcher = TIME_TAG_PATTERN.matcher(trimmed)
            val lineTimes = mutableListOf<Long>()
            var lastTagEnd = 0

            while (matcher.find()) {
                val minStr = matcher.group(1) ?: "0"
                val secStr = matcher.group(2) ?: "0"
                val fracStr = matcher.group(3) ?: "0"

                val minutes = minStr.toLongOrNull() ?: 0L
                val seconds = secStr.toLongOrNull() ?: 0L
                val millis = when (fracStr.length) {
                    1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
                    2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                    3 -> fracStr.toLongOrNull() ?: 0L
                    else -> (fracStr.take(3).toLongOrNull() ?: 0L)
                }

                val timeMs = (minutes * 60L + seconds) * 1000L + millis
                lineTimes.add(timeMs)
                lastTagEnd = matcher.end()
            }

            if (trimmed.startsWith("[ti:", ignoreCase = true) ||
                trimmed.startsWith("[ar:", ignoreCase = true) ||
                trimmed.startsWith("[al:", ignoreCase = true) ||
                trimmed.startsWith("[by:", ignoreCase = true) ||
                trimmed.startsWith("[offset:", ignoreCase = true)
            ) {
                continue
            }

            if (lineTimes.isNotEmpty()) {
                foundAnyTimestamp = true
                val lyricContent = trimmed.substring(lastTagEnd).trim()
                if (lyricContent.isEmpty() || lyricContent.equals("null", ignoreCase = true)) continue
                for (timeMs in lineTimes) {
                    parsed.add(LyricLine(timeMs = timeMs, text = lyricContent))
                }
            } else if (!foundAnyTimestamp) {
                // If this is plain text without any time tags
                parsed.add(LyricLine(timeMs = -1L, text = trimmed))
            }
        }

        return if (foundAnyTimestamp) {
            parsed.filter { it.timeMs >= 0L }.sortedBy { it.timeMs }
        } else {
            parsed
        }
    }
}
