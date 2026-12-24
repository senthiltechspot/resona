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
import app.resona.core.provider.PlaybackDevice
import app.resona.core.provider.PlaybackSaveOutcome
import app.resona.core.provider.PlaybackEvent
import app.resona.core.provider.PlaybackPushProvider
import app.resona.core.provider.PlaybackPushUnsupportedException
import app.resona.core.provider.RemotePlaybackAction
import app.resona.core.provider.ScrobbleProvider
import app.resona.core.provider.SyncedPlayback
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import app.resona.core.provider.TimedLyricLine
import app.resona.server.ResonaCleartextNotAllowedException
import app.resona.server.ResonaServerClient
import app.resona.server.ResonaServerHttpException
import app.resona.server.ServerAlbum
import app.resona.server.ServerTrack
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.mapNotNull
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
    private val device: () -> PlaybackDevice = { PlaybackDevice("android-unknown-device", "Android") },
) : MusicProvider, ArtworkProvider, LyricsProvider, ArtistProvider, ScrobbleProvider, PlaybackPushProvider {

    override val id = ProviderId("resona_server")

    override val capabilities = ProviderCapabilities(
        browse = Capability.Supported,
        search = Capability.Supported,
        lyrics = Capability.Supported,
        syncedLyrics = Capability.Supported,
        downloads = Capability.Supported,
        scrobbling = Capability.Supported,
        playbackSync = Capability.Supported,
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

    // Lighter forms: a ~96 kbit/s copy of a song on a slow connection, and for videos only their
    // sound when played as songs, or the server's 720p copy.
    override suspend fun streamUri(trackId: TrackId, options: app.resona.core.provider.StreamOptions): ProviderResult<String> = try {
        val variant = when {
            !options.isVideo -> if (options.lowBandwidth) "low" else null
            options.audioOnly -> if (options.lowBandwidth) "low" else "audio"
            (options.preferLightVideo || options.lowBandwidth) && trackId.value in client.lightVideoIds() -> "video"
            else -> null
        }
        ProviderResult.Success(client.streamUrlAsync(trackId.value, variant))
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

    // --- history and playback sync ----------------------------------------------------------------

    override val playbackDevice: PlaybackDevice get() = device()

    override suspend fun reportPlayback(trackId: TrackId, playedAtEpochMs: Long, completed: Boolean): ProviderResult<Unit> =
        reportPlayback(trackId, playedAtEpochMs, completed, playedMs = 0, durationMs = 0)

    override suspend fun reportPlayback(
        trackId: TrackId,
        playedAtEpochMs: Long,
        completed: Boolean,
        playedMs: Long,
        durationMs: Long,
    ): ProviderResult<Unit> = guarded {
        val d = device()
        client.reportPlay(trackId.value, playedMs, durationMs, completed, d.id, d.name)
        Unit
    }

    override suspend fun syncedPlayback(): ProviderResult<SyncedPlayback?> = guarded {
        client.playback()?.toSyncedPlayback()
    }

    /** A saved state as the server sends it (GET and the live stream): ids, plus the song for display. */
    private fun JsonObject.toSyncedPlayback(): SyncedPlayback {
        val track = get("track") as? JsonObject
        return SyncedPlayback(
            deviceId = text("deviceId").orEmpty(),
            deviceName = text("deviceName"),
            trackId = text("trackId"),
            positionMs = number("positionMs") ?: 0,
            playing = (get("playing") as? JsonPrimitive)?.booleanOrNull ?: false,
            queue = (get("queue") as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.text("id") },
            queueIndex = (number("queueIndex") ?: 0).toInt(),
            updatedAtMs = number("updatedAtMs") ?: 0,
            title = track?.text("title"),
            artist = track?.text("artistName"),
            durationMs = track?.number("durationMs") ?: 0,
        )
    }

    override fun playbackEvents(): Flow<PlaybackEvent> {
        val d = device()
        return client.playbackEvents(d.id, d.name)
            .mapNotNull { e ->
                val time = e.data.number("serverTimeMs") ?: 0
                when (e.name) {
                    "state" -> PlaybackEvent.State((e.data["state"] as? JsonObject)?.toSyncedPlayback(), time)
                    "devices" -> PlaybackEvent.Devices(
                        (e.data["devices"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.text("deviceId") }.toSet(),
                        time,
                    )
                    "command" -> RemotePlaybackAction.of(e.data.text("action"))?.let {
                        PlaybackEvent.Command(it, e.data.number("positionMs"), e.data.text("fromDeviceName"))
                    }
                    "ping", "hello" -> PlaybackEvent.Ping(time)
                    else -> null
                }
            }
            .catch { t ->
                if (t is ResonaServerHttpException && (t.status == 404 || t.status == 405)) throw PlaybackPushUnsupportedException()
                if (t is ResonaServerHttpException && t.status == 401) _connection.value = ProviderConnection.AuthenticationRequired
                throw t
            }
    }

    override suspend fun sendPlaybackCommand(targetDeviceId: String, action: RemotePlaybackAction, positionMs: Long?): ProviderResult<Unit> {
        val d = device()
        return try {
            client.playbackCommand(
                buildJsonObject {
                    put("deviceId", JsonPrimitive(d.id))
                    put("deviceName", JsonPrimitive(d.name))
                    put("targetDeviceId", JsonPrimitive(targetDeviceId))
                    put("action", JsonPrimitive(action.wire))
                    positionMs?.let { put("positionMs", JsonPrimitive(it)) }
                },
            )
            ProviderResult.Success(Unit)
        } catch (c: CancellationException) {
            throw c
        } catch (e: ResonaServerHttpException) {
            if (e.status == 409) ProviderResult.Failure(ProviderFailure.Unavailable) else failure(e)
        } catch (t: Throwable) {
            failure(t)
        }
    }

    override suspend fun savePlayback(state: SyncedPlayback, since: Long, takeover: Boolean): ProviderResult<PlaybackSaveOutcome> {
        val d = device()
        val body = buildJsonObject {
            put("deviceId", JsonPrimitive(d.id))
            put("deviceName", JsonPrimitive(d.name))
            state.trackId?.let { put("trackId", JsonPrimitive(it)) }
            put("positionMs", JsonPrimitive(state.positionMs))
            put("playing", JsonPrimitive(state.playing))
            put("queue", JsonArray(state.queue.map { JsonPrimitive(it) }))
            put("queueIndex", JsonPrimitive(state.queueIndex))
            put("since", JsonPrimitive(since))
            put("takeover", JsonPrimitive(takeover))
        }
        return try {
            ProviderResult.Success(PlaybackSaveOutcome.Saved(client.savePlayback(body) ?: System.currentTimeMillis()))
        } catch (c: CancellationException) {
            throw c
        } catch (e: ResonaServerHttpException) {
            if (e.status != 409) return failure(e)
            val info = runCatching { Json.parseToJsonElement(e.message.orEmpty()) as? JsonObject }.getOrNull()
            ProviderResult.Success(PlaybackSaveOutcome.TakenOver(info?.text("deviceName"), info?.number("updatedAtMs") ?: 0))
        } catch (t: Throwable) {
            failure(t)
        }
    }

    private inline fun <T> guarded(block: () -> T): ProviderResult<T> = try {
        ProviderResult.Success(block())
    } catch (c: CancellationException) {
        throw c
    } catch (t: Throwable) {
        failure(t)
    }

    private fun JsonObject.text(key: String): String? = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content
    private fun JsonObject.number(key: String): Long? = (get(key) as? JsonPrimitive)?.longOrNull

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
