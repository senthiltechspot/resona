package app.resona.core.player.download

/** Why an item is present in the shared cache. Kept items are never eviction candidates. */
enum class CacheRetentionReason {
    EXPLICIT_DOWNLOAD,
    MANAGED_OFFLINE,
    PLAYBACK_CACHE,
}

data class CacheCandidate(
    val cacheKey: String,
    val bytes: Long,
    val lastAccessedEpochMs: Long,
    val reason: CacheRetentionReason,
)

/**
 * Selects disposable playback entries in least-recently-used order until the cache fits.
 * Explicit and managed offline content is protected, even under storage pressure.
 */
object CacheRetentionPolicy {
    fun evictionCandidates(entries: List<CacheCandidate>, maxBytes: Long): List<CacheCandidate> {
        require(maxBytes >= 0) { "maxBytes must be non-negative" }
        val disposable = entries
            .filter { it.reason == CacheRetentionReason.PLAYBACK_CACHE }
            .sortedWith(compareBy<CacheCandidate> { it.lastAccessedEpochMs }.thenBy { it.cacheKey })
        var protectedBytes = entries
            .filter { it.reason != CacheRetentionReason.PLAYBACK_CACHE }
            .sumOf { it.bytes.coerceAtLeast(0) }
        val selected = mutableListOf<CacheCandidate>()
        for (entry in disposable) {
            if (protectedBytes + disposable.sumOf { it.bytes.coerceAtLeast(0) } - selected.sumOf { it.bytes.coerceAtLeast(0) } <= maxBytes) break
            selected += entry
        }
        return selected
    }
}
