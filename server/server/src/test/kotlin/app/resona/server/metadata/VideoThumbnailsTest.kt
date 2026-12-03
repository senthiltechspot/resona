package app.resona.server.metadata

import app.resona.server.shared.ServerTrack
import app.resona.server.shared.TrackKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VideoThumbnailsTest {

    private fun video(title: String, artist: String = "Unknown artist") = ServerTrack(
        id = "track:local:/v/$title.mp4", path = "/v/$title.mp4", kind = TrackKind.LOCAL, artistId = "a", artistName = artist,
        albumId = null, albumTitle = null, title = title, durationMs = 200_000, sizeBytes = 1, mimeType = "video/mp4",
        codec = null, year = null, addedAtMs = 0,
    )

    @Test
    fun `finds a YouTube id that yt-dlp put in the file name`() {
        assertEquals("dQw4w9WgXcQ", VideoThumbnails.videoIdFromName("Never Gonna Give You Up [dQw4w9WgXcQ].mp4"))
        assertNull(VideoThumbnails.videoIdFromName("Holiday 2024 [family].mp4"))
        assertNull(VideoThumbnails.videoIdFromName("Concert.mp4"))
    }

    @Test
    fun `reads videos and their titles from a results page`() {
        val html = """{"adSlotRenderer":{"x":1},"channelRenderer":{"channelId":"UCxxxxxxxx"},""" +
            """"videoRenderer":{"videoId":"5WsUIeNAtbM","thumbnail":{"thumbnails":[]},"title":{"runs":[{"text":"Manasilaayo Video | Vettaiyan \u0026 Rajinikanth"}]}},""" +
            """"videoRenderer":{"videoId":"AiD6SOOBKZI","title":{"runs":[{"text":"Something else"}]}}"""
        assertEquals(
            listOf("5WsUIeNAtbM" to "Manasilaayo Video | Vettaiyan & Rajinikanth", "AiD6SOOBKZI" to "Something else"),
            VideoThumbnails.videoResults(html),
        )
        assertEquals(emptyList(), VideoThumbnails.videoResults("<html>consent</html>"))
    }

    @Test
    fun `only a result with a matching title is used`() {
        assertTrue(VideoThumbnails.matches("Manasilaayo Video | Vettaiyan | Rajinikanth", "Manasilaayo - Video Song | Vettaiyan | Rajinikanth | Anirudh"))
        assertFalse(VideoThumbnails.matches("Holiday clip 2024", "Best Holiday Songs Playlist"))
        assertFalse(VideoThumbnails.matches("Video", "Any video"))
    }

    @Test
    fun `only titles that look like YouTube downloads are searched`() {
        assertTrue(VideoThumbnails.worthSearching("Manasilaayo Video ｜ Vettaiyan ｜ Rajinikanth"))
        assertTrue(VideoThumbnails.worthSearching("Kesariya - Official Video"))
        assertTrue(VideoThumbnails.worthSearching("Naa Ready Video Song"))
        assertFalse(VideoThumbnails.worthSearching("Holiday clip 2024"))
        assertFalse(VideoThumbnails.worthSearching("IMG_4821"))
        assertFalse(VideoThumbnails.worthSearching("Birthday party at home"))
    }

    @Test
    fun `search query undoes download-safe characters and skips unknown artists`() {
        assertEquals(
            "Manasilaayo Video | Vettaiyan | Rajinikanth",
            VideoThumbnails.searchQuery(video("Manasilaayo Video ｜ Vettaiyan ｜ Rajinikanth")),
        )
        assertEquals("LEO - Naa Ready 8K/4K Video Song", VideoThumbnails.searchQuery(video("LEO - Naa Ready 8K⧸4K Video Song")))
        assertEquals("Anirudh Aravindh", VideoThumbnails.searchQuery(video("Aravindh", "Anirudh")))
        assertEquals("Anirudh - Aravindh", VideoThumbnails.searchQuery(video("Anirudh - Aravindh", "Anirudh")))
    }
}
