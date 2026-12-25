package com.example.data.matching

import java.text.Normalizer

/** Metadata snapshot extracted from a local audio file for song identification. */
data class LocalTagInfo(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val durationSeconds: Double = 0.0,
    val comment: String = ""
)

/**
 * Pure Kotlin port of EchoDeck's `DisplayNames`:
 * Tidies display and lookup names without renaming files on disk.
 */
object DisplayNames {
    private val SITE = Regex(
        """^\s*(?:[\w-]+\.)+(?:net|com|app|xyz|org|io|cc|to|me|site|co|ca|info|ws|tv|pro)\s*[-–—_:]\s*""",
        RegexOption.IGNORE_CASE
    )
    private val BRACKETED = Regex(
        """\s*[\(\[【「『][^\)\]】」』]*(?:official|video|audio|lyric|visuali[sz]er|prod\.?|kbps|\d{3,4}p\b|\bhd\b|\bhq\b|\b[48]k\b|\bmv\b|\bm/v\b|remaster|clip|music video|full song|explicit|out now|free download)[^\)\]】」』]*[\)\]】」』]""",
        RegexOption.IGNORE_CASE
    )
    private val VIDEO_ID = Regex("""\s*\[[A-Za-z0-9_-]{11}]""")
    private val TRAILING_QUALITY = Regex(
        """\s*[\(\[]?\s*\d{2,3}\s*kbps\s*[\)\]]?\s*$""",
        RegexOption.IGNORE_CASE
    )
    private val PIPE_TAIL = Regex(
        """\s*[|｜]\s*(?:lyrics?|official|audio|video|visuali[sz]er|music|clip|mv|hd|hq|4k|full|new|explicit).*$""",
        RegexOption.IGNORE_CASE
    )
    private val STRONG_TAIL = Regex(
        """(?:^|[\s\-–—|:~/])+(?:official\s+(?:(?:music|lyrics?|lyrical|hd|4k)\s+)?(?:video|audio|visuali[sz]er|mv|m/v|clip)|(?:music|lyrics?|lyrical|visuali[sz]er)\s+video|(?:with|w/)\s+lyrics|full\s+(?:song|audio|video)|(?:hd|hq|4k|uhd)(?:\s+(?:audio|video))?)\s*$""",
        RegexOption.IGNORE_CASE
    )
    private val WEAK_TAIL = Regex(
        """(\s+[-–—]\s+|\s+)(?:lyrics?|audio|video|visuali[sz]er)\s*$""",
        RegexOption.IGNORE_CASE
    )
    private val HASHTAGS = Regex("""(?:\s+#(?!\d)[\p{L}_][\p{L}\p{N}_]*)+\s*$""")
    private val SPACES = Regex("""\s{2,}""")
    private val HTML_ENTITY = Regex("""&(?:#(\d+)|#x([0-9a-fA-F]+)|([a-zA-Z]+));""")

    fun tidy(name: String?): String {
        if (name.isNullOrBlank()) return name.orEmpty()

        var s = decodeHtmlEntities(name)
        s = SITE.replace(s, "")
        s = VIDEO_ID.replace(s, "")
        s = BRACKETED.replace(s, "")
        s = PIPE_TAIL.replace(s, "")
        s = TRAILING_QUALITY.replace(s, "")
        s = HASHTAGS.replace(s, "")
        s = stripTails(s)
        s = SPACES.replace(s, " ").trim(' ', '-', '_', '.', '–', '—')
        return if (s.length >= 2) s else name
    }

    fun cleanFileName(fileName: String): String {
        val dot = fileName.lastIndexOf('.')
        val ext = if (dot >= 0) fileName.substring(dot) else ""
        if (ext.length !in 2..5) return tidy(fileName)
        val stem = fileName.substring(0, dot)
        return tidy(stem) + ext
    }

    internal fun decodeHtmlEntities(input: String): String {
        if (!input.contains('&')) return input
        return HTML_ENTITY.replace(input) { match ->
            val dec = match.groupValues[1]
            val hex = match.groupValues[2]
            val named = match.groupValues[3]
            when {
                dec.isNotEmpty() -> dec.toIntOrNull()?.let { codePoint ->
                    runCatching { String(Character.toChars(codePoint)) }.getOrNull()
                } ?: match.value
                hex.isNotEmpty() -> hex.toIntOrNull(16)?.let { codePoint ->
                    runCatching { String(Character.toChars(codePoint)) }.getOrNull()
                } ?: match.value
                else -> when (named.lowercase()) {
                    "amp" -> "&"
                    "lt" -> "<"
                    "gt" -> ">"
                    "quot" -> "\""
                    "apos" -> "'"
                    "nbsp" -> " "
                    else -> match.value
                }
            }
        }
    }

