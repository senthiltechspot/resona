package app.resona.core.player

import android.app.PendingIntent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.cast.CastPlayer
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import app.resona.core.player.audio.AudioFadeController
import app.resona.core.player.audio.NoPlaybackTuning
import app.resona.core.player.audio.PlaybackTuning
import app.resona.core.player.audio.PlaybackTuningOwner
import app.resona.core.player.audio.ReplayGain
import app.resona.core.player.audio.ResonaAudioEffects
import app.resona.core.player.audio.SleepTimerController
import app.resona.core.player.download.PrefetchMode
import app.resona.core.player.download.PrefetchPolicy
import app.resona.core.player.download.ResonaDownloads
import app.resona.core.player.download.TrackPrefetcher
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionError
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class ResonaPlaybackService : MediaLibraryService() {
    private var session: MediaLibrarySession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val catalog: MediaCatalog get() = (application as MediaCatalogOwner).mediaCatalog
    private val tuning: PlaybackTuning
        get() = (application as? PlaybackTuningOwner)?.playbackTuning ?: NoPlaybackTuning

    private var exo: ExoPlayer? = null
    private val effects = ResonaAudioEffects()
    private var fade: AudioFadeController? = null
    private var timer: SleepTimerController? = null
    private var prefetcher: TrackPrefetcher? = null
    private var keeper: PlaybackKeeper? = null
    private val connectivity: ConnectivityManager? get() = getSystemService(ConnectivityManager::class.java)
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    /** How aggressively to buffer upcoming tracks right now, from settings + the live network. */
    private fun prefetchMode(): PrefetchMode {
        val caps = connectivity?.let { cm -> cm.activeNetwork?.let(cm::getNetworkCapabilities) }
        val validated = caps != null &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        val unmetered = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true
        return PrefetchPolicy.mode(
            preloadEnabled = tuning.preloadUpcoming,
            offlineMode = tuning.offlineMode,
            wifiOnly = tuning.transfersWifiOnly,
            hasValidatedInternet = validated,
            isUnmetered = unmetered,
        )
    }

    private fun applyPreloadConfig() {
        val player = exo ?: return
        player.preloadConfiguration = if (prefetchMode().isActive) {
            ExoPlayer.PreloadConfiguration(30_000_000L)
        } else {
            ExoPlayer.PreloadConfiguration.DEFAULT
        }
    }

    override fun onCreate() {
        super.onCreate()
        ResonaDownloads.playbackCacheMaxBytes = tuning.playbackCacheMaxMb.coerceAtLeast(64).toLong() * 1024 * 1024
        val localPlayer = ExoPlayer.Builder(this)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(ResonaDownloads.dataSourceFactory(this))
                    .setLoadErrorHandlingPolicy(PlaybackKeeper.loadErrorPolicy()),
            )
            // Start after a second of music, but keep up to three minutes ahead, so a tunnel or a
            // weak spot on mobile data passes unheard. After running dry, wait for a little more.
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(60_000, 180_000, 1_000, 4_000)
                    .build(),
            )
            // Keeps the CPU and Wi-Fi awake while streaming with the screen off.
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .build()
        exo = localPlayer
        livePlayer = localPlayer
        localPlayer.playbackParameters = PlaybackParameters(tuning.playbackSpeed.coerceIn(0.25f, 3f))
        applyPreloadConfig()
        // One Player owns local/remote state and transfers queue, position, repeat and shuffle.
        // Devices without Google Play services retain normal local playback.
        val player: Player = try {
            CastPlayer.Builder(this).setLocalPlayer(localPlayer)
                .setRemotePlayer(androidx.media3.cast.RemoteCastPlayer.Builder(this)
                    .setMediaItemConverter(ResonaCastConverter()).build()).build()
        } catch (_: Throwable) {
            localPlayer
        }

        val sleepTimer = SleepTimerController(scope, onExpire = { player.pause() })
        val fadeController = AudioFadeController(player, scope, fadeSeconds = { tuning.audioFadeSeconds })
        timer = sleepTimer
        fade = fadeController
        fadeController.start()

        localPlayer.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                effects.attach(audioSessionId)
                effects.apply(tuning.equalizerConfig())
            }

            override fun onTracksChanged(tracks: Tracks) {
                if (!tuning.normalizeVolume) {
                    effects.setLoudnessGainMb(0)
                    return
                }
                val gainDb = tracks.groups.asSequence()
                    .flatMap { group -> (0 until group.length).asSequence().map { group.getTrackFormat(it) } }
                    .mapNotNull { it.metadata }
                    .firstNotNullOfOrNull { ReplayGain.trackGainDb(it) }
                effects.setLoudnessGainMb(gainDb?.let { ReplayGain.millibels(it) } ?: 0)
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                sleepTimer.onTrackEnded()
                applyPreloadConfig()
            }
        })

        keeper = PlaybackKeeper(
            context = this,
            player = localPlayer,
            scope = scope,
            fallback = (application as? StreamFallbackOwner)?.streamFallback,
            isOnline = { connectivity?.activeNetwork != null },
        ).also(localPlayer::addListener)

        prefetcher = TrackPrefetcher(
            player = localPlayer,
            cacheFactory = ResonaDownloads.playbackCacheFactory(this),
            cache = ResonaDownloads.playbackCache(this),
            scope = scope,
            mode = ::prefetchMode,
        ).also { it.start() }

        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
            // Callbacks arrive on the ConnectivityThread; the player must be touched on main.
            networkCallback = object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    scope.launch { applyPreloadConfig() }
                }

                override fun onAvailable(network: Network) {
                    scope.launch { keeper?.onOnline() }
                }

                override fun onLost(network: Network) {
                    scope.launch { applyPreloadConfig() }
                }
            }.also { runCatching { connectivity?.registerDefaultNetworkCallback(it) } }
        }

        Companion.audioEffects = effects
        Companion.sleepTimer = sleepTimer
        Companion.fadeController = fadeController

        val builder = MediaLibrarySession.Builder(this, player, LibraryCallback())
        packageManager.getLaunchIntentForPackage(packageName)?.let { intent ->
            builder.setSessionActivity(PendingIntent.getActivity(this, 0, intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        }
        session = builder.build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    private fun <T> future(block: suspend () -> T): ListenableFuture<T> {
        val result = SettableFuture.create<T>()
        val job = scope.launch {
            try {
                result.set(block())
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                result.cancel(false)
                throw cancelled
            } catch (_: Exception) {
                // Never propagate provider URLs or exception messages to external controllers.
                result.setException(IllegalStateException("Media unavailable"))
            }
        }
        result.addListener({ if (result.isCancelled) job.cancel() }, java.util.concurrent.Executor { it.run() })
        return result
    }

    private inner class LibraryCallback : MediaLibrarySession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            if (controller.packageName != packageName && !controller.isTrusted) return MediaSession.ConnectionResult.reject()
            return super.onConnect(session, controller)
        }

        override fun onGetLibraryRoot(session: MediaLibrarySession, browser: MediaSession.ControllerInfo,
            params: LibraryParams?): ListenableFuture<LibraryResult<MediaItem>> = future {
            LibraryResult.ofItem(MediaItem.Builder().setMediaId("root").setMediaMetadata(
                MediaMetadata.Builder().setTitle("Resona").setIsBrowsable(true).setIsPlayable(false).build()).build(), params)
        }

        override fun onGetChildren(session: MediaLibrarySession, browser: MediaSession.ControllerInfo,
            parentId: String, page: Int, pageSize: Int, params: LibraryParams?): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = future {
            val items = withContext(Dispatchers.IO) { catalog.children(parentId, page, pageSize) }
            LibraryResult.ofItemList(items, params)
        }

        override fun onSearch(session: MediaLibrarySession, browser: MediaSession.ControllerInfo,
            query: String, params: LibraryParams?): ListenableFuture<LibraryResult<Void>> = future {
            val count = withContext(Dispatchers.IO) { catalog.search(query).size }
            session.notifySearchResultChanged(browser, query, count, params)
            LibraryResult.ofVoid(params)
        }

        override fun onGetSearchResult(session: MediaLibrarySession, browser: MediaSession.ControllerInfo,
            query: String, page: Int, pageSize: Int, params: LibraryParams?): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = future {
            val items = withContext(Dispatchers.IO) { catalog.search(query) }
            val start = (page.toLong() * pageSize).coerceIn(0, items.size.toLong()).toInt()
            LibraryResult.ofItemList(items.drop(start).take(pageSize.coerceAtLeast(0)), params)
        }

        override fun onGetItem(session: MediaLibrarySession, browser: MediaSession.ControllerInfo,
            mediaId: String): ListenableFuture<LibraryResult<MediaItem>> = future {
            val item = withContext(Dispatchers.IO) { catalog.item(mediaId) }
            if (item == null) LibraryResult.ofError(SessionError.ERROR_BAD_VALUE) else LibraryResult.ofItem(item, null)
        }

        override fun onAddMediaItems(session: MediaSession, controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>): ListenableFuture<List<MediaItem>> = future {
            if (controller.packageName == packageName && mediaItems.all { it.localConfiguration != null }) {
                mediaItems
            } else {
                // Resolve only library IDs. Never play an arbitrary URI supplied by another app.
                withContext(Dispatchers.IO) {
                    val ids = mediaItems.flatMap { item ->
                        val query = item.requestMetadata.searchQuery
                        if (query != null) catalog.search(query).map { it.mediaId } else listOf(item.mediaId)
                    }
                    catalog.resolve(ids)
                }
            }
        }
    }

    override fun onDestroy() {
        networkCallback?.let { cb -> runCatching { connectivity?.unregisterNetworkCallback(cb) } }
        networkCallback = null
        prefetcher?.stop()
        prefetcher = null
        keeper = null
        scope.cancel()
        fade?.stop()
        timer?.cancel()
        effects.release()
        Companion.audioEffects = null
        Companion.sleepTimer = null
        Companion.fadeController = null
        exo = null
        livePlayer = null
        session?.run { player.release(); release() }
        session = null
        super.onDestroy()
    }

    /**
     * Same-process handles for the audio pipeline. Non-null only while a session exists — which is
     * also the only time the tuning UI (reached from Now Playing) is meaningful.
     */
    companion object {
        private var livePlayer: Player? = null

        /** Music is playing (or about to). Main thread only, like the player. */
        val isPlaying: Boolean get() = livePlayer?.let { it.playWhenReady && it.mediaItemCount > 0 && it.playbackState != Player.STATE_ENDED } == true

        @Volatile var audioEffects: ResonaAudioEffects? = null
            private set

        @Volatile var sleepTimer: SleepTimerController? = null
            private set

        @Volatile var fadeController: AudioFadeController? = null
            private set

        /** Push a freshly edited config to the live effects (called from the equalizer screen). */
        fun applyEqualizer(config: app.resona.core.player.audio.EqualizerConfig) {
            audioEffects?.apply(config)
        }
    }
}
