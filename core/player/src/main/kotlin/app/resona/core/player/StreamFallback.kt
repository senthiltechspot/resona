package app.resona.core.player

import androidx.media3.common.MediaItem

/** Lighter streams for slow connections; implemented in `:app`, which knows the provider. */
interface StreamFallback {
    /** Playback ran out of data and waited for several seconds. */
    fun onStalled()

    /** Whether streams should be light right now (a recent stall, a slow link, or the user's choice). */
    val preferLight: Boolean

    /** [item] in the form to stream now, or null when it already is (or can't be anything else). */
    suspend fun lighter(item: MediaItem): MediaItem?
}

/** Implemented on [android.app.Application], like the media catalog. */
interface StreamFallbackOwner {
    val streamFallback: StreamFallback
}
