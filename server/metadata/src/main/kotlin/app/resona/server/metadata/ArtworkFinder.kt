package app.resona.server.metadata

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Manual artwork search for the dashboard: album covers from MusicBrainz / Cover Art Archive and
 * thumbnails from YouTube. Candidates are identified by (source, id), never by a URL, and images
 * are fetched by the server from those two hosts only, so the picker can't be used to make the
 * server fetch arbitrary addresses.
 */
class ArtworkFinder(
    private val musicBrainz: MusicBrainzClient = MusicBrainzClient(),
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .build(),
    private val youTubeEnabled: Boolean = System.getenv("RESONA_YOUTUBE_THUMBNAILS")?.trim() != "0",
) {

    data class Candidate(val source: String, val id: String, val title: String, val subtitle: String?)

    suspend fun search(title: String, artist: String?, album: String?, includeYouTube: Boolean): List<Candidate> {
        fun same(a: String?, b: String?) = a != null && b != null && a.trim().equals(b.trim(), ignoreCase = true)
        // The song's own albums first, then its artist's other releases, then compilations.
        val covers = runCatching { musicBrainz.searchReleases(title, artist, album) }.getOrDefault(emptyList()).sortedBy {
            when {
                same(it.artist, artist) && same(it.title, album) -> 0
                same(it.artist, artist) -> 1
                else -> 2
            }
        }.map {
            Candidate(SOURCE_COVER_ART, it.id, it.title, listOfNotNull(it.artist, it.date?.take(4)).joinToString(" · ").ifBlank { null })
        }
        val videos = if (includeYouTube && youTubeEnabled) youTube(listOfNotNull(artist?.takeIf { it != "Unknown artist" }, title).joinToString(" ")) else emptyList()
        return covers + videos
    }

    /** A small image for the picker. */
    suspend fun preview(source: String, id: String): ByteArray? = when {
        source == SOURCE_COVER_ART && UUID.matches(id) -> fetch("https://coverartarchive.org/release/$id/front-250")
        source == SOURCE_YOUTUBE && YT_ID.matches(id) -> fetch("https://i.ytimg.com/vi/$id/mqdefault.jpg")
        else -> null
    }

    /** The image to keep as a track's artwork. */
    suspend fun full(source: String, id: String): ByteArray? = when {
        source == SOURCE_COVER_ART && UUID.matches(id) -> fetch("https://coverartarchive.org/release/$id/front-500") ?: fetch("https://coverartarchive.org/release/$id/front")
        source == SOURCE_YOUTUBE && YT_ID.matches(id) -> fetch("https://i.ytimg.com/vi/$id/maxresdefault.jpg", minBytes = 4_000) ?: fetch("https://i.ytimg.com/vi/$id/hqdefault.jpg")
        else -> null
    }

    private suspend fun youTube(query: String): List<Candidate> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        val url = "https://www.youtube.com/results".toHttpUrl().newBuilder().addQueryParameter("search_query", query).build()
        val html = runCatching {
            client.newCall(
                Request.Builder().url(url)
                    .header("User-Agent", "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130 Safari/537.36")
                    .header("Accept-Language", "en").build(),
            ).execute().use { r -> if (r.isSuccessful) r.body?.string() else null }
        }.getOrNull() ?: return@withContext emptyList()
        VideoThumbnails.videoResults(html).distinctBy { it.first }.take(8).map { (id, title) -> Candidate(SOURCE_YOUTUBE, id, title, "YouTube") }
    }

    private suspend fun fetch(url: String, minBytes: Int = 500): ByteArray? = withContext(Dispatchers.IO) {
        runCatching {
            client.newCall(Request.Builder().url(url).build()).execute().use { r ->
                val b = if (r.isSuccessful) r.body?.bytes() else null
                b?.takeIf { it.size >= minBytes && imageMime(it) != null }
            }
        }.getOrNull()
    }

    companion object {
        const val SOURCE_COVER_ART = "coverart"
        const val SOURCE_YOUTUBE = "youtube"
        private val UUID = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")
        private val YT_ID = Regex("^[A-Za-z0-9_-]{11}$")

        fun imageMime(b: ByteArray): String? = when {
            b.size > 3 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() -> "image/jpeg"
            b.size > 8 && b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte() && b[2] == 'N'.code.toByte() -> "image/png"
            b.size > 12 && String(b, 0, 4, Charsets.ISO_8859_1) == "RIFF" && String(b, 8, 4, Charsets.ISO_8859_1) == "WEBP" -> "image/webp"
            else -> null
        }
    }
}
