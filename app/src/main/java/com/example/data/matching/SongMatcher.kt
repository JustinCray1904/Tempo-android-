package com.example.data.matching

import kotlin.math.abs

/** One song entry returned by an online catalogue (Deezer, iTunes). */
data class SongCandidate(
    val title: String,
    val artist: String,
    val album: String,
    val seconds: Double,
    val cover: String?,
    val rank: Int
)

/** Prepared local track information used to score many catalogue entries. */
class SongQuery(
    artist: String,
    title: String,
    val seconds: Double,
    rawText: String
) {
    val artist: String = artist
    val title: String = title
    val clean: List<String> = SongText.tokens("$artist $title")
    val raw: List<String> = SongText.tokens("$rawText $artist $title")
    val junkWanted: Boolean = SongText.JUNK.containsMatchIn("$rawText $title")
}

/**
 * Exact Kotlin port of EchoDeck's `SongMatcher`:
 * Rejects mismatched candidates and scores valid matches.
 */
object SongMatcher {
    const val ACCEPT = 75.0

    /**
     * Returns the match score if [c] is accepted as the same song as [q], or `null` if rejected.
     * Rules:
     * 1. Every word of the candidate title (bracket-stripped, fallback full) must appear in `q.raw`.
     * 2. Candidate `title + artist` must explain at least 70% of `q.clean` words.
     * 3. When `q.artist` is known, at least one credited artist set must have all tokens in `q.raw`.
     * 4. When `q.artist` is unknown, length must be within 10 s (or candidate must be rank 0 if missing duration).
     * 5. Rejects candidates when there are no tokens to compare.
     */
    fun tryScore(q: SongQuery, c: SongCandidate): Double? = evaluateCandidate(q, c).first

    /**
     * Evaluates [c] against [q] and returns `(score, reason)` where `score` is non-null
     * when accepted and `reason` records the exact accept score or rejection reason for logging.
     */
    fun evaluateCandidate(q: SongQuery, c: SongCandidate): Pair<Double?, String> {
        if (c.title.isEmpty() || q.clean.isEmpty()) return null to "empty_input"

        var titleWords = SongText.tokens(SongText.stripBrackets(c.title))
        if (titleWords.isEmpty()) titleWords = SongText.tokens(c.title)
        if (titleWords.isEmpty()) return null to "no_candidate_title_tokens"

        for (w in titleWords) {
            if (!SongText.containsToken(q.raw, w)) return null to "missing_title_word:$w"
        }

        val explained = SongText.tokens("${c.title} ${c.artist}")
        if (explained.isEmpty()) return null to "empty_explained"

        var hit = 0
        for (w in q.clean) {
            if (SongText.containsToken(explained, w)) hit++
        }
        val coverage = hit.toDouble() / q.clean.size.toDouble()
        val covPct = (coverage * 100.0).toInt()
        if (coverage < 0.7) return null to "low_coverage:${covPct}%"

        val artistKnown = q.artist.isNotEmpty()
        var artistOk = false
        if (artistKnown) {
            for (set in SongText.artistSets(c.artist, c.title)) {
                var all = true
                for (w in set) {
                    if (!SongText.containsToken(q.raw, w)) {
                        all = false
                        break
                    }
                }
                if (all) {
                    artistOk = true
                    break
                }
            }
            if (!artistOk) return null to "artist_mismatch(expected='${q.artist}',got='${c.artist}')"
        }

        var score = 50.0 + 30.0 * coverage
        if (artistOk) score += 15.0
        if (TextMatch.norm(c.title) == TextMatch.norm(q.title)) score += 10.0

        if (q.seconds > 0.0 && c.seconds > 0.0) {
            val d = abs(c.seconds - q.seconds)
            score += when {
                d <= 3.0 -> 10.0
                d <= 8.0 -> 5.0
                d <= 15.0 -> 0.0
                d <= 30.0 -> -10.0
                else -> -25.0
            }
            if (!artistKnown && d > 10.0) return null to "duration_gap_no_artist:${d.toInt()}s"
        } else if (!artistKnown && c.rank > 0) {
            return null to "rank_gt0_no_artist"
        }

        if (!q.junkWanted && SongText.JUNK.containsMatchIn("${c.title} ${c.album}")) {
            score -= 50.0
        }
        score -= c.rank * 0.5
        val roundedScore = (score * 10.0).toInt() / 10.0
        return if (score >= ACCEPT) {
            score to "accepted:$roundedScore"
        } else {
            null to "low_score:$roundedScore"
        }
    }
}
