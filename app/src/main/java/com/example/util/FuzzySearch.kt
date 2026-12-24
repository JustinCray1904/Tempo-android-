package com.example.util

import kotlin.math.min

object FuzzySearch {

    /**
     * Calibrated fuzzy match score between a user search query and candidate text.
     * Returns a score >= 0. A score of 0 means NO match (filter out).
     */
    fun score(query: String, candidate: String): Int {
        val q = query.trim().lowercase()
        val c = candidate.trim().lowercase()
        if (q.isEmpty()) return 100
        if (c.isEmpty()) return 0

        // 1. Exact match
        if (c == q) return 1000

        // 2. Starts with query (highest priority for fast search typing)
        if (c.startsWith(q)) return 800

        // 3. Word boundary starts with query
        val candidateWords = c.split(Regex("[\\s_\\-\\./|]+")).filter { it.isNotBlank() }
        if (candidateWords.any { it.startsWith(q) }) return 600

        // 4. Substring contains
        if (c.contains(q)) return 500

        // 5. Multi-token match: all query tokens must match some word (prefix or typo)
        val queryTokens = q.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (queryTokens.size > 1) {
            var allMatch = true
            var tokenScore = 0
            for (token in queryTokens) {
                val matchedWord = candidateWords.any { word ->
                    word.startsWith(token) || word.contains(token) ||
                        (token.length >= 4 && levenshteinDistance(token, word.take(token.length)) <= 1)
                }
                if (!matchedWord) {
                    allMatch = false
                    break
                }
                tokenScore += 100
            }
            if (allMatch) return 400 + tokenScore
        }

        // 6. Single token typo tolerance (Levenshtein distance <= 1 for length >= 4, <= 2 for length >= 7)
        if (queryTokens.size == 1 && q.length >= 4) {
            val maxAllowedDist = if (q.length >= 7) 2 else 1
            for (word in candidateWords) {
                val compareLen = min(word.length, q.length + 1)
                val prefixWord = word.take(compareLen)
                val dist = levenshteinDistance(q, prefixWord)
                if (dist <= maxAllowedDist) {
                    return 300 - dist * 50
                }
            }
        }

        // 7. Acronym match (e.g. "mj" matches "Michael Jackson")
        if (q.length in 2..4 && candidateWords.size >= q.length) {
            val acronym = candidateWords.mapNotNull { it.firstOrNull() }.joinToString("").lowercase()
            if (acronym.startsWith(q)) return 250
        }

        return 0
    }

    fun isMatch(query: String, candidate: String): Boolean {
        return score(query, candidate) > 0
    }

    private fun levenshteinDistance(s1: String, s2: String): Int {
        val dp = IntArray(s2.length + 1) { it }
        for (i in 1..s1.length) {
            var prev = dp[0]
            dp[0] = i
            for (j in 1..s2.length) {
                val temp = dp[j]
                dp[j] = if (s1[i - 1] == s2[j - 1]) {
                    prev
                } else {
                    min(prev + 1, min(dp[j] + 1, dp[j - 1] + 1))
                }
                prev = temp
            }
        }
        return dp[s2.length]
    }
}
