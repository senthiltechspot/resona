package app.resona.core.provider.filetree

import app.resona.core.model.ProviderAccountId
import app.resona.core.provider.PageRequest
import app.resona.core.provider.ProviderResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

private class FakeSource(private val tree: Map<String, List<FileNode>>) : FileSource {
    override val rootId = "root"
    override suspend fun children(nodeId: String) = tree[nodeId].orEmpty()
    override fun playbackUri(nodeId: String) = "file:///music/$nodeId"
    override suspend fun openStream(nodeId: String) = null
}

private class FakeTags(private val byId: Map<String, AudioTags>) : TagReader {
    override suspend fun read(source: FileSource, node: FileNode) = byId[node.id]
}

class FileTreeLibraryProviderTest {

    private fun node(id: String, dir: Boolean = false) =
        FileNode(id = id, name = id, isDirectory = dir)

    @Test
    fun `walks the tree, groups albums and serves search`() = runTest {
        val source = FakeSource(
            mapOf(
                "root" to listOf(node("ArtistA", dir = true), node("loose.mp3")),
                "ArtistA" to listOf(node("AlbumOne", dir = true)),
                "AlbumOne" to listOf(node("1.flac"), node("2.flac"), node("cover.jpg")),
            ),
        )
        val tags = FakeTags(
            mapOf(
                "1.flac" to AudioTags(title = "Opener", artist = "Artist A", album = "Album One", year = 2020, durationMs = 1000),
                "2.flac" to AudioTags(title = "Closer", artist = "Artist A", album = "Album One", year = 2020, durationMs = 2000),
                "loose.mp3" to AudioTags(title = "Stray", artist = "Someone"),
            ),
        )
        val provider = FileTreeLibraryProvider(source, tags, ProviderAccountId("acc"), "Test folder")

        val tracks = (provider.tracks(page = PageRequest(size = 50)) as ProviderResult.Success).value
        assertEquals(3, tracks.items.size)
        assertTrue(tracks.items.any { it.title == "Stray" })

        val albums = (provider.albums(PageRequest()) as ProviderResult.Success).value
        assertEquals(1, albums.items.size)
        assertEquals("Album One", albums.items.first().title)

        val hits = (provider.search("clos", PageRequest()) as ProviderResult.Success).value
        assertEquals(1, hits.items.size)
        assertEquals("Closer", hits.items.first().title)

        val albumTracks = (provider.tracks(albumId = albums.items.first().id.value, page = PageRequest()) as ProviderResult.Success).value
        assertEquals(2, albumTracks.items.size)
    }

    @Test
    fun `streamUri resolves to the file source uri`() = runTest {
        val source = FakeSource(mapOf("root" to listOf(node("song.opus"))))
        val provider = FileTreeLibraryProvider(source, FakeTags(emptyMap()), ProviderAccountId("acc"), "F")
        provider.tracks(page = PageRequest())
        val uri = (provider.streamUri(app.resona.core.model.TrackId("song.opus")) as ProviderResult.Success).value
        assertEquals("file:///music/song.opus", uri)
    }
}
