package app.resona.provider

import app.resona.core.model.Album
import app.resona.core.model.AlbumId
import app.resona.core.model.Artist
import app.resona.core.model.ArtistId
import app.resona.core.model.ProviderAccountId
import app.resona.core.model.ProviderId
import app.resona.core.model.RecordingId
import app.resona.core.model.Track
import app.resona.core.model.TrackId
import app.resona.core.provider.ArtistProvider
import app.resona.core.provider.ArtworkProvider
import app.resona.core.provider.Capability
import app.resona.core.provider.LyricKind
import app.resona.core.provider.LyricsProvider
import app.resona.core.provider.MusicProvider
import app.resona.core.provider.PageCursor
import app.resona.core.provider.PageRequest
import app.resona.core.provider.ProviderCapabilities
import app.resona.core.provider.ProviderConnection
import app.resona.core.provider.ProviderFailure
import app.resona.core.provider.ProviderPage
import app.resona.core.provider.ProviderResult
import app.resona.core.provider.TimedLyricLine
import app.resona.server.ResonaCleartextNotAllowedException
import app.resona.server.ResonaServerClient
import app.resona.server.ResonaServerHttpException
import app.resona.server.ServerAlbum
import app.resona.server.ServerTrack
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Client-side `MusicProvider` backed by the Resona Server: browse/search over the server's
 * library, streams via `/api/tracks/stream?id=...&mt=<media token>`, lyrics via `/api/lyrics?trackId=...`,
 * thumbnails via `/api/thumbnails?trackId=...`.
 */
