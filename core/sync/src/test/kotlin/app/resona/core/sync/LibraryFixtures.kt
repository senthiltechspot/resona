package app.resona.core.sync

import app.resona.core.data.AlbumEntity
import app.resona.core.data.ArtistEntity
import app.resona.core.data.RecordingEntity
import app.resona.core.data.TrackSourceEntity
import app.resona.core.model.Album
import app.resona.core.model.AlbumId
import app.resona.core.model.Artist
import app.resona.core.model.ArtistId
import app.resona.core.model.ProviderAccountId
import app.resona.core.model.ProviderId
import app.resona.core.model.RecordingId
import app.resona.core.model.Track
import app.resona.core.model.TrackId
import app.resona.core.provider.MusicProvider
import app.resona.core.provider.PageCursor
import app.resona.core.provider.PageRequest
import app.resona.core.provider.ProviderCapabilities
import app.resona.core.provider.ProviderConnection
import app.resona.core.provider.ProviderPage
import app.resona.core.provider.ProviderResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Fixture generators for the release test matrix (SEN-43 / PERF-6). Libraries of 0, 1, 15,000 and
 * 100,000 tracks are produced deterministically so a CI run is reproducible across machines.
 *
 * The 15k/100k generators are lazy: only the requested page is materialised, so a 100k fixture
 * costs O(pageSize) memory, not O(library).
 */
object LibraryFixtures {
    const val PREFIX = "fixture"

    /** A single track, useful as the smallest non-empty fixture. */
    fun oneTrack(): Track = Track(
        id = TrackId("t-1"),
        recordingId = RecordingId("mbid:t-1"),
        providerId = ProviderId(PREFIX),
        providerAccountId = ProviderAccountId(PREFIX),
        providerTrackId = "t-1",
        title = "First Track",
        artist = Artist(ArtistId("a-1"), "Fixture Artist"),
        album = Album(AlbumId("al-1"), "Fixture Album", Artist(ArtistId("a-1"), "Fixture Artist"), 2024),
        durationMs = 180_000,
        artworkUrl = null,
        artworkId = null,
        streamUri = null,
    )

    /** A deterministic page of [size] tracks starting at [offset]. Names are stable across runs. */
    fun page(size: Int, offset: Int, prefix: String = PREFIX): List<Track> =
        (offset until offset + size).map { index ->
            val artist = "Artist ${(index / 50) + 1}"
            val album = "Album ${(index / 12) + 1}"
            Track(
                id = TrackId("$prefix-t-$index"),
                recordingId = RecordingId("mbid:$prefix-t-$index"),
                providerId = ProviderId(prefix),
                providerAccountId = ProviderAccountId(prefix),
                providerTrackId = "$prefix-t-$index",
                title = "Track $index",
                artist = Artist(ArtistId("$prefix-a-${index / 50}"), artist),
                album = Album(
                    AlbumId("$prefix-al-${index / 12}"),
                    album,
                    Artist(ArtistId("$prefix-a-${index / 50}"), artist),
                    1990 + (index % 35),
                ),
                durationMs = 120_000L + (index % 300) * 1000,
                artworkUrl = null,
                artworkId = "$prefix-cv-${index / 12}",
                streamUri = null,
            )
        }

    /** Materialise a full in-memory library graph for the sync engine's writer contract. */
    fun graph(tracks: List<Track>, accountId: String, runId: String? = null) =
        Graph(
            artists = tracks.mapNotNull { it.artistEntity() }.distinctBy { it.id },
            albums = tracks.mapNotNull { it.albumEntity() }.distinctBy { it.id },
            recordings = tracks.map { it.recordingEntity() },
            sources = tracks.map { it.sourceEntity(accountId, runId) },
        )

    data class Graph(
        val artists: List<ArtistEntity>,
        val albums: List<AlbumEntity>,
        val recordings: List<RecordingEntity>,
        val sources: List<TrackSourceEntity>,
    )
}

/** A [MusicProvider] backed by [LibraryFixtures] for the sync engine's matrix tests. */
class FixtureProvider(
    private val totalTracks: Int,
    private val pageSize: Int = 200,
    private val prefix: String = LibraryFixtures.PREFIX,
) : MusicProvider {
    override val id = ProviderId(prefix)
    override val accountId = ProviderAccountId(prefix)
    override val displayName = "Fixture"
    override val capabilities = ProviderCapabilities()
    private val _connection = MutableStateFlow(ProviderConnection.Offline)
    override val connection = _connection.asStateFlow()

    override suspend fun albums(page: PageRequest): ProviderResult<ProviderPage<Album>> = ProviderResult.Success(
        ProviderPage(emptyList(), nextCursor = null, stableSortKey = "name,id"),
    )

    override suspend fun tracks(albumId: String?, page: PageRequest): ProviderResult<ProviderPage<Track>> {
        val offset = page.cursor?.value?.toIntOrNull()?.coerceAtLeast(0) ?: 0
        val full = LibraryFixtures.page(pageSize, offset, prefix)
        val items: List<Track> = if (offset + full.size <= totalTracks) {
            full
        } else {
            full.take(totalTracks - offset)
        }
        val received = items.size
        val next = if (offset + received < totalTracks) PageCursor((offset + received).toString()) else null
        return ProviderResult.Success(ProviderPage(items, nextCursor = next, stableSortKey = "id"))
    }

    override suspend fun search(query: String, page: PageRequest): ProviderResult<ProviderPage<Track>> = tracks(null, page)

    override suspend fun streamUri(trackId: TrackId): ProviderResult<String> = ProviderResult.Success("https://fixture.invalid/${trackId.value}")
}