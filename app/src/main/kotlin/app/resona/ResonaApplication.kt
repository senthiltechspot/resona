package app.resona

import android.app.Application
import android.os.StrictMode
import app.resona.core.provider.net.applyHttpOptions

/**
 * In debug builds, StrictMode flags main-thread disk/network work and leaked Closeable/SQLite
 * handles (PERF-7) with a log penalty — never crashing, so it stays out of the way during use.
 */
class ResonaApplication :
    Application(),
    coil.ImageLoaderFactory,
    app.resona.core.player.MediaCatalogOwner,
    app.resona.core.player.audio.PlaybackTuningOwner,
    app.resona.core.player.download.StreamDataSourceFactoryOwner,
    app.resona.core.player.StreamFallbackOwner {
    override val mediaCatalog: app.resona.core.player.MediaCatalog by lazy {
        app.resona.playback.AppMediaCatalog(this, dependencies)
    }
    override val playbackTuning: app.resona.core.player.audio.PlaybackTuning get() = dependencies.appSettings
    val dependencies: DefaultResonaDependencies by lazy { DefaultResonaDependencies(this) }
    private val lanHttp by lazy { app.resona.net.LanHttp(this) }
    override val streamHttpDataSourceFactory: androidx.media3.datasource.DataSource.Factory by lazy {
        app.resona.playback.OkHttpStreamDataSource.Factory(lanHttp, dependencies.accountManager)
    }


    /**
     * Artwork is fetched from the user's own server over and over as lists scroll, so it needs a
     * real cache. `respectCacheHeaders(false)` matters most: cover art is served with no-cache
     * headers, which would otherwise defeat the disk cache entirely and re-download every image
     * each time a row scrolls back into view.
     */
    private val defaultImageHttp by lazy { okhttp3.OkHttpClient() }
    private val imageTokens by lazy { app.resona.server.MediaTokenInterceptor { dependencies.accountManager.serverClient() } }
    @Volatile private var cachedImageClient: Pair<String, okhttp3.OkHttpClient>? = null

    override fun newImageLoader(): coil.ImageLoader = coil.ImageLoader.Builder(this)
        .callFactory { request ->
            val host = request.url.host
            val account = dependencies.accountManager.current()
            val accountHost = account?.baseUrl?.substringAfter("://", "")?.substringBefore('/')?.substringBefore(':')
            val sameAccountHost = accountHost != null && accountHost.equals(host, ignoreCase = true)
            val base = lanHttp.forHost(host) ?: defaultImageHttp
            val client = if (sameAccountHost && account != null) {
                val insecure = account.extras["insecureTls"] == "true"
                val headersRaw = account.extras["headers"].orEmpty()
                val cacheKey = "$host|$insecure|$headersRaw|${base.hashCode()}"
                val cached = cachedImageClient
                if (cached != null && cached.first == cacheKey) {
                    cached.second
                } else {
                    val options = app.resona.core.provider.net.HttpOptions(
                        host = host,
                        allowInsecureTls = insecure,
                        extraHeaders = app.resona.core.provider.net.HttpOptions.parseHeaders(headersRaw),
                    )
                    val built = base.newBuilder().addInterceptor(imageTokens).applyHttpOptions(options).build()
                    cachedImageClient = cacheKey to built
                    built
                }
            } else {
                base
            }
            client.newCall(request)
        }
        .memoryCache {
            coil.memory.MemoryCache.Builder(this)
                .maxSizePercent(0.25)
                .build()
        }
        .diskCache {
            coil.disk.DiskCache.Builder()
                .directory(cacheDir.resolve("artwork"))
                .maxSizeBytes(256L * 1024 * 1024)
                .build()
        }
        .components {
            add(coil.intercept.Interceptor { chain ->
                val key = app.resona.artwork.artworkCacheKey(chain.request.data.toString())
                val request = if (key == null) chain.request else chain.request.newBuilder()
                    .memoryCacheKey(key).diskCacheKey(key).build()
                chain.proceed(request)
            })
        }
        .respectCacheHeaders(false)
        .crossfade(true)
        .build()

    override val streamFallback = object : app.resona.core.player.StreamFallback {
        override fun onStalled() = app.resona.playback.StreamChoice.onStalled()
        override val preferLight get() = app.resona.playback.StreamChoice.lowBandwidth
        override suspend fun lighter(item: androidx.media3.common.MediaItem) =
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { app.resona.playback.StreamChoice.restreamed(item, dependencies.activeProvider()) }.getOrNull()
            }
    }

    /** Android's Data Saver is on for this app, or the mobile link is estimated below ~600 kbit/s. */
    private fun linkIsSlow(): Boolean = runCatching {
        val cm = getSystemService(android.net.ConnectivityManager::class.java) ?: return false
        if (!cm.isActiveNetworkMetered) return false
        if (android.os.Build.VERSION.SDK_INT >= 24 &&
            cm.restrictBackgroundStatus == android.net.ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
        ) return true
        cm.getNetworkCapabilities(cm.activeNetwork)?.linkDownstreamBandwidthKbps in 1..600
    }.getOrDefault(false)

    override fun onCreate() {
        super.onCreate()
        app.resona.playback.StreamChoice.load(dependencies.appSettings, slowLink = ::linkIsSlow)

        // Open Room and touch the Keystore off the main thread now, so the Activity's first
        // suspend point finds them hot instead of paying ~300–500 ms of cold init on screen.
        Thread {
            runCatching {
                dependencies.database.openHelper.readableDatabase
                dependencies.accountManager.current()
            }
        }.apply { priority = Thread.NORM_PRIORITY - 1; start() }

        if (BuildConfig.DEBUG) {
            StrictMode.setThreadPolicy(
                StrictMode.ThreadPolicy.Builder().detectAll().penaltyLog().build(),
            )
            StrictMode.setVmPolicy(
                StrictMode.VmPolicy.Builder()
                    .detectLeakedClosableObjects()
                    .detectLeakedSqlLiteObjects()
                    .penaltyLog()
                    .build(),
            )
        }
    }
}
