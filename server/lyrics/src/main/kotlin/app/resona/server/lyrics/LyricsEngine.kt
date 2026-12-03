package app.resona.server.lyrics

import app.resona.server.ServerLog
import app.resona.server.shared.LyricsRecord
import app.resona.server.shared.ServerTrack
import app.resona.server.sqlite.ServerStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Fills the `lyrics` table for every track that has none: sidecar `.lrc` file first, then the
 * LrcLib API (P-C). Wired by the server after the initial scan.
 */
class LyricsEngine(
    private val store: ServerStore,
    private val localLrcFinder: LocalLrcFinder = LocalLrcFinder,
    private val lrcLibClient: LrcLibClient = LrcLibClient(),
    private val log: ServerLog? = null,
) {

    suspend fun enrich(tracks: List<ServerTrack>) = withContext(Dispatchers.Default) {
        var count = 0
        var failures = 0
        for (track in tracks) {
            if (store.lyrics(track.id) != null) continue
            try {
                val lyrics = localLrcFinder.find(track.path)
                    ?: lrcLibClient.findBest(track.title, track.artistName, track.durationMs)
                if (lyrics != null) {
                    store.setLyrics(LyricsRecord(track.id, lyrics.synced, lyrics.plain))
                    count++
                }
            } catch (c: kotlinx.coroutines.CancellationException) {
                throw c
            } catch (_: Throwable) {
                failures++
                log?.warn("lyrics lookup failed for '${track.title}' (${track.id})")
            }
        }
        log?.info("lyrics enriched: ${tracks.size} track(s), $count with lyrics${if (failures > 0) ", $failures failed" else ""}")
    }
}
