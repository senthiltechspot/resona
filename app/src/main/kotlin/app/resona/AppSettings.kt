package app.resona

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import app.resona.core.player.audio.EqualizerConfig
import app.resona.core.player.audio.PlaybackTuning
import org.json.JSONArray

/** Local, non-synced user preferences. */
class AppSettings(context: Context) : SettingsBackup.Preferences, PlaybackTuning {
    private val prefs = context.applicationContext.getSharedPreferences("resona_settings", Context.MODE_PRIVATE)

    /**
     * This install's id for per-device history and "Playing on …": random, made on first use, never
     * a hardware id, and deliberately not part of settings backups (a restore must not clone it).
     */
    val playbackDevice: app.resona.core.provider.PlaybackDevice
        get() {
            val id = prefs.getString(KEY_DEVICE_ID, null) ?: run {
                val bytes = ByteArray(16).also { java.security.SecureRandom().nextBytes(it) }
                val made = "android-" + android.util.Base64.encodeToString(bytes, android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING or android.util.Base64.NO_WRAP)
                prefs.edit().putString(KEY_DEVICE_ID, made).apply()
                made
            }
            val maker = android.os.Build.MANUFACTURER.orEmpty().replaceFirstChar { it.uppercase() }
            val model = android.os.Build.MODEL.orEmpty()
            val name = if (model.startsWith(maker, ignoreCase = true) || maker.isBlank()) model else "$maker $model"
            return app.resona.core.provider.PlaybackDevice(id, name.ifBlank { "Android" }.take(80))
        }

    override var historyEnabled: Boolean
        get() = prefs.getBoolean(KEY_HISTORY, true)
        set(value) { prefs.edit().putBoolean(KEY_HISTORY, value).apply() }

    /** Download and sync only on unmetered networks. Off by default; the user opts in. */
    override var wifiOnlyTransfers: Boolean
        get() = prefs.getBoolean(KEY_WIFI_ONLY, false)
        set(value) { prefs.edit().putBoolean(KEY_WIFI_ONLY, value).apply() }

    /** When enabled, playback never resolves a provider URL and uses completed downloads only. */
    override var offlineMode: Boolean
        get() = prefs.getBoolean(KEY_OFFLINE_MODE, false)
        set(value) { prefs.edit().putBoolean(KEY_OFFLINE_MODE, value).apply() }

    /**
     * Fetches artist photos from Deezer's public search when the server has none. This sends artist
     * names to a third party — the only outbound call the app makes to anything but the user's own
     * server — so it stays a visible, single-tap toggle in Settings, but it defaults on because a
     * wall of grey initials is the first thing most people want fixed.
     */
    var artistImagesOnline: Boolean
        get() = prefs.getBoolean(KEY_ARTIST_IMAGES, true)
        set(value) { prefs.edit().putBoolean(KEY_ARTIST_IMAGES, value).apply() }

    /**
     * When a track's own server has no lyrics, look them up on LRCLIB (open community database).
     * This sends the artist/title/album to a third party; on by default because a filled-in lyrics
     * pane is what most people expect, but it is a one-tap toggle in Settings.
     */
    var onlineLyrics: Boolean
        get() = prefs.getBoolean(KEY_ONLINE_LYRICS, true)
        set(value) { prefs.edit().putBoolean(KEY_ONLINE_LYRICS, value).apply() }

    /**
     * Stream the server's light 720p copy of a video when it has one (starts at once, about a third
     * of the data). Off streams the original file. On by default.
     */
    var lightVideoStreams: Boolean
        get() = prefs.getBoolean(KEY_LIGHT_VIDEO, true)
        set(value) { prefs.edit().putBoolean(KEY_LIGHT_VIDEO, value).apply() }

    /** How songs stream; Auto uses the server's small copies only while the connection is slow. */
    var streamQuality: app.resona.playback.StreamQuality
        get() = prefs.getString(KEY_STREAM_QUALITY, null)
            ?.let { saved -> app.resona.playback.StreamQuality.entries.firstOrNull { it.name == saved } }
            ?: app.resona.playback.StreamQuality.Auto
        set(value) { prefs.edit().putString(KEY_STREAM_QUALITY, value.name).apply() }

    /** Fetch and install new versions from the project's GitHub releases without asking each time. */
    var autoUpdate: Boolean
        get() = prefs.getBoolean(KEY_AUTO_UPDATE, false)
        set(value) { prefs.edit().putBoolean(KEY_AUTO_UPDATE, value).apply() }

    /** Look for new versions at all (at most every few hours, when the app opens). */
    var checkForUpdates: Boolean
        get() = prefs.getBoolean(KEY_CHECK_UPDATES, true)
        set(value) { prefs.edit().putBoolean(KEY_CHECK_UPDATES, value).apply() }

    var lastUpdateCheckMs: Long
        get() = prefs.getLong(KEY_UPDATE_CHECKED, 0L)
        set(value) { prefs.edit().putLong(KEY_UPDATE_CHECKED, value).apply() }

    /** The version whose banner the user closed; a newer one shows it again. */
    var dismissedUpdate: String?
        get() = prefs.getString(KEY_UPDATE_DISMISSED, null)
        set(value) { prefs.edit().putString(KEY_UPDATE_DISMISSED, value).apply() }

