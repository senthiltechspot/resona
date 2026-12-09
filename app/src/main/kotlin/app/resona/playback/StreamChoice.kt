package app.resona.playback

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import app.resona.AppSettings
import app.resona.core.model.TrackId
import app.resona.core.provider.MusicProvider
import app.resona.core.provider.ProviderResult
import app.resona.core.provider.StreamOptions

/**
 * Which form of a video to stream: only its sound (Music mode), the server's light 720p copy, or the
 * original. Songs always stream as they are.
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

    fun load(settings: AppSettings) {
        lightVideo = settings.lightVideoStreams
    }

    fun setLightVideo(settings: AppSettings, on: Boolean) {
        settings.lightVideoStreams = on
        lightVideo = on
    }

    fun isVideo(mimeType: String?) = mimeType?.startsWith("video/") == true

    fun options(mimeType: String?) = StreamOptions(
        isVideo = isVideo(mimeType),
        audioOnly = videosAsAudio,
        preferLightVideo = lightVideo,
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

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private suspend fun restreamed(item: MediaItem, provider: MusicProvider): MediaItem? {
        val metadata = item.mediaMetadata
        if (metadata.extras?.getBoolean(EXTRA_IS_VIDEO) != true) return null
        // A controller may see items without their URI; the remote id and account are enough.
        val uri = item.localConfiguration?.uri?.toString()
        if (uri != null && !uri.startsWith("http", ignoreCase = true)) return null
        val remoteId = metadata.remoteId() ?: return null
        val fresh = (provider.streamUri(TrackId(remoteId), options("video/*")) as? ProviderResult.Success)?.value ?: return null
        if (fresh == uri) return null
        val baseKey = item.localConfiguration?.customCacheKey?.substringBefore('#')
            ?: app.resona.core.player.download.ResonaDownloads.cacheKey(provider.accountId.value, remoteId)
        return item.buildUpon()
            .setUri(fresh)
            .setCustomCacheKey(cacheKey(baseKey, fresh))
            .build()
    }
}
