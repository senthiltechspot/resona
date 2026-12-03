package app.resona.core.player.audio

/**
 * The user's playback preferences, read by [app.resona.core.player.ResonaPlaybackService] on start
 * and whenever a relevant player event fires. Implemented in `:app` over `AppSettings` and reached
 * through [PlaybackTuningOwner] on the Application — the same indirection the service already uses
 * for its media catalog, so `core:player` keeps no dependency on `:app`.
 */
interface PlaybackTuning {
    fun equalizerConfig(): EqualizerConfig
    val playbackSpeed: Float
    val audioFadeSeconds: Int
    val normalizeVolume: Boolean

    /** Buffer the next few tracks on a good connection so they start with no delay. */
    val preloadUpcoming: Boolean

    /** Hard cap for the evictable playback/preload cache, in megabytes. */
    val playbackCacheMaxMb: Int

    /** Never touch the network for playback — offline mode. Gates preload off entirely. */
    val offlineMode: Boolean

    /** Restrict transfers (and preload) to unmetered networks. */
    val transfersWifiOnly: Boolean
}

interface PlaybackTuningOwner {
    val playbackTuning: PlaybackTuning
}

/** Neutral defaults for tests and for hosts that do not supply tuning. */
object NoPlaybackTuning : PlaybackTuning {
    override fun equalizerConfig() = EqualizerConfig.DISABLED
    override val playbackSpeed = 1f
    override val audioFadeSeconds = 0
    override val normalizeVolume = false
    override val preloadUpcoming = false
    override val playbackCacheMaxMb = 1024
    override val offlineMode = false
    override val transfersWifiOnly = false
}