    private fun hasDash(s: String): Boolean =
        s.contains(" - ") || s.contains(" – ") || s.contains(" — ")

    private fun stripTails(input: String): String {
        var s = input
        repeat(4) {
            val before = s
            val strong = STRONG_TAIL.replace(s, "")
            if (strong != s) {
                s = strong.trimEnd(' ', '-', '–', '—', '|', ':', '~', '_')
                return@repeat
            }

            val m = WEAK_TAIL.find(s)
            if (m != null) {
                val rest = s.substring(0, m.range.first).trimEnd()
                val sep = m.groupValues[1]
                val dash = sep.contains('-') || sep.contains('–') || sep.contains('—')
                if (rest.length >= 2 && (!dash || hasDash(rest))) {
                    s = rest
                }
            }

            s = s.trimEnd(' ', '-', '–', '—', '|', ':', '~', '_')
            if (s == before) return s
        }
        return s
    }
}

/**
 * Pure Kotlin port of EchoDeck's `TextMatch` with full Unicode combining-mark preservation
 * for non-Latin scripts (e.g., Devanagari "दिन" != "दान") while still folding Latin accents
 * (e.g., "Beyoncé" == "Beyonce").
 */
object TextMatch {
    private val IN_BRACKETS = Regex("""[\(\[][^\)\]]*[\)\]]""")
    private val FEATURE = Regex(
        """\s*[\(\[]?\s*\b(?:feat\.?|ft\.?|featuring)\s+.*$""",
        RegexOption.IGNORE_CASE
    )
    private val NON_TEXT_KEEP_MARKS = Regex("""[^\p{L}\p{N}\p{M}]""")

    fun stripFeature(title: String?): String = FEATURE.replace(title.orEmpty(), "").trim()

    fun norm(s: String?): String {
        if (s.isNullOrEmpty()) return ""
        val withoutBrackets = IN_BRACKETS.replace(s, "")
        val withoutFeature = FEATURE.replace(withoutBrackets, "")
        val folded = foldLatinDiacriticsKeepScriptMarks(withoutFeature)
        return NON_TEXT_KEEP_MARKS.replace(folded, "").lowercase()
    }

    fun sameTitle(a: String?, b: String?): Boolean {
        val x = norm(a)
        val y = norm(b)
        if (x.isEmpty() || y.isEmpty()) return false
        if (x == y) return true
        return minOf(x.length, y.length) >= 6 && similarity(x, y) >= 0.88
    }

    fun sameArtist(wanted: String?, found: String?): Boolean {
        val w = norm(wanted)
        val f = norm(found)
        if (w.isEmpty()) return true
        if (f.isEmpty()) return false
        if (w == f) return true
        if (minOf(w.length, f.length) >= 3 && (f.contains(w) || w.contains(f))) return true
        return similarity(w, f) >= 0.85
    }

    fun similarity(a: String, b: String): Double {
        if (a.isEmpty() && b.isEmpty()) return 1.0
        val maxLen = maxOf(a.length, b.length)
        return 1.0 - levenshtein(a, b).toDouble() / maxLen.toDouble()
    }

    /**
     * Decomposes to NFD and strips combining diacritical marks (U+0300..U+036F) ONLY when
     * attached to a Latin base letter, then recomposes to NFC.
     * All non-Latin combining marks (`\p{M}`, such as Devanagari matras, Arabic harakat,
     * Hebrew niqqud, Thai tone marks) remain intact so words like "दिन" and "दान" never collapse.
     */
    internal fun foldLatinDiacriticsKeepScriptMarks(input: String): String {
        val nfd = runCatching { Normalizer.normalize(input, Normalizer.Form.NFD) }.getOrDefault(input)
        val out = StringBuilder(nfd.length)
        var lastWasLatin = false
        for (ch in nfd) {
            if (ch in '\u0300'..'\u036F') {
                if (lastWasLatin) {
                    continue
                }
                out.append(ch)
            } else {
                out.append(ch)
                lastWasLatin = ch in 'A'..'Z' || ch in 'a'..'z'
            }
        }
        return runCatching { Normalizer.normalize(out.toString(), Normalizer.Form.NFC) }
            .getOrDefault(out.toString())
    }

