package app.resona.playback

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import app.resona.AppSettings
import app.resona.core.model.TrackId
import app.resona.core.provider.MusicProvider
import app.resona.core.provider.ProviderResult
import app.resona.core.provider.StreamOptions

/** How songs stream: small on slow connections only, always as they are, or always small. */
enum class StreamQuality { Auto, Original, DataSaver }

/**
 * Which form of a track to stream. A video: only its sound (Music mode), the server's light 720p
 * copy, or the original. A song: the original, or a ~96 kbit/s copy when the connection is slow (see
 * [lowBandwidth]) and the server makes them.
 *
 * A form is part of the stream URL (`variant=`), and the bytes behind one URL never change, so the
 * player's cache key gets the form too: an audio-only copy is never mixed up with the video file.
 */
object StreamChoice {
    /** Extra on a media item's metadata: the item is a video. */
    const val EXTRA_IS_VIDEO = "app.resona.isVideo"

    /** Music mode is on (it lives in the player's track selection, like the switch on Now Playing). */
    @Volatile var videosAsAudio: Boolean = false
        private set
    @Volatile var lightVideo: Boolean = true
        private set

    @Volatile var quality: StreamQuality = StreamQuality.Auto
        private set

    /** Playback ran dry recently: stream light until then (elapsed realtime). */
    @Volatile private var slowUntil = 0L
    @Volatile private var slowLink: () -> Boolean = { false }

    fun load(settings: AppSettings, slowLink: () -> Boolean = { false }) {
        lightVideo = settings.lightVideoStreams
        quality = settings.streamQuality
        this.slowLink = slowLink
    }

    fun setQuality(settings: AppSettings, value: StreamQuality) {
        settings.streamQuality = value
        quality = value
        slowUntil = 0L
    }

    fun onStalled() {
        slowUntil = android.os.SystemClock.elapsedRealtime() + SLOW_FOR_MS
    }

    val lowBandwidth: Boolean
        get() = when (quality) {
            StreamQuality.Original -> false
            StreamQuality.DataSaver -> true
            StreamQuality.Auto -> android.os.SystemClock.elapsedRealtime() < slowUntil || slowLink()
        }

    private const val SLOW_FOR_MS = 10 * 60_000L

    fun setLightVideo(settings: AppSettings, on: Boolean) {
        settings.lightVideoStreams = on
        lightVideo = on
    }

    fun isVideo(mimeType: String?) = mimeType?.startsWith("video/") == true

    fun options(mimeType: String?) = StreamOptions(
        isVideo = isVideo(mimeType),
        audioOnly = videosAsAudio,
        preferLightVideo = lightVideo,
        lowBandwidth = lowBandwidth,
    )

    /** [base] for the original stream, `base#<variant>` for a lighter form. */
    fun cacheKey(base: String, uri: String?): String {
        val variant = uri?.let { runCatching { Uri.parse(it).getQueryParameter("variant") }.getOrNull() }
        return if (variant.isNullOrBlank()) base else "$base#$variant"
    }

    /**
     * Music mode changed: re-point every streamed video in the queue at the right
     * form. The playing one carries on from the same position. Downloaded items are left alone.
     */
    suspend fun setVideosAsAudio(on: Boolean, player: Player, provider: MusicProvider) {
        videosAsAudio = on
        val current = player.currentMediaItemIndex
        for (index in 0 until player.mediaItemCount) {
            val item = runCatching { player.getMediaItemAt(index) }.getOrNull() ?: continue
            if (item.mediaMetadata.extras?.getBoolean(EXTRA_IS_VIDEO) != true) continue
            val replacement = restreamed(item, provider) ?: continue
            if (index == current) {
                val position = player.currentPosition
                val playWhenReady = player.playWhenReady
                player.replaceMediaItem(index, replacement)
                player.seekTo(index, position)
                player.playWhenReady = playWhenReady
            } else {
                player.replaceMediaItem(index, replacement)
            }
        }
    }

    /** Two URLs for the same bytes differ only in the media token of the moment. */
    private fun withoutToken(url: String) = url.replace(Regex("([?&])mt=[^&]*"), "$1")

    /** [item] as it should stream now, or null when it already does (or is on this device). */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    suspend fun restreamed(item: MediaItem, provider: MusicProvider): MediaItem? {
        val metadata = item.mediaMetadata
        val mimeType = if (metadata.extras?.getBoolean(EXTRA_IS_VIDEO) == true) "video/*" else null
        // A controller may see items without their URI; the remote id and account are enough.
        val uri = item.localConfiguration?.uri?.toString()
        if (uri != null && !uri.startsWith("http", ignoreCase = true)) return null
        val remoteId = metadata.remoteId() ?: return null
        val fresh = (provider.streamUri(TrackId(remoteId), options(mimeType)) as? ProviderResult.Success)?.value ?: return null
        if (uri != null && withoutToken(fresh) == withoutToken(uri)) return null
        val baseKey = item.localConfiguration?.customCacheKey?.substringBefore('#')
            ?: app.resona.core.player.download.ResonaDownloads.cacheKey(provider.accountId.value, remoteId)
        return item.buildUpon()
            .setUri(fresh)
            .setCustomCacheKey(cacheKey(baseKey, fresh))
            .build()
    }
}
