package app.resona.core.provider.filetree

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
import app.resona.core.provider.Capability
import app.resona.core.provider.PageCursor
import app.resona.core.provider.PageRequest
import app.resona.core.provider.ProviderCapabilities
import app.resona.core.provider.ProviderConnection
import app.resona.core.provider.ProviderFailure
import app.resona.core.provider.ProviderPage
import app.resona.core.provider.ProviderResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Turns any [FileSource] (local folder, WebDAV, SMB, cloud drive) into a music library by walking
 * the tree once, reading tags, and serving browse/search from the in-memory index that produces.
 *
 * There is no server-side playlist, favourite or lyric state in a file store, so this provider is
 * deliberately just [ArtistProvider] on top of the core surface. Sidecar `.lrc` lyrics and M3U
 * playlist import can be layered on later without changing this class.
 */
class FileTreeLibraryProvider(
    private val source: FileSource,
    private val tagReader: TagReader,
    override val accountId: ProviderAccountId,
    override val displayName: String,
    override val id: ProviderId = ProviderId("filetree"),
    /** Directory recursion cap, so a symlink loop or a pathological tree can't run forever. */
    private val maxDepth: Int = 12,
    private val scanBudgetMs: Long = 120_000,
) : app.resona.core.provider.MusicProvider, ArtistProvider {

    private val _connection = kotlinx.coroutines.flow.MutableStateFlow(ProviderConnection.Offline)
    override val connection = _connection

    override val capabilities = ProviderCapabilities(
        browse = Capability.Supported,
        search = Capability.Supported,
        playlists = Capability.Unsupported,
        playlistWrite = Capability.Unsupported,
        favorites = Capability.Unsupported,
        lyrics = Capability.Unsupported,
        downloads = Capability.Supported,
        transcoding = Capability.Unsupported,
        scrobbling = Capability.Unsupported,
        changeFeed = Capability.Unsupported,
    )

    // --- index ---------------------------------------------------------------------------------

    private val scanLock = Mutex()
    @Volatile private var tracks: List<Track>? = null
    /** trackId -> file node id, so streamUri can resolve without re-walking. */
    private val nodeByTrack = HashMap<String, String>()

    /** Walk the tree, read tags, build the track index. Cached after the first successful scan. */
    suspend fun scan(force: Boolean = false): ProviderResult<Unit> = scanLock.withLock {
        if (tracks != null && !force) return@withLock ProviderResult.Success(Unit)
        val collected = ArrayList<Track>()
        val nodes = ArrayList<Pair<Track, String>>()
        val outcome = try {
            withTimeoutOrNull(scanBudgetMs) {
                walk(source.rootId, 0, emptyList()) { node, ancestors ->
                    val tags = tagReader.read(source, node)
                    val track = buildTrack(node, tags, ancestors)
                    collected += track
                    nodes += track to node.id
                }
            } ?: return@withLock partialOrFailure(collected, nodes)
            null
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            t
        }
        if (outcome != null && collected.isEmpty()) {
            _connection.value = ProviderConnection.Offline
            return@withLock ProviderResult.Failure(ProviderFailure.Unavailable)
        }
        commit(collected, nodes)
        ProviderResult.Success(Unit)
    }

    private fun partialOrFailure(collected: List<Track>, nodes: List<Pair<Track, String>>): ProviderResult<Unit> {
        if (collected.isEmpty()) return ProviderResult.Failure(ProviderFailure.Unavailable)
        commit(collected, nodes)
        return ProviderResult.Success(Unit)
    }

    private fun commit(collected: List<Track>, nodes: List<Pair<Track, String>>) {
        nodeByTrack.clear()
        nodes.forEach { (t, nodeId) -> nodeByTrack[t.id.value] = nodeId }
        tracks = collected.sortedWith(
            compareBy({ it.album?.title?.lowercase() ?: "~" }, { it.title.lowercase() }),
        )
        _connection.value = ProviderConnection.Connected
    }

    private suspend fun walk(
        nodeId: String,
        depth: Int,
        ancestors: List<String>,
        onAudio: suspend (FileNode, List<String>) -> Unit,
    ) {
        if (depth > maxDepth) return
        val children = runCatching { source.children(nodeId) }.getOrDefault(emptyList())
        for (child in children) {
            if (child.isDirectory) {
                walk(child.id, depth + 1, ancestors + child.name, onAudio)
            } else if (child.name.substringAfterLast('.', "").lowercase() in AUDIO_EXTENSIONS) {
                runCatching { onAudio(child, ancestors) }
            }
        }
    }

    private fun buildTrack(node: FileNode, tags: AudioTags?, ancestors: List<String>): Track {
        // Fall back to the folder layout (…/Artist/Album/07 Title.flac) when tags are missing.
        val pathAlbum = ancestors.lastOrNull()?.takeIf { it.isNotBlank() }
        val pathArtist = ancestors.getOrNull(ancestors.size - 2)?.takeIf { it.isNotBlank() }
        val fallbackTitle = node.name.substringBeforeLast('.')
            .replace(Regex("^\\s*\\d{1,3}[\\s._-]+"), "")
            .ifBlank { node.name }
        val artistName = tags?.artist ?: tags?.albumArtist ?: pathArtist ?: "Unknown artist"
        val artist = Artist(ArtistId("artist:${artistName.lowercase()}"), artistName)
        val albumTitle = tags?.album ?: pathAlbum
        val album = albumTitle?.let {
            Album(
                id = AlbumId("album:${it.lowercase()}|${(tags?.albumArtist ?: artistName).lowercase()}"),
                title = it,
                artist = artist,
                year = tags?.year,
            )
        }
        val recording = tags?.musicBrainzTrackId?.takeIf { it.isNotBlank() }
            ?.let { RecordingId("mbid:$it") }
            ?: RecordingId("src:${accountId.value}:${node.id}")
        return Track(
            id = TrackId(node.id),
            recordingId = recording,
            providerId = id,
            providerAccountId = accountId,
            providerTrackId = node.id,
            title = tags?.title ?: fallbackTitle,
            artist = artist,
            album = album,
            durationMs = tags?.durationMs ?: 0,
            artworkUrl = null,
            artworkId = null,
            streamUri = null,
        )
    }

    private suspend fun ensureScanned(): ProviderResult<List<Track>> {
        tracks?.let { return ProviderResult.Success(it) }
        return when (val r = scan()) {
            is ProviderResult.Failure -> r
            is ProviderResult.Success -> ProviderResult.Success(tracks.orEmpty())
        }
    }

    // --- browse -------------------------------------------------------------------------------

    override suspend fun albums(page: PageRequest): ProviderResult<ProviderPage<Album>> {
        val all = when (val r = ensureScanned()) {
            is ProviderResult.Failure -> return r
            is ProviderResult.Success -> r.value
        }
        val albums = all.mapNotNull { it.album }.distinctBy { it.id.value }
            .sortedBy { it.title.lowercase() }
        return ProviderResult.Success(paginate(albums, page, "filetree-albums"))
    }

    override suspend fun tracks(albumId: String?, page: PageRequest): ProviderResult<ProviderPage<Track>> {
        val all = when (val r = ensureScanned()) {
            is ProviderResult.Failure -> return r
            is ProviderResult.Success -> r.value
        }
        val filtered = if (albumId != null) all.filter { it.album?.id?.value == albumId } else all
        return ProviderResult.Success(paginate(filtered, page, "filetree-tracks"))
    }

    override suspend fun search(query: String, page: PageRequest): ProviderResult<ProviderPage<Track>> {
        val all = when (val r = ensureScanned()) {
            is ProviderResult.Failure -> return r
            is ProviderResult.Success -> r.value
        }
        val q = query.trim().lowercase()
        val hits = all.filter {
            it.title.lowercase().contains(q) ||
                it.artist.name.lowercase().contains(q) ||
                (it.album?.title?.lowercase()?.contains(q) == true)
        }
        return ProviderResult.Success(paginate(hits, page, "filetree-search"))
    }

    override suspend fun artistAlbums(artistId: String): ProviderResult<ProviderPage<Album>> {
        val all = when (val r = ensureScanned()) {
            is ProviderResult.Failure -> return r
            is ProviderResult.Success -> r.value
        }
        val albums = all.filter { it.artist.id.value == artistId }.mapNotNull { it.album }
            .distinctBy { it.id.value }.sortedBy { it.year ?: 0 }
        return ProviderResult.Success(ProviderPage(albums, null, "filetree-artist:$artistId"))
    }

    override suspend fun streamUri(trackId: TrackId): ProviderResult<String> {
        if (tracks == null) {
            when (val r = scan()) {
                is ProviderResult.Failure -> return r
                is ProviderResult.Success -> Unit
            }
        }
        val nodeId = nodeByTrack[trackId.value] ?: trackId.value
        return source.playbackUri(nodeId)?.let { ProviderResult.Success(it) }
            ?: ProviderResult.Failure(ProviderFailure.NotFound)
    }

    private fun <T> paginate(items: List<T>, page: PageRequest, key: String): ProviderPage<T> {
        val start = page.cursor?.value?.toIntOrNull()?.coerceIn(0, items.size) ?: 0
        val end = (start + page.size).coerceAtMost(items.size)
        return ProviderPage(
            items = items.subList(start, end),
            nextCursor = if (end < items.size) PageCursor(end.toString()) else null,
            stableSortKey = "$key:$start",
        )
    }
}
