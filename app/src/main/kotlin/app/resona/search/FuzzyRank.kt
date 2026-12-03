package app.resona.search

import kotlin.math.abs

/**
 * A lightweight fuzzy match for the local library filter. Returns a score (higher is better) or 0
 * when the query does not plausibly match [candidate]. Not a search engine — just enough that a
 * dropped letter or a word out of order still finds the track while a live server search runs.
 */
fun fuzzyScore(query: String, candidate: String): Int {
    val q = query.trim().lowercase()
    val c = candidate.trim().lowercase()
    if (q.isEmpty() || c.isEmpty()) return 0
    if (c == q) return 1000
    if (c.startsWith(q)) return 800
    if (c.contains(q)) return 600

    val qTokens = q.split(WHITESPACE).filter { it.isNotEmpty() }
    val cTokens = c.split(WHITESPACE).filter { it.isNotEmpty() }
    if (qTokens.isNotEmpty() && qTokens.all { qt -> cTokens.any { it.startsWith(qt) || it.contains(qt) } }) {
        return 500 - (c.length - q.length).coerceAtLeast(0)
    }

    if (isSubsequence(q, c)) return 300 - (c.length - q.length).coerceAtLeast(0)

    val best = (cTokens + c).minOf { boundedLevenshtein(q, it, MAX_EDITS + 1) }
    if (best <= MAX_EDITS) return 200 - best * 40

    return 0
}

/** True when any of [fields] fuzzily matches [query]. */
fun fuzzyMatches(query: String, vararg fields: String?): Boolean =
    fields.any { it != null && fuzzyScore(query, it) > 0 }

private val WHITESPACE = Regex("\\s+")
private const val MAX_EDITS = 2

private fun isSubsequence(needle: String, haystack: String): Boolean {
    var i = 0
    for (ch in haystack) if (i < needle.length && needle[i] == ch) i++
    return i == needle.length
}

/** Levenshtein distance, capped: returns [limit] as soon as every cell in a row exceeds it. */
private fun boundedLevenshtein(a: String, b: String, limit: Int): Int {
    if (abs(a.length - b.length) > limit) return limit
    var prev = IntArray(b.length + 1) { it }
    var curr = IntArray(b.length + 1)
    for (i in 1..a.length) {
        curr[0] = i
        var rowMin = curr[0]
        for (j in 1..b.length) {
            val cost = if (a[i - 1] == b[j - 1]) 0 else 1
            curr[j] = minOf(prev[j] + 1, curr[j - 1] + 1, prev[j - 1] + cost)
            if (curr[j] < rowMin) rowMin = curr[j]
        }
        if (rowMin > limit) return limit
        val tmp = prev; prev = curr; curr = tmp
    }
    return prev[b.length]
}
