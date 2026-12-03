package app.resona.core.player

import android.os.Bundle
import androidx.media3.cast.DefaultMediaItemConverter
import androidx.media3.cast.MediaItemConverter
import androidx.media3.common.MediaItem
import com.google.android.gms.cast.MediaQueueItem

/** Preserve provider identity when the receiver rebuilds MediaItems during session transfer. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class ResonaCastConverter : MediaItemConverter {
    private val delegate = DefaultMediaItemConverter()
    override fun toMediaQueueItem(mediaItem: MediaItem): MediaQueueItem {
        return delegate.toMediaQueueItem(mediaItem).also { queueItem ->
            mediaItem.mediaMetadata.extras?.getString(REMOTE_ID)?.let {
                queueItem.media?.customData?.put(REMOTE_ID, it)
            }
        }
    }
    override fun toMediaItem(mediaQueueItem: MediaQueueItem): MediaItem {
        val item = delegate.toMediaItem(mediaQueueItem)
        val id = mediaQueueItem.media?.customData?.optString(REMOTE_ID)?.takeIf { it.isNotBlank() } ?: return item
        return item.buildUpon().setMediaMetadata(item.mediaMetadata.buildUpon()
            .setExtras(Bundle().apply { putString(REMOTE_ID, id) }).build()).build()
    }
    private companion object { const val REMOTE_ID = "app.resona.remoteId" }
}
