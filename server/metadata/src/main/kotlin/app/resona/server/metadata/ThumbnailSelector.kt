package app.resona.server.metadata

import app.resona.server.shared.ServerTrack
import app.resona.server.shared.ThumbnailRecord
import app.resona.server.sqlite.ServerStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Picks a thumbnail for a track: embedded artwork (already on the track row), then for videos
 * YouTube or a frame from the file ([VideoThumbnails]), and for music MusicBrainz cover art.
 * Stores the chosen image as a [ThumbnailRecord].
 */
class ThumbnailSelector(
    private val store: ServerStore,
    private val musicBrainzClient: MusicBrainzClient = MusicBrainzClient(),
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
        .callTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
        .build(),
    private val videoThumbnails: VideoThumbnails = VideoThumbnails(client),
) {

    suspend fun selectAndStore(track: ServerTrack) {
        if (store.thumbnail(track.id) != null) return
        track.coverArt?.let { bytes ->
            store.setThumbnail(ThumbnailRecord(track.id, bytes, track.coverArtMime ?: "image/png"))
            return
        }
        if (track.mimeType?.startsWith("video/") == true) {
            videoThumbnails.find(track)?.let { store.setThumbnail(ThumbnailRecord(track.id, it.bytes, it.mimeType)) }
            return
        }
        val match = musicBrainzClient.searchAsync(track.title, track.artistName)
        if (match?.coverArtUrl != null) {
            val bytes = fetchBytes(match.coverArtUrl) ?: return
            store.setThumbnail(ThumbnailRecord(track.id, bytes, detectMime(bytes)))
        }
    }

    private suspend fun fetchBytes(url: String): ByteArray? = withContext(Dispatchers.IO) {
        client.newCall(Request.Builder().url(url).build()).execute()
            .use { response -> if (!response.isSuccessful) null else response.body?.bytes() }
    }

    private fun detectMime(bytes: ByteArray): String = when {
        bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() -> "image/jpeg"
        bytes.size >= 4 && bytes[0] == 0x89.toByte() && bytes[1] == 'P'.toByte() && bytes[2] == 'N'.toByte() -> "image/png"
        else -> "image/png"
    }
}