class ResonaServerProvider(
    val client: ResonaServerClient,
    override val accountId: ProviderAccountId,
    override val displayName: String,
) : MusicProvider, ArtworkProvider, LyricsProvider, ArtistProvider {

    override val id = ProviderId("resona_server")

    override val capabilities = ProviderCapabilities(
        browse = Capability.Supported,
        search = Capability.Supported,
        lyrics = Capability.Supported,
        syncedLyrics = Capability.Supported,
        downloads = Capability.Supported,
    )

    private val _connection = MutableStateFlow(ProviderConnection.Offline)
    override val connection: StateFlow<ProviderConnection> = _connection.asStateFlow()

    // --- browse ---------------------------------------------------------------------------------

    override suspend fun albums(page: PageRequest): ProviderResult<ProviderPage<Album>> {
        val all = try {
            client.albums().also { _connection.value = ProviderConnection.Connected }.also { ensureMedia() }.map { it.toAlbum() }
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            return failure(t)
        }
        return ProviderResult.Success(paginate(all, page, "resona:albums"))
    }

    override suspend fun tracks(albumId: String?, page: PageRequest): ProviderResult<ProviderPage<Track>> {
        val all = try {
            client.tracks(albumId).also { _connection.value = ProviderConnection.Connected }.also { ensureMedia() }.map { it.toTrack() }
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            return failure(t)
        }
        return ProviderResult.Success(paginate(all, page, "resona:tracks"))
    }

    override suspend fun search(query: String, page: PageRequest): ProviderResult<ProviderPage<Track>> {
        val all = try {
            client.search(query).also { _connection.value = ProviderConnection.Connected }.also { ensureMedia() }.map { it.toTrack() }
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            return failure(t)
        }
        return ProviderResult.Success(paginate(all, page, "resona:search"))
    }

    override suspend fun artistAlbums(artistId: String): ProviderResult<ProviderPage<Album>> {
        val all = try {
            client.albums()
                .also { _connection.value = ProviderConnection.Connected }
                .also { ensureMedia() }
                .filter { it.artistId == artistId }
                .map { it.toAlbum() }
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            return failure(t)
        }
        return ProviderResult.Success(ProviderPage(all, nextCursor = null, stableSortKey = "resona:artist:$artistId"))
    }

    // --- playback -------------------------------------------------------------------------------

    override suspend fun streamUri(trackId: TrackId): ProviderResult<String> = try {
        ProviderResult.Success(client.streamUrlAsync(trackId.value))
    } catch (c: CancellationException) {
        throw c
    } catch (t: Throwable) {
        failure(t)
    }

    // --- lyrics ---------------------------------------------------------------------------------

    override suspend fun lyrics(trackId: TrackId, artist: String?, title: String?): ProviderResult<List<TimedLyricLine>> {
        val rec = try {
            client.lyrics(trackId.value)
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            return failure(t)
        }
        return ProviderResult.Success(rec?.let(::parseLrcLines) ?: emptyList())
    }

    // --- artwork --------------------------------------------------------------------------------

    /** Artwork URLs are built synchronously, so make sure a media token is cached before mapping. */
    private suspend fun ensureMedia() {
        try { client.ensureMediaToken() } catch (c: CancellationException) { throw c } catch (_: Throwable) { /* artwork falls back */ }
    }

    private val mediaRefresh = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)
    @Volatile private var refreshing = false

    /** After an app restart the library renders from Room before any server call: fetch a media token then. */
    private fun refreshMediaInBackground() {
        if (refreshing || client.mediaToken.isNotEmpty()) return
        refreshing = true
        mediaRefresh.launch { try { ensureMedia() } finally { refreshing = false } }
    }

    override fun artworkUri(artworkId: String, size: Int?): String {
        refreshMediaInBackground()
        return if (artworkId.startsWith("album:")) client.albumCoverUrl(artworkId) else client.thumbnailUrl(artworkId)
    }

    // --- helpers --------------------------------------------------------------------------------

    private fun <T> paginate(items: List<T>, page: PageRequest, key: String): ProviderPage<T> {
        val start = page.cursor?.value?.toIntOrNull()?.coerceIn(0, items.size) ?: 0
        val end = (start + page.size).coerceAtMost(items.size)
        return ProviderPage(items.subList(start, end), if (end < items.size) PageCursor(end.toString()) else null, "$key:$start")
    }

    private fun failure(t: Throwable): ProviderResult<Nothing> {
        val reason = when (t) {
            is ResonaCleartextNotAllowedException -> ProviderFailure.MalformedData("cleartext")
            is ResonaServerHttpException -> when (t.status) {
                401 -> {
                    _connection.value = ProviderConnection.AuthenticationRequired
                    ProviderFailure.AuthenticationRequired
                }
                403 -> ProviderFailure.Forbidden
                404 -> ProviderFailure.NotFound
                429 -> ProviderFailure.RateLimited(null)
                in 500..599 -> {
                    _connection.value = ProviderConnection.Offline
                    ProviderFailure.Unavailable
                }
                else -> ProviderFailure.Transport(t.message ?: "Resona server error")
            }
            is IOException -> {
                _connection.value = ProviderConnection.Offline
                ProviderFailure.Transport(app.resona.core.provider.errorDetail(t))
            }
            else -> ProviderFailure.Transport(t.message ?: "Resona server error")
        }
        return ProviderResult.Failure(reason)
    }

    private fun ServerAlbum.toAlbum(): Album {
        val artist = Artist(ArtistId(artistId), artistName ?: "Unknown artist")
        return Album(
            id = AlbumId(id),
            title = title,
            artist = artist,
            year = year,
            artworkUrl = client.albumCoverUrl(id),
        )
    }

    private fun ServerTrack.toTrack(): Track {
        val artist = Artist(ArtistId(artistId), artistName)
        val album = albumId?.let {
            Album(
                id = AlbumId(it),
                title = albumTitle.orEmpty(),
                artist = artist,
                year = year,
                artworkUrl = client.albumCoverUrl(it),
            )
        }
        return Track(
            id = TrackId(id),
            recordingId = RecordingId("src:${accountId.value}:$id"),
            providerId = ProviderId("resona_server"),
            providerAccountId = accountId,
            providerTrackId = id,
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs,
            artworkUrl = client.thumbnailUrl(id),
            artworkId = id,
            addedAtEpochMs = addedAtMs,
            mimeType = mimeType,
        )
    }

    private fun parseLrcLines(rec: app.resona.server.LyricsRecord): List<TimedLyricLine> {
        val out = mutableListOf<TimedLyricLine>()
        val source = rec.synced.ifBlank { rec.plain }
        val tag = Regex("\\[(\\d+):(\\d+(?:\\.\\d+)?)\\]")
        for (line in source.split('\n')) {
            val m = tag.find(line)
            if (m != null) {
                val text = line.substringAfterLast("]").trim()
                if (text.isEmpty()) continue
                val mm = m.groupValues[1].toLongOrNull() ?: 0L
                val secParts = m.groupValues[2].split('.', limit = 2)
                val ss = secParts[0].toLongOrNull() ?: 0L
                val fracMs = secParts.getOrNull(1)?.padEnd(3, '0')?.take(3)?.toLongOrNull() ?: 0L
                val startMs = mm * 60_000L + ss * 1_000L + fracMs
                out += TimedLyricLine(LyricKind.Synced, startMs, text)
            } else if (line.isNotBlank()) {
                out += TimedLyricLine(LyricKind.Plain, null, line.trim())
            }
        }
        return out
    }
}