    private fun levenshtein(a: String, b: String): Int {
        var previous = IntArray(b.length + 1) { it }
        var current = IntArray(b.length + 1)
        for (i in 1..a.length) {
            current[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = minOf(
                    minOf(current[j - 1] + 1, previous[j] + 1),
                    previous[j - 1] + cost
                )
            }
            val tmp = previous
            previous = current
            current = tmp
        }
        return previous[b.length]
    }
}

/**
 * Pure Kotlin port of EchoDeck's `SongText`:
 * Word-level helpers for comparing song titles and artist names across all scripts.
 */
object SongText {
    private val STOP_WORDS = setOf(
        "the", "a", "an", "and", "feat", "ft", "featuring", "with", "vs", "x", "of"
    )

    private val BRACKETS = Regex("""[\(\[【「『][^\)\]】」』]*[\)\]】」』]""")
    private val ARTIST_SPLIT = Regex(
        """\s*(?:&|,|;|/|\+|\bx\b|\band\b|\bfeat\.?|\bft\.?|\bfeaturing\b|\bwith\b|\bvs\.?)\s*""",
        RegexOption.IGNORE_CASE
    )
    private val FEAT_CLAUSE = Regex(
        """\b(?:feat\.?|ft\.?|featuring)\s+([^\)\]]+)""",
        RegexOption.IGNORE_CASE
    )
    private val LEADING_TRACK = Regex("""^\s*\d{1,3}\s*(?:[-._)]\s+|\s+[-–—]\s+)""")
    private val TOPIC_TAIL = Regex("""\s*[-–—]\s*Topic\s*$""", RegexOption.IGNORE_CASE)
    private val VEVO_TAIL = Regex("""\s*(?:-\s*)?VEVO\s*$""", RegexOption.IGNORE_CASE)
    private val OFFICIAL_TAIL = Regex("""\s+Official\s*$""", RegexOption.IGNORE_CASE)
    private val EMOJI = Regex("""(?:[\u2600-\u27BF\uFE0F]|[\uD83C-\uDBFF][\uDC00-\uDFFF])+""")
    private val SPACES = Regex("""\s{2,}""")
    private val JUNK_ARTIST = Regex(
        """^(?:unknown(?:\s+artist)?|<unknown>|various(?:\s+artists)?|va|n/?a|none|artist|youtube|audio|music)$""",
        RegexOption.IGNORE_CASE
    )
    private val JUNK_TITLE = Regex(
        """^(?:track\s*\d{1,3}|untitled|unknown(?:\s+title)?|<unknown>|audio\s*track(?:\s*\d+)?|title)$""",
        RegexOption.IGNORE_CASE
    )

    /** Versions of a song that are not the studio original. */
    val JUNK = Regex(
        """\b(?:karaoke|instrumental|tribute|originally\s+performed|made\s+famous|piano\s+version|lullaby|8d|nightcore|slowed|sped\s+up|reverb|remix|cover|acoustic|live)\b""",
        RegexOption.IGNORE_CASE
    )

    fun stripBrackets(s: String?): String =
        SPACES.replace(BRACKETS.replace(s.orEmpty(), " "), " ").trim()

    /**
     * Lowercase tokens preserving letters (`\p{L}`), digits (`\p{N}`), and non-Latin combining
     * marks (`\p{M}`) while folding Latin diacritics (`Beyoncé` -> `beyonce`) and stripping
     * apostrophes and filler words. Returns empty list when there are no comparable tokens.
     */
    fun tokens(s: String?): List<String> {
        if (s.isNullOrBlank()) return emptyList()
        val folded = TextMatch.foldLatinDiacriticsKeepScriptMarks(s)
        val sb = StringBuilder(folded.length)
        var i = 0
        while (i < folded.length) {
            val cp = folded.codePointAt(i)
            val charCount = Character.charCount(cp)
            val ch = folded[i]
            when {
                ch == '\'' || ch == '\u2019' || ch == '`' -> {
                    // "Taylor's" -> "taylors"
                }
                isLetterDigitOrMark(cp) -> {
                    sb.append(String(Character.toChars(cp)).lowercase())
                }
                else -> sb.append(' ')
            }
            i += charCount
        }

        val all = sb.toString().split(' ').filter { it.isNotEmpty() }
        val filtered = all.filter { it !in STOP_WORDS }
        // A title made only of filler words ("The The", "And") keeps them.
        return if (filtered.isNotEmpty()) filtered else all
    }

