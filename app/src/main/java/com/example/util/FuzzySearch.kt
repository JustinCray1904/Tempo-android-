package com.example.util

import com.example.data.matching.TextMatch
import kotlin.math.abs
import kotlin.math.min

/**
 * High-speed, multi-script, typo-tolerant fuzzy search scorer.
 *
 * Rules:
 * - Preserves non-Latin Unicode combining marks (`\p{M}`, so `दिन` != `दान`) while
 *   folding Latin diacritics (`Beyoncé` == `beyonce`).
 * - Exact and prefix matches always outrank substring, multi-token typo, and single-token typo matches.
 * - Typo budget per word: 1–3 chars -> 0 typos, 4–7 chars -> 1 typo, 8+ chars -> 2 typos.
 * - Uses Optimal String Alignment (Damerau-Levenshtein) so adjacent swapped letters count as 1 edit.
 * - Zero per-call Regex compilation and O(1) length-difference rejection for multi-thousand-song speed.
 */
object FuzzySearch {

    private val WORD_SPLIT_REGEX = Regex("[\\s_\\-./|,;:()\\[\\]{}\"!?]+")
    private val WHITESPACE_REGEX = Regex("\\s+")

    internal fun maxTyposForLength(len: Int): Int = when {
        len <= 3 -> 0
        len <= 7 -> 1
        else -> 2
    }

    internal fun normalize(input: String): String {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return ""
        var allAscii = true
        for (i in 0 until trimmed.length) {
            if (trimmed[i].code >= 128) {
                allAscii = false
                break
            }
        }
        return if (allAscii) {
            trimmed.lowercase()
        } else {
            TextMatch.foldLatinDiacriticsKeepScriptMarks(trimmed).lowercase()
        }
    }

    /**
     * Calibrated fuzzy match score between a user search query and candidate text.
     * Returns a score > 0 on match (higher = better), or 0 on non-match.
     */
    fun score(query: String, candidate: String): Int {
        val q = normalize(query)
        val c = normalize(candidate)
        if (q.isEmpty()) return 100
        if (c.isEmpty()) return 0

        // 1. Exact match
        if (c == q) return 10_000

        // 2. Full candidate starts with query
        if (c.startsWith(q)) return 8_000

        // Split candidate into words once
        val candidateWords = c.split(WORD_SPLIT_REGEX).filter { it.isNotEmpty() }

        // 3. Word boundary starts with query
        if (candidateWords.any { it.startsWith(q) }) return 6_500

        // 4. Substring contains
        if (c.contains(q)) return 5_500

        val queryTokens = q.split(WHITESPACE_REGEX).filter { it.isNotEmpty() }
        if (queryTokens.isEmpty() || candidateWords.isEmpty()) return 0

        // 5. Multi-token match: every query word must match some candidate word
        if (queryTokens.size > 1) {
            var totalWordScore = 0
            for (token in queryTokens) {
                val maxDist = maxTyposForLength(token.length)
                var bestTokenScore = 0
                for (word in candidateWords) {
                    val s = when {
                        word == token -> 400
                        word.startsWith(token) -> 320
                        word.contains(token) -> 220
                        maxDist > 0 && abs(word.length - token.length) <= maxDist -> {
                            val dist = damerauLevenshteinBounded(token, word, maxDist)
                            if (dist <= maxDist) 150 - dist * 40 else 0
                        }
                        else -> 0
                    }
                    if (s > bestTokenScore) {
                        bestTokenScore = s
                        if (s == 400) break
                    }
                }
                if (bestTokenScore == 0) {
                    return 0
                }
                totalWordScore += bestTokenScore
            }
            return 3_000 + (totalWordScore / queryTokens.size)
        }

        // 6. Single-token typo tolerance (1-3 -> 0 typos, 4-7 -> 1 typo, 8+ -> 2 typos)
        val qt = queryTokens[0]
        val maxAllowedDist = maxTyposForLength(qt.length)
        if (maxAllowedDist > 0) {
            var bestDist = maxAllowedDist + 1
            for (word in candidateWords) {
                if (abs(word.length - qt.length) > maxAllowedDist) continue
                val dist = damerauLevenshteinBounded(qt, word, maxAllowedDist)
                if (dist < bestDist) {
                    bestDist = dist
                    if (bestDist == 1) break
                }
            }
            if (bestDist <= maxAllowedDist) {
                return 1_500 - bestDist * 300
            }
        }

        // 7. Acronym match (e.g. "mj" matches "Michael Jackson")
        if (qt.length in 2..4 && candidateWords.size >= qt.length) {
            val acronym = buildString(candidateWords.size) {
                for (w in candidateWords) {
                    val ch = w.firstOrNull()
                    if (ch != null) append(ch)
                }
            }
            if (acronym.startsWith(qt)) return 500
        }

        return 0
    }

    fun isMatch(query: String, candidate: String): Boolean = score(query, candidate) > 0

    /**
     * Optimal String Alignment (restricted Damerau-Levenshtein) distance with early exit
     * when the distance exceeds [maxDist]. Adjacent transpositions cost 1 edit.
     */
    internal fun damerauLevenshteinBounded(a: String, b: String, maxDist: Int): Int {
        val lenA = a.length
        val lenB = b.length
        if (abs(lenA - lenB) > maxDist) return maxDist + 1
        if (a == b) return 0
        if (lenA == 0) return lenB
        if (lenB == 0) return lenA

        var prev2 = IntArray(lenB + 1)
        var prev1 = IntArray(lenB + 1) { it }
        var curr = IntArray(lenB + 1)

        for (i in 1..lenA) {
            curr[0] = i
            var rowMin = curr[0]
            val chA = a[i - 1]
            for (j in 1..lenB) {
                val chB = b[j - 1]
                val cost = if (chA == chB) 0 else 1
                var d = min(
                    prev1[j - 1] + cost,
                    min(prev1[j] + 1, curr[j - 1] + 1)
                )
                if (i > 1 && j > 1 && chA == b[j - 2] && a[i - 2] == chB) {
                    d = min(d, prev2[j - 2] + 1)
                }
                curr[j] = d
                if (d < rowMin) rowMin = d
            }
            if (rowMin > maxDist) return maxDist + 1
            val tmp = prev2
            prev2 = prev1
            prev1 = curr
            curr = tmp
        }
        return prev1[lenB]
    }
}
