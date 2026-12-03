package app.resona.core.provider.subsonic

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
import app.resona.core.provider.FavoritesProvider
import app.resona.core.provider.LyricKind
import app.resona.core.provider.LyricsProvider
import app.resona.core.provider.MusicProvider
import app.resona.core.provider.PageCursor
import app.resona.core.provider.PageRequest
import app.resona.core.provider.PlaylistProvider
import app.resona.core.provider.ProviderCapabilities
import app.resona.core.provider.ProviderConnection
import app.resona.core.provider.ProviderFailure
import app.resona.core.provider.ProviderPage
import app.resona.core.provider.ProviderResult
import app.resona.core.provider.RemotePlaylist
import app.resona.core.provider.ScrobbleProvider
import app.resona.core.provider.TimedLyricLine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * OpenSubsonic-backed provider. Recording identity is derived from MusicBrainz id when the server
 * exposes it, otherwise from the account-scoped source id, so the same file always resolves to one
 * canonical recording without ever trusting a transient stream URL as identity.
 */
class SubsonicMusicProvider(
    private val credentials: SubsonicCredentials,
    override val accountId: ProviderAccountId,
    override val displayName: String,
    private val client: SubsonicClient = SubsonicClient(credentials),
    private val maxStreamBitRate: Int? = null,
) : MusicProvider, PlaylistProvider, LyricsProvider, FavoritesProvider, ScrobbleProvider, ArtistProvider,
    ArtworkProvider {

    override val id: ProviderId = ProviderId("opensubsonic")

    private val _connection = MutableStateFlow(ProviderConnection.Offline)
    override val connection: StateFlow<ProviderConnection> = _connection.asStateFlow()

    private var negotiated = ProviderCapabilities(
        browse = Capability.Supported,
        search = Capability.Supported,
        playlists = Capability.Supported,
        playlistWrite = Capability.Supported,
        favorites = Capability.Supported,
        lyrics = Capability.Unknown,
        syncedLyrics = Capability.Unknown,
        downloads = Capability.Supported,
        transcoding = Capability.Supported,
        scrobbling = Capability.Supported,
        changeFeed = Capability.Unsupported,
    )
    override val capabilities: ProviderCapabilities get() = negotiated

    /** Verify credentials and negotiate capabilities. Safe to call on every app start. */
    suspend fun connect(): ProviderResult<SubsonicServerInfo> {
        return when (val result = client.ping()) {
            is ProviderResult.Failure -> {
                _connection.value = if (result.reason is ProviderFailure.AuthenticationRequired) {
                    ProviderConnection.AuthenticationRequired
                } else {
                    ProviderConnection.Offline
                }
                result
            }
            is ProviderResult.Success -> {
                val lyrics = if (result.value.openSubsonic) Capability.Supported else Capability.Unknown
                negotiated = negotiated.copy(lyrics = lyrics, syncedLyrics = lyrics)
                _connection.value = ProviderConnection.Connected
                result
            }
        }
    }

    override suspend fun albums(page: PageRequest): ProviderResult<ProviderPage<Album>> {
        val offset = page.cursor.toOffset()
        return when (val result = client.albumList2("alphabeticalByName", page.size, offset)) {
            is ProviderResult.Failure -> result
            is ProviderResult.Success -> ProviderResult.Success(
                ProviderPage(
                    items = result.value.map { it.toAlbum() },
                    nextCursor = nextCursor(offset, page.size, result.value.size),
                    stableSortKey = "name,id",
                ),
            )
        }
    }

    override suspend fun tracks(albumId: String?, page: PageRequest): ProviderResult<ProviderPage<Track>> {
        if (albumId != null) {
            return when (val result = client.album(albumId)) {
                is ProviderResult.Failure -> result
                is ProviderResult.Success -> ProviderResult.Success(
                    ProviderPage(
                        items = result.value.song.map { it.toTrack(result.value) },
                        nextCursor = null,
                        stableSortKey = "disc,track,id",
                    ),
                )
            }
        }
        val offset = page.cursor.toOffset()

        // Songs in bulk: one request per page. `search3` with an empty query is how
        // Navidrome/OpenSubsonic expose "everything", so a 15k-track library costs ~75 requests
        // instead of one `getAlbum` per album.
        when (val bulk = client.search3(query = "", songCount = page.size, songOffset = offset)) {
            is ProviderResult.Failure -> return bulk
            is ProviderResult.Success -> {
                val songs = bulk.value.song
                if (songs.isNotEmpty()) {
                    return ProviderResult.Success(
                        ProviderPage(
                            items = songs.map { it.toTrack(null) },
                            nextCursor = nextCursor(offset, page.size, songs.size),
                            stableSortKey = "album,disc,track,id",
                        ),
                    )
                }
                // An empty first page means either an empty library or a server that rejects the
                // empty query; walking albums distinguishes the two. Later pages ending empty just
                // means we reached the end.
                if (offset > 0) {
                    return ProviderResult.Success(ProviderPage(emptyList(), null, "album,disc,track,id"))
                }
            }
        }

        val albumBatch = when (val result = client.albumList2("alphabeticalByName", page.size, offset)) {
            is ProviderResult.Failure -> return result
            is ProviderResult.Success -> result.value
        }
        val songs = mutableListOf<Track>()
        for (album in albumBatch) {
            when (val detail = client.album(album.id)) {
                is ProviderResult.Failure -> return detail
                is ProviderResult.Success -> songs += detail.value.song.map { it.toTrack(detail.value) }
            }
        }
        return ProviderResult.Success(
            ProviderPage(songs, nextCursor(offset, page.size, albumBatch.size), "album,disc,track,id"),
        )
    }

    override suspend fun search(query: String, page: PageRequest): ProviderResult<ProviderPage<Track>> {
        val offset = page.cursor.toOffset()
        return when (val result = client.search3(query, page.size, offset)) {
            is ProviderResult.Failure -> result
            is ProviderResult.Success -> ProviderResult.Success(
                ProviderPage(
                    items = result.value.song.map { it.toTrack(null) },
                    nextCursor = nextCursor(offset, page.size, result.value.song.size),
                    stableSortKey = "score,title,id",
                ),
            )
        }
    }

    override suspend fun streamUri(trackId: TrackId): ProviderResult<String> =
        ProviderResult.Success(client.streamUrl(trackId.value, maxStreamBitRate))

    fun coverArtUri(coverArtId: String, size: Int? = null): String = client.coverArtUrl(coverArtId, size)

    override fun artworkUri(artworkId: String, size: Int?): String = client.coverArtUrl(artworkId, size)

    override suspend fun playlists(page: PageRequest): ProviderResult<ProviderPage<RemotePlaylist>> =
        when (val result = client.playlists()) {
            is ProviderResult.Failure -> result
            is ProviderResult.Success -> ProviderResult.Success(
                ProviderPage(
                    items = result.value.map {
                        RemotePlaylist(
                            remoteId = it.id,
                            name = it.name,
                            revision = it.changed,
                            trackCount = it.songCount,
                            coverArtId = it.coverArt,
                        )
                    },
                    nextCursor = null,
                    stableSortKey = "name,id",
                ),
            )
        }

    override suspend fun artistAlbums(artistId: String): ProviderResult<ProviderPage<Album>> =
        when (val result = client.artist(artistId)) {
            is ProviderResult.Failure -> result
            is ProviderResult.Success -> ProviderResult.Success(
                ProviderPage(
                    items = result.value.album.map { it.toAlbum() },
                    nextCursor = null,
                    stableSortKey = "year,name,id",
                ),
            )
        }

    override suspend fun playlistTracks(playlistId: String, page: PageRequest): ProviderResult<ProviderPage<Track>> =
        when (val result = client.playlist(playlistId)) {
            is ProviderResult.Failure -> result
            is ProviderResult.Success -> ProviderResult.Success(
                ProviderPage(
                    items = result.value.entry.map { it.toTrack(null) },
                    nextCursor = null,
                    stableSortKey = "position",
                ),
            )
        }

    override suspend fun replacePlaylistEntries(
        playlistId: String,
        expectedRevision: String?,
        remoteTrackIds: List<String>,
    ): ProviderResult<RemotePlaylist> {
        if (expectedRevision != null) {
            when (val current = client.playlist(playlistId)) {
                is ProviderResult.Failure -> return current
                is ProviderResult.Success ->
                    if (current.value.changed != null && current.value.changed != expectedRevision) {
                        return ProviderResult.Failure(ProviderFailure.Remote(409, "Playlist changed on server"))
                    }
            }
        }
        return when (val write = client.createPlaylistFrom(playlistId, remoteTrackIds)) {
            is ProviderResult.Failure -> write
            is ProviderResult.Success -> when (val refreshed = client.playlist(playlistId)) {
                is ProviderResult.Failure -> refreshed
                is ProviderResult.Success ->
                    ProviderResult.Success(
                        RemotePlaylist(playlistId, refreshed.value.name, refreshed.value.changed),
                    )
            }
        }
    }

    override suspend fun createPlaylist(name: String): ProviderResult<RemotePlaylist> =
        when (val created = client.createPlaylist(name)) {
            is ProviderResult.Failure -> created
            is ProviderResult.Success ->
                ProviderResult.Success(
                    RemotePlaylist(created.value.id, created.value.name.ifBlank { name }, created.value.changed),
                )
        }

    override suspend fun renamePlaylist(playlistId: String, name: String): ProviderResult<RemotePlaylist> =
        when (val renamed = client.updatePlaylistName(playlistId, name)) {
            is ProviderResult.Failure -> renamed
            is ProviderResult.Success -> when (val refreshed = client.playlist(playlistId)) {
                is ProviderResult.Failure -> refreshed
                is ProviderResult.Success ->
                    ProviderResult.Success(
                        RemotePlaylist(playlistId, refreshed.value.name, refreshed.value.changed),
                    )
            }
        }

    override suspend fun deletePlaylist(playlistId: String): ProviderResult<Unit> =
        client.deletePlaylist(playlistId)

    override suspend fun lyrics(
        trackId: TrackId,
        artist: String?,
        title: String?,
    ): ProviderResult<List<TimedLyricLine>> {
        // Preferred: the OpenSubsonic structured extension, which can carry timings.
        val structured = when (val result = client.lyricsBySongId(trackId.value)) {
            is ProviderResult.Failure -> emptyList()
            is ProviderResult.Success -> result.value
        }
        // Timestamps decide, not the flag: Navidrome returns `line[].start` without ever setting
        // `synced`, and trusting the flag alone throws the timings away and leaves lyrics that
        // never follow the song.
        fun StructuredLyricsDto.isTimed() = synced || line.any { it.start != null }

        val best = structured.firstOrNull { it.isTimed() } ?: structured.firstOrNull()
        val timed = best?.isTimed() == true
        val lines = best?.line.orEmpty().filter { it.value.isNotBlank() || timed }
        if (lines.isNotEmpty()) {
            return ProviderResult.Success(
                lines.map {
                    TimedLyricLine(
                        kind = if (timed) LyricKind.Synced else LyricKind.Plain,
                        startMs = if (timed) it.start else null,
                        text = it.value,
                    )
                },
            )
        }

        // Fallback: plenty of tracks only have lyrics in file tags, reachable through the legacy
        // name-matched endpoint. Without this most libraries look like they have no lyrics at all.
        if (artist.isNullOrBlank() && title.isNullOrBlank()) return ProviderResult.Success(emptyList())
        return when (val legacy = client.lyricsBySearch(artist, title)) {
            is ProviderResult.Failure -> ProviderResult.Success(emptyList())
            is ProviderResult.Success -> ProviderResult.Success(
                legacy.value.lineSequence()
                    .map { it.trimEnd() }
                    .toList()
                    .dropLastWhile { it.isBlank() }
                    .map { TimedLyricLine(LyricKind.Plain, startMs = null, text = it) },
            )
        }
    }

    override suspend fun setFavorite(trackId: TrackId, favorite: Boolean): ProviderResult<Unit> =
        client.setStar(trackId.value, favorite)

    override suspend fun reportPlayback(
        trackId: TrackId,
        playedAtEpochMs: Long,
        completed: Boolean,
    ): ProviderResult<Unit> = client.scrobble(trackId.value, playedAtEpochMs, submission = completed)

    private fun PageCursor?.toOffset(): Int = this?.value?.toIntOrNull()?.coerceAtLeast(0) ?: 0

    private fun nextCursor(offset: Int, requested: Int, received: Int): PageCursor? =
        if (received < requested) null else PageCursor((offset + received).toString())

    private fun AlbumDto.toArtist(): Artist =
        Artist(ArtistId(artistId ?: "artist:${artist.orEmpty()}"), artist ?: "Unknown artist")

    private fun AlbumDto.toAlbum(): Album = Album(
        id = AlbumId(id),
        title = title ?: name,
        artist = toArtist(),
        year = year,
        artworkUrl = coverArt?.let { client.coverArtUrl(it) },
    )

    private fun SongDto.toTrack(parentAlbum: AlbumDto?): Track {
        val artistModel = Artist(ArtistId(artistId ?: "artist:${artist.orEmpty()}"), artist ?: "Unknown artist")
        val albumModel = (parentAlbum ?: albumId?.let { AlbumDto(id = it, name = album.orEmpty(), year = year) })
            ?.let {
                Album(
                    id = AlbumId(it.id),
                    title = it.title ?: it.name.ifBlank { album.orEmpty() },
                    artist = artistModel,
                    year = it.year ?: year,
                    artworkUrl = (it.coverArt ?: coverArt)?.let(client::coverArtUrl),
                )
            }
        val recording = musicBrainzId?.takeIf { it.isNotBlank() }
            ?.let { RecordingId("mbid:$it") }
            ?: RecordingId("src:${accountId.value}:$id")
        return Track(
            id = TrackId(id),
            recordingId = recording,
            providerId = this@SubsonicMusicProvider.id,
            providerAccountId = accountId,
            providerTrackId = id,
            title = title,
            artist = artistModel,
            album = albumModel,
            durationMs = (duration ?: 0).toLong() * 1000,
            artworkUrl = coverArt?.let { client.coverArtUrl(it) } ?: albumModel?.artworkUrl,
            artworkId = coverArt ?: parentAlbum?.coverArt,
            streamUri = null,
            addedAtEpochMs = created?.let { app.resona.core.provider.parseIsoInstant(it) },
        )
    }
}
