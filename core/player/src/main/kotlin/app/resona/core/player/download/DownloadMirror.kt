package app.resona.core.player.download

import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager

/** How a download appears to the rest of the app. Mirrors Media3 state; the index stays the truth. */
enum class MirroredDownloadState { Queued, Running, Completed, Failed }

data class MirroredDownload(
    val id: String,
    val state: MirroredDownloadState,
    val bytesDownloaded: Long,
    val totalBytes: Long?,
    val percentDownloaded: Int?,
)

/** Receives every projection. Implemented in the app so `core:player` never depends on `core:data`. */
interface DownloadSink {
    fun onDownloadChanged(download: MirroredDownload)

    /** The download is gone from the index; the mirror row must go too, not become Failed. */
    fun onDownloadRemoved(id: String)
}

/** Media3 state → the app's four states. Restarting/removing are transitional, not terminal. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
fun Download.toMirrored(): MirroredDownload = MirroredDownload(
    id = request.id,
    state = when (state) {
        Download.STATE_COMPLETED -> MirroredDownloadState.Completed
        Download.STATE_FAILED -> MirroredDownloadState.Failed
        Download.STATE_DOWNLOADING -> MirroredDownloadState.Running
        else -> MirroredDownloadState.Queued
    },
    bytesDownloaded = bytesDownloaded,
    totalBytes = contentLength.takeIf { it > 0 },
    percentDownloaded = percentDownloaded.takeIf { !it.isNaN() }?.toInt(),
)

/**
 * How a track is named inside Media3's download index. Stable across stream-URL rotation, because
 * a Subsonic URL carries per-request credentials and cannot identify anything (SEN-71 / ADR-002).
 *
 * Lives in `core:player` so the mirror layer can round-trip ids without depending on the app.
 */
object DownloadIdentity {
    private const val SEPARATOR = "::"

    fun of(accountId: String, remoteId: String): String = "$accountId$SEPARATOR$remoteId"

    /** Splits on the *first* separator, so a remote id containing "::" still round-trips. */
    fun split(id: String): Pair<String, String>? {
        val index = id.indexOf(SEPARATOR)
        if (index <= 0 || index + SEPARATOR.length >= id.length) return null
        return id.substring(0, index) to id.substring(index + SEPARATOR.length)
    }
}

/**
 * Projects [DownloadManager] state into the app's `downloads` table. Registered for the life of the
 * process so a transfer that completes while no screen is open is still recorded.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class DownloadMirror(private val sink: DownloadSink) : DownloadManager.Listener {
    override fun onDownloadChanged(manager: DownloadManager, download: Download, finalException: Exception?) {
        sink.onDownloadChanged(download.toMirrored())
    }

    override fun onDownloadRemoved(manager: DownloadManager, download: Download) {
        sink.onDownloadRemoved(download.request.id)
    }
}