    private fun isLetterDigitOrMark(cp: Int): Boolean {
        val type = Character.getType(cp)
        return Character.isLetterOrDigit(cp) ||
            type == Character.NON_SPACING_MARK.toInt() ||
            type == Character.COMBINING_SPACING_MARK.toInt() ||
            type == Character.ENCLOSING_MARK.toInt()
    }

    fun sameToken(a: String, b: String): Boolean {
        if (a == b) return true
        if (a.length < 5 || b.length < 5 || kotlin.math.abs(a.length - b.length) > 1) return false
        return TextMatch.similarity(a, b) >= 0.8
    }

    fun containsToken(words: List<String>, token: String): Boolean {
        for (i in words.indices) {
            if (sameToken(words[i], token)) return true
        }
        return false
    }

    fun artistSets(artist: String, title: String): List<List<String>> {
        val sets = mutableListOf<List<String>>()
        fun add(name: String) {
            val words = tokens(name)
            if (words.isNotEmpty()) sets.add(words)
        }
        add(artist)
        for (part in ARTIST_SPLIT.split(artist)) add(part)
        for (match in FEAT_CLAUSE.findAll(title)) {
            val clause = match.groupValues[1]
            add(clause)
            for (part in ARTIST_SPLIT.split(clause)) add(part)
        }
        return sets
    }

    fun cleanArtist(artist: String?): String {
        var a = artist.orEmpty().trim()
        if (a.isEmpty()) return ""
        a = TOPIC_TAIL.replace(a, "")
        a = VEVO_TAIL.replace(a, "")
        a = OFFICIAL_TAIL.replace(a, "")
        a = SPACES.replace(a, " ").trim(' ', '-', '_', '–', '—')
        return if (JUNK_ARTIST.matches(a)) "" else a
    }

    fun polish(s: String?): String {
        val text = s.orEmpty()
        var p = EMOJI.replace(text, " ")
        p = LEADING_TRACK.replace(p, "")
        p = TOPIC_TAIL.replace(p, "")
        p = SPACES.replace(p, " ").trim(' ', '-', '_', '–', '—', '|')
        return if (p.isNotEmpty()) p else text.trim()
    }

    fun splitArtistTitle(name: String): Pair<String, String> {
        val idxDash = listOf(" - ", " – ", " — ")
            .map { sep -> sep to name.indexOf(sep) }
            .filter { it.second >= 0 }
            .minByOrNull { it.second }
        if (idxDash != null) {
            val (sep, pos) = idxDash
            val left = name.substring(0, pos).trim()
            val right = name.substring(pos + sep.length).trim()
            if (left.isNotEmpty() && right.isNotEmpty()) {
                return left to right
            }
        }
        return "" to name
    }

    fun fileNameWithoutExtension(path: String): String {
        if (path.isBlank()) return ""
        val decoded = if (path.contains('%')) {
            runCatching { java.net.URLDecoder.decode(path, "UTF-8") }.getOrDefault(path)
        } else path
        val noQuery = decoded.substringBefore('?').substringBefore('#')
        val lastName = noQuery.substringAfterLast('/').substringAfterLast('\\')
        val dot = lastName.lastIndexOf('.')
        return if (dot > 0) lastName.substring(0, dot) else lastName
    }

    fun fromFileName(path: String): Pair<String, String> {
        val name = polish(DisplayNames.tidy(fileNameWithoutExtension(path)))
        val (artist, title) = splitArtistTitle(name)
        return cleanArtist(artist) to title
    }

    fun local(path: String, tags: LocalTagInfo): Pair<String, String> {
        var artist = cleanArtist(tags.artist)
        var title = if (JUNK_TITLE.matches(tags.title.trim())) "" else polish(DisplayNames.tidy(tags.title))

        if (title.isNotEmpty()) {
            val (splitA, splitT) = splitArtistTitle(title)
            if (artist.isEmpty()) {
                artist = cleanArtist(splitA)
                title = splitT
            } else if (splitA.isNotEmpty()) {
                if (TextMatch.sameArtist(artist, splitA)) title = splitT
                else if (TextMatch.sameArtist(artist, splitT)) title = splitA
            }
        }

        if (title.isEmpty()) {
            val (nameA, nameT) = fromFileName(path)
            title = nameT
            if (artist.isEmpty()) artist = nameA
        } else if (artist.isEmpty()) {
            val (nameA, nameT) = fromFileName(path)
            if (nameA.isNotEmpty() && TextMatch.sameTitle(title, nameT)) artist = nameA
        }

        val bare = TextMatch.stripFeature(title)
        return TextMatch.stripFeature(artist) to (if (bare.isNotEmpty()) bare else title)
    }
}
