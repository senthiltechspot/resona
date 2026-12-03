package app.resona

import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import app.resona.core.player.ResonaCastConverter
import app.resona.playback.providerExtras
import app.resona.playback.remoteId
import org.junit.Assert.assertEquals
import org.junit.Test

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class CastMetadataTest {
    @Test fun receiverRoundTripPreservesRecordingAndProviderIdentity() {
        val item = MediaItem.Builder().setMediaId("canonical-id").setUri("https://music.example/stream")
            .setMimeType("audio/mpeg")
            .setMediaMetadata(MediaMetadata.Builder().setTitle("Song").setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                .setExtras(providerExtras("provider-id")).build()).build()
        val converter = ResonaCastConverter()
        val returned = converter.toMediaItem(converter.toMediaQueueItem(item))
        assertEquals("canonical-id", returned.mediaId)
        assertEquals("provider-id", returned.mediaMetadata.remoteId())
        assertEquals(item.localConfiguration?.uri, returned.localConfiguration?.uri)
    }
}
