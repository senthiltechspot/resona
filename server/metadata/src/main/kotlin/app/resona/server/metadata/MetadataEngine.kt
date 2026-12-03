package app.resona.server.metadata

import app.resona.server.ServerLog
import app.resona.server.shared.MetadataRecord
import app.resona.server.shared.ServerTrack
import app.resona.server.sqlite.ServerStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Fills in `metadata_cache` (MusicBrainz recording id) and `thumbnails` for every track that
 * lacks them. Wired by the server after the initial scan (SEN-94).
 */
class MetadataEngine(
    private val store: ServerStore,
    private val musicBrainzClient: MusicBrainzClient,
    private val thumbnailSelector: ThumbnailSelector,
    private val log: ServerLog? = null,
) {

    suspend fun enrich(tracks: List<ServerTrack>) = withContext(Dispatchers.Default) {
        var failures = 0
        for (track in tracks) {
            try {
                val needMeta = store.metadata(track.id) == null
                val needThumb = store.thumbnail(track.id) == null
                if (!needMeta && !needThumb) continue
                if (needMeta) {
                    musicBrainzClient.searchAsync(track.title, track.artistName)?.let { match ->
                        store.setMetadata(MetadataRecord(track.id, match.recordingMbid, match.coverArtUrl, "musicbrainz"))
                    }
                }
                if (needThumb) thumbnailSelector.selectAndStore(track)
            } catch (t: Throwable) {
                failures++
                log?.warn("metadata lookup failed for '${track.title}' (${track.id})")
            }
        }
        log?.info("metadata enriched: ${tracks.size} track(s)${if (failures > 0) ", $failures failed" else ""}")
    }
}
