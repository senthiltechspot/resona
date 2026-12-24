package app.resona.core.player.download

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import java.io.File
import java.util.concurrent.Executors

/** Implemented on [android.app.Application] so playback & downloads honor LanHttp, TLS opt-ins, and Basic userinfo. */
interface StreamDataSourceFactoryOwner {
    val streamHttpDataSourceFactory: DataSource.Factory
}

/**
 * The single durable owner of downloaded audio (ADR-002 / SEN-71).
 *
 * One process-wide [SimpleCache] with a [NoOpCacheEvictor] — an explicitly kept download is never
 * evicted to make room — plus the [DownloadManager] that writes it. Playback reads through
 * [dataSourceFactory] over the same cache, which is what makes an offline track play with no
 * network upstream.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
object ResonaDownloads {
    private const val CACHE_DIR = "resona-downloads"
    private const val PLAYBACK_CACHE_DIR = "resona-playback"
    private const val MAX_PARALLEL = 2

    @Volatile private var cacheRef: SimpleCache? = null
    @Volatile private var playbackCacheRef: SimpleCache? = null
    @Volatile private var managerRef: DownloadManager? = null

    private fun httpDataSourceFactory(context: Context): DataSource.Factory =
        (context.applicationContext as? StreamDataSourceFactoryOwner)?.streamHttpDataSourceFactory
            ?: DefaultHttpDataSource.Factory()

    /**
     * Hard cap for the evictable playback / preload cache. Set once by the playback service from
     * user settings before the cache is first opened; a later change needs an app restart.
     */
    @Volatile var playbackCacheMaxBytes: Long = 1_024L * 1024 * 1024

    /** Stable identity for downloaded bytes; see ADR-002. Never the URL: it carries credentials. */
    fun cacheKey(accountId: String, remoteId: String, revision: String? = null): String =
        listOf(accountId, remoteId, revision.orEmpty()).joinToString("|")

    /** The kept-forever cache: explicit downloads and managed offline collections. Never evicted. */
    @Synchronized
    fun cache(context: Context): SimpleCache = cacheRef ?: SimpleCache(
        File(context.applicationContext.filesDir, CACHE_DIR),
        NoOpCacheEvictor(),
        StandaloneDatabaseProvider(context.applicationContext),
    ).also { cacheRef = it }

    /**
     * The evictable cache: bytes streamed during playback and buffered ahead for upcoming tracks.
     * LRU-evicted to [playbackCacheMaxBytes]; nothing here is durable.
     */
    @Synchronized
    fun playbackCache(context: Context): SimpleCache = playbackCacheRef ?: SimpleCache(
        File(context.applicationContext.filesDir, PLAYBACK_CACHE_DIR),
        LeastRecentlyUsedCacheEvictor(playbackCacheMaxBytes.coerceAtLeast(64L * 1024 * 1024)),
        StandaloneDatabaseProvider(context.applicationContext),
    ).also { playbackCacheRef = it }

    /** Whether every byte under [key] is on this device (downloaded, or cached while playing). */
    fun isComplete(context: Context, key: String): Boolean = listOf(cache(context), playbackCache(context)).any { cache ->
        val length = androidx.media3.datasource.cache.ContentMetadata.getContentLength(cache.getContentMetadata(key))
        length > 0 && cache.isCached(key, 0, length)
    }

    @Synchronized
    fun manager(context: Context): DownloadManager {
        managerRef?.let { return it }
        val app = context.applicationContext
        return DownloadManager(
            app,
            StandaloneDatabaseProvider(app),
            cache(app),
            httpDataSourceFactory(app),
            Executors.newFixedThreadPool(MAX_PARALLEL),
        ).apply {
            maxParallelDownloads = MAX_PARALLEL
            managerRef = this
        }
    }

    /**
     * Read chain for playback: kept downloads first, then the evictable playback cache, then the
     * network (which fills the playback cache). The outer layer is read-only so streamed bytes never
     * land in the never-evicted download cache. [CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR] lets a
     * cache miss degrade to a network read rather than failing the item.
     */
    fun dataSourceFactory(context: Context, allowNetwork: Boolean = true): DataSource.Factory {
        // DefaultDataSource handles content:// and file:// (local-folder provider) as well as http(s).
        val network = if (allowNetwork) {
            androidx.media3.datasource.DefaultDataSource.Factory(context, httpDataSourceFactory(context))
        } else {
            null
        }
        val playbackLayer = CacheDataSource.Factory()
            .setCache(playbackCache(context))
            .setUpstreamDataSourceFactory(network)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        return CacheDataSource.Factory()
            .setCache(cache(context))
            .setUpstreamDataSourceFactory(playbackLayer)
            .setCacheWriteDataSinkFactory(null) // read-only: don't grow the kept-downloads cache
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    /** A cache read/write factory over the evictable playback cache only — used by the prefetcher. */
    fun playbackCacheFactory(context: Context): CacheDataSource.Factory =
        CacheDataSource.Factory()
            .setCache(playbackCache(context))
            .setUpstreamDataSourceFactory(
                androidx.media3.datasource.DefaultDataSource.Factory(context, httpDataSourceFactory(context)),
            )
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

    /** Queue one track. [url] may rotate between calls; [cacheKey] is what identifies the bytes. */
    fun enqueue(context: Context, id: String, url: String, cacheKey: String) {
        val request = DownloadRequest.Builder(id, android.net.Uri.parse(url))
            .setCustomCacheKey(cacheKey)
            .setMimeType(MediaItem.fromUri(url).localConfiguration?.mimeType)
            .build()
        DownloadService.sendAddDownload(context, ResonaDownloadService::class.java, request, false)
    }

    fun remove(context: Context, id: String) {
        DownloadService.sendRemoveDownload(context, ResonaDownloadService::class.java, id, false)
    }

    /**
     * Removes every managed download and cache resource held by this app.
     *
     * This is only for the user-confirmed "erase all local data" flow. Clearing Room alone
     * would leave Media3's download index and offline audio bytes on the device.
     */
    fun eraseAll(context: Context) {
        val app = context.applicationContext
        manager(app).apply {
            pauseDownloads()
            removeAllDownloads()
        }
        listOf(cache(app), playbackCache(app)).forEach { cache ->
            cache.keys.toList().forEach(cache::removeResource)
        }
    }

    /** Snapshot of what the index currently holds — the authority the mirror is projected from. */
    fun current(context: Context): List<Download> {
        val cursor = manager(context).downloadIndex.getDownloads()
        return buildList {
            cursor.use { while (it.moveToNext()) add(it.download) }
        }
    }
}
