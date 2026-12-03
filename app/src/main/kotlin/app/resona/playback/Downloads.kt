package app.resona.playback

import android.content.Context
import app.resona.AppSettings
import app.resona.core.data.DownloadEntity
import app.resona.core.data.LibraryDao
import app.resona.core.player.download.DownloadIdentity
import app.resona.core.player.download.DownloadSink
import app.resona.core.player.download.MirroredDownload
import app.resona.core.player.download.MirroredDownloadState
import app.resona.core.player.download.ResonaDownloads
import app.resona.core.player.download.toMirrored
import app.resona.core.model.TrackId
import app.resona.core.provider.MusicProvider
import app.resona.core.provider.ProviderResult
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * App-facing download API (ADR-002 / SEN-71). Media3's `DownloadManager` executes and owns every
 * transfer; this class only translates requests into it and mirrors its state into Room so the UI
 * keeps a single query.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class Downloads(
    private val context: Context,
    private val dao: LibraryDao,
    private val scope: CoroutineScope,
) {

    private val sink = object : DownloadSink {
        override fun onDownloadChanged(download: MirroredDownload) {
            scope.launch { apply(download) }
        }

        override fun onDownloadRemoved(id: String) {
            val (accountId, remoteId) = DownloadIdentity.split(id) ?: return
            scope.launch { dao.deleteDownload(accountId, remoteId) }
        }
    }

    /** Attach the mirror and reconcile Room against the index, which is the authority. */
    fun start() {
        ResonaDownloads.manager(context).addListener(app.resona.core.player.download.DownloadMirror(sink))
        scope.launch {
            runCatching { ResonaDownloads.current(context) }.getOrDefault(emptyList())
                .forEach { apply(it.toMirrored()) }
        }
    }

    suspend fun enqueue(accountId: String, remoteId: String, revision: String?, provider: MusicProvider) {
        if (!AppSettings(context).transfersAllowed(context)) return
        val url = when (val result = provider.streamUri(TrackId(remoteId))) {
            is ProviderResult.Success -> result.value
            is ProviderResult.Failure -> {
                // Nothing was handed to the download manager, so record the failure ourselves.
                write(accountId, remoteId, revision, MirroredDownloadState.Failed, 0, null)
                return
            }
        }
        write(accountId, remoteId, revision, MirroredDownloadState.Queued, 0, null)
        ResonaDownloads.enqueue(
            context = context,
            id = DownloadIdentity.of(accountId, remoteId),
            url = url,
            cacheKey = ResonaDownloads.cacheKey(accountId, remoteId, revision),
        )
    }

    fun cancel(accountId: String, remoteId: String) {
        ResonaDownloads.remove(context, DownloadIdentity.of(accountId, remoteId))
        scope.launch { dao.deleteDownload(accountId, remoteId) }
    }

    private suspend fun apply(download: MirroredDownload) {
        val (accountId, remoteId) = DownloadIdentity.split(download.id) ?: return
        write(
            accountId = accountId,
            remoteId = remoteId,
            revision = dao.download(accountId, remoteId)?.contentRevision,
            state = download.state,
            bytes = download.bytesDownloaded,
            total = download.totalBytes,
        )
    }

    private suspend fun write(
        accountId: String,
        remoteId: String,
        revision: String?,
        state: MirroredDownloadState,
        bytes: Long,
        total: Long?,
    ) {
        val existing = dao.download(accountId, remoteId)
        dao.upsertDownload(
            DownloadEntity(
                id = existing?.id ?: UUID.randomUUID().toString(),
                accountId = accountId,
                remoteId = remoteId,
                contentRevision = revision,
                state = state.name,
                bytesDownloaded = bytes,
                totalBytes = total,
                // Media3 owns the bytes inside its cache; there is no file path to hand out.
                localUri = null,
            ),
        )
    }
}

/** The download identity is owned by `core:player.download.DownloadIdentity` (SEN-71 / ADR-002). */
