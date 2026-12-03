package app.resona.core.player.download

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Buffers the next few tracks in the queue into the evictable playback cache while the current one
 * plays, so an advance or a skip starts with no delay. How much of each track it pulls is decided
 * live by [mode] (settings + network); it does nothing when that returns [PrefetchMode.Off].
 *
 * This is invisible: bytes go to the playback cache under each item's stable custom cache key, never
 * to the download index, so nothing shows up in Downloads or the offline filter.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class TrackPrefetcher(
    private val player: Player,
    private val cacheFactory: CacheDataSource.Factory,
    private val cache: Cache,
    private val scope: CoroutineScope,
    private val mode: () -> PrefetchMode,
) {
    private val running = LinkedHashMap<String, Running>()

    private class Running(val job: Job, val writer: CacheWriter)

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = refresh()
        override fun onTimelineChanged(timeline: Timeline, reason: Int) = refresh()
    }

    fun start() {
        player.addListener(listener)
        refresh()
    }

    fun stop() {
        player.removeListener(listener)
        running.values.forEach { it.writer.cancel(); it.job.cancel() }
        running.clear()
    }

    private fun refresh() {
        val budget = mode().byteBudget
        if (!mode().isActive) {
            running.values.forEach { it.writer.cancel(); it.job.cancel() }
            running.clear()
            return
        }
        val timeline = player.currentTimeline
        if (timeline.isEmpty) return
        val targets = upcomingWindowIndices(player.currentMediaItemIndex, timeline.windowCount, PREFETCH_AHEAD)
            .mapNotNull { runCatching { player.getMediaItemAt(it) }.getOrNull() }
            .filter { it.isPrefetchable() }
        val wantedKeys = targets.mapNotNull { it.localConfiguration?.customCacheKey }.toSet()

        // Cancel writers for tracks that are no longer upcoming.
        running.keys.filterNot { it in wantedKeys }.forEach { key ->
            running.remove(key)?.let { it.writer.cancel(); it.job.cancel() }
        }

        targets.forEach { item ->
            val key = item.localConfiguration?.customCacheKey ?: return@forEach
            if (key in running) return@forEach
            if (isSatisfied(key, budget)) return@forEach
            enqueue(item, key, budget)
        }
    }

    private fun isSatisfied(key: String, budget: Long): Boolean {
        val probe = if (budget == C.LENGTH_UNSET.toLong()) 1L else budget
        return runCatching { cache.isCached(key, 0, probe) }.getOrDefault(false)
    }

    private fun enqueue(item: MediaItem, key: String, budget: Long) {
        val uri = item.localConfiguration?.uri ?: return
        val dataSpec = DataSpec.Builder()
            .setUri(uri)
            .setKey(key)
            .setLength(budget)
            .build()
        val writer = CacheWriter(cacheFactory.createDataSource(), dataSpec, null, null)
        // Launched on the caller's (main) dispatcher so `running` stays single-threaded; the blocking
        // fetch itself runs on IO.
        val job = scope.launch {
            withContext(Dispatchers.IO) { runCatching { writer.cache() } }
            running.remove(key)
        }
        running[key] = Running(job, writer)
    }

    private fun MediaItem.isPrefetchable(): Boolean {
        val scheme = localConfiguration?.uri?.scheme?.lowercase()
        return localConfiguration?.customCacheKey != null &&
            (scheme == "http" || scheme == "https")
    }

    companion object {
        const val PREFETCH_AHEAD = 3

        /** The windows after [currentIndex] worth buffering, clamped to the queue. */
        fun upcomingWindowIndices(currentIndex: Int, windowCount: Int, ahead: Int): List<Int> {
            if (currentIndex < 0 || windowCount <= 0) return emptyList()
            val first = currentIndex + 1
            val last = (currentIndex + ahead).coerceAtMost(windowCount - 1)
            return if (first > last) emptyList() else (first..last).toList()
        }
    }
}
