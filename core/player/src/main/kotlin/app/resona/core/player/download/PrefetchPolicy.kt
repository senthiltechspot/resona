package app.resona.core.player.download

import androidx.media3.common.C

/** How much of an upcoming track to pull into the playback cache ahead of time. */
sealed interface PrefetchMode {
    /** Do not prefetch. */
    data object Off : PrefetchMode

    /** Fetch only the first [bytes] (enough for an instant start). */
    data class HeadOnly(val bytes: Long) : PrefetchMode

    /** Fetch the whole file. */
    data object Full : PrefetchMode

    val byteBudget: Long
        get() = when (this) {
            Off -> 0
            is HeadOnly -> bytes
            Full -> C.LENGTH_UNSET.toLong()
        }

    val isActive: Boolean get() = this != Off
}

/**
 * Decides, from the user's settings and the current network, how aggressively to buffer upcoming
 * tracks. Pure so it can be unit-tested; the service feeds it live connectivity.
 */
object PrefetchPolicy {

    /** ~60 s of a typical stream — plenty for a gapless start while the rest streams in. */
    const val HEAD_BYTES = 1_500_000L

    fun mode(
        preloadEnabled: Boolean,
        offlineMode: Boolean,
        wifiOnly: Boolean,
        hasValidatedInternet: Boolean,
        isUnmetered: Boolean,
    ): PrefetchMode {
        if (!preloadEnabled || offlineMode || !hasValidatedInternet) return PrefetchMode.Off
        if (isUnmetered) return PrefetchMode.Full
        if (wifiOnly) return PrefetchMode.Off
        return PrefetchMode.HeadOnly(HEAD_BYTES)
    }
}