    /**
     * Returns true if the current active network allows transfers.
     * When [wifiOnlyTransfers] is enabled, only unmetered networks are allowed.
     */
    fun transfersAllowed(context: Context): Boolean {
        if (!wifiOnlyTransfers) return true
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    /**
     * Where playback stopped, so a relaunch resumes the track *and* the position rather than
     * restarting the queue. Written on pause/stop and on process exit, not on every tick.
     */
    override var lastQueueIndex: Int
        get() = prefs.getInt(KEY_QUEUE_INDEX, 0)
        set(value) { prefs.edit().putInt(KEY_QUEUE_INDEX, value.coerceAtLeast(0)).apply() }

    override var lastPositionMs: Long
        get() = prefs.getLong(KEY_QUEUE_POSITION, 0L)
        set(value) { prefs.edit().putLong(KEY_QUEUE_POSITION, value.coerceAtLeast(0L)).apply() }

    fun rememberPlaybackPosition(index: Int, positionMs: Long) {
        prefs.edit()
            .putInt(KEY_QUEUE_INDEX, index.coerceAtLeast(0))
            .putLong(KEY_QUEUE_POSITION, positionMs.coerceAtLeast(0L))
            .apply()
    }

    // --- Playback tuning (PlaybackTuning; read by ResonaPlaybackService) ---

    override var normalizeVolume: Boolean
        get() = prefs.getBoolean(KEY_NORMALIZE, false)
        set(value) { prefs.edit().putBoolean(KEY_NORMALIZE, value).apply() }

    /** 0.25–3.0×. Pitch is left natural (Sonic time-stretch). */
    override var playbackSpeed: Float
        get() = prefs.getFloat(KEY_SPEED, 1f).coerceIn(0.25f, 3f)
        set(value) { prefs.edit().putFloat(KEY_SPEED, value.coerceIn(0.25f, 3f)).apply() }

    /** Volume-ramp length between tracks and on pause/resume. 0 = off (gapless). */
    override var audioFadeSeconds: Int
        get() = prefs.getInt(KEY_FADE, 0).coerceIn(0, 12)
        set(value) { prefs.edit().putInt(KEY_FADE, value.coerceIn(0, 12)).apply() }

    override var equalizerConfigRaw: String
        get() = prefs.getString(KEY_EQ, "").orEmpty()
        set(value) { prefs.edit().putString(KEY_EQ, value).apply() }

    override fun equalizerConfig(): EqualizerConfig = EqualizerConfig.decode(equalizerConfigRaw)

    fun saveEqualizerConfig(config: EqualizerConfig) { equalizerConfigRaw = config.encode() }

    /** Buffer the next few tracks on a good connection so a skip / advance starts with no delay. */
    override var preloadUpcoming: Boolean
        get() = prefs.getBoolean(KEY_PRELOAD, true)
        set(value) { prefs.edit().putBoolean(KEY_PRELOAD, value).apply() }

    /** Hard cap for the evictable playback / preload cache. */
    override val playbackCacheMaxMb: Int
        get() = prefs.getInt(KEY_PLAYBACK_CACHE_MB, 1024).coerceIn(128, 8192)

    // PlaybackTuning wiring for the two data-policy flags the service also needs.
    override val transfersWifiOnly: Boolean get() = wifiOnlyTransfers

    // --- Recent searches ---

    /** Most-recent-first, capped at [RECENT_SEARCH_CAP]. */
    var recentSearches: List<String>
        get() = runCatching {
            val arr = JSONArray(prefs.getString(KEY_RECENT_SEARCHES, "[]"))
            (0 until arr.length()).map { arr.getString(it) }
        }.getOrDefault(emptyList())
        set(value) {
            val trimmed = value.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(RECENT_SEARCH_CAP)
            prefs.edit().putString(KEY_RECENT_SEARCHES, JSONArray(trimmed).toString()).apply()
        }

    fun rememberSearch(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        recentSearches = listOf(q) + recentSearches.filterNot { it.equals(q, ignoreCase = true) }
    }

    fun forgetSearch(query: String) {
        recentSearches = recentSearches.filterNot { it.equals(query.trim(), ignoreCase = true) }
    }

    /** Erases every local preference. Part of "erase all local data" (SEN-44). */
    /** Chosen song sort per kind of list ("library", "playlist"), by [app.resona.library.SongSort] name. */
    fun songSort(scope: String): String? = prefs.getString(KEY_SONG_SORT_PREFIX + scope, null)

    fun setSongSort(scope: String, sort: String) {
        prefs.edit().putString(KEY_SONG_SORT_PREFIX + scope, sort).apply()
    }

    fun clear() = prefs.edit().clear().apply()

    private companion object {
        const val KEY_DEVICE_ID = "playback_device_id"
        const val KEY_HISTORY = "history_enabled"
        const val KEY_SONG_SORT_PREFIX = "song_sort_"
        const val KEY_ARTIST_IMAGES = "artist_images_online"
        const val KEY_ONLINE_LYRICS = "online_lyrics"
        const val KEY_LIGHT_VIDEO = "light_video_streams"
        const val KEY_STREAM_QUALITY = "stream_quality"
        const val KEY_AUTO_UPDATE = "auto_update"
        const val KEY_CHECK_UPDATES = "check_for_updates"
        const val KEY_UPDATE_CHECKED = "update_checked_ms"
        const val KEY_UPDATE_DISMISSED = "update_dismissed"
        const val KEY_WIFI_ONLY = "wifi_only_transfers"
        const val KEY_OFFLINE_MODE = "offline_mode"
        const val KEY_QUEUE_INDEX = "last_queue_index"
        const val KEY_QUEUE_POSITION = "last_position_ms"
        const val KEY_NORMALIZE = "normalize_volume"
        const val KEY_SPEED = "playback_speed"
        const val KEY_FADE = "audio_fade_seconds"
        const val KEY_EQ = "equalizer_config"
        const val KEY_PRELOAD = "preload_upcoming"
        const val KEY_PLAYBACK_CACHE_MB = "playback_cache_mb"
        const val KEY_RECENT_SEARCHES = "recent_searches"
        const val RECENT_SEARCH_CAP = 12
    }
}
