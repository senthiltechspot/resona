package app.resona.server.metadata

import app.resona.server.shared.ServerTrack
import app.resona.server.shared.TrackKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Finds a thumbnail for a video that has no embedded artwork, in this order:
 *
 * 1. a YouTube video id in the file name (`Title [dQw4w9WgXcQ].mp4`, yt-dlp's default) → its thumbnail;
 * 2. a YouTube search for the title (Data API when `RESONA_YOUTUBE_API_KEY` is set, otherwise the
 *    public results page) → the thumbnail of a result whose title matches the file's;
 * 3. a frame from the video itself, when `ffmpeg` is installed.
 *
 * Set `RESONA_YOUTUBE_THUMBNAILS=0` to never contact YouTube. Players also capture a frame in the
 * browser and upload it when the server has none (see `PUT /api/thumbnails`).
 */
class VideoThumbnails(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .build(),
    private val youTubeApi: YouTubeClient = YouTubeClient(client),
    private val ffmpegPath: () -> String = { ToolPaths.ffmpeg },
    private val youTubeEnabled: Boolean = System.getenv("RESONA_YOUTUBE_THUMBNAILS")?.trim() != "0",
) {

    data class Image(val bytes: ByteArray, val mimeType: String, val source: String)

    suspend fun find(track: ServerTrack): Image? {
        if (youTubeEnabled) {
            val id = videoIdFromName(File(track.path).name) ?: searchYouTube(searchQuery(track))
            if (id != null) fetchYouTubeThumbnail(id)?.let { return Image(it, "image/jpeg", "youtube") }
        }
        if (track.kind == TrackKind.LOCAL) frameWithFfmpeg(File(track.path), track.durationMs)?.let { return Image(it, "image/jpeg", "frame") }
        return null
    }

    private suspend fun searchYouTube(query: String): String? {
        if (!worthSearching(query)) return null
        youTubeApi.search(query, "")?.let { m -> if (m.title == null || matches(query, m.title)) return m.videoId }
        return withContext(Dispatchers.IO) {
            val url = "https://www.youtube.com/results".toHttpUrl().newBuilder().addQueryParameter("search_query", query).build()
            val request = Request.Builder().url(url)
                .header("User-Agent", "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130 Safari/537.36")
                .header("Accept-Language", "en")
                .build()
            val html = runCatching {
                client.newCall(request).execute().use { r -> if (!r.isSuccessful) null else r.body?.string() }
            }.getOrNull() ?: return@withContext null
            // Only a result whose title resembles the file's: a personal "Holiday.mp4" must not get
            // a stranger's video thumbnail.
            videoResults(html).take(5).firstOrNull { (_, title) -> matches(query, title) }?.first
        }
    }

    private suspend fun fetchYouTubeThumbnail(id: String): ByteArray? = withContext(Dispatchers.IO) {
        for (name in listOf("maxresdefault", "hqdefault")) {
            val bytes = runCatching {
                client.newCall(Request.Builder().url("https://i.ytimg.com/vi/$id/$name.jpg").build()).execute()
                    .use { r -> if (r.isSuccessful) r.body?.bytes() else null }
            }.getOrNull()
            // YouTube answers missing sizes with a tiny grey placeholder; skip those.
            if (bytes != null && bytes.size > 4_000 && isJpeg(bytes)) return@withContext bytes
        }
        null
    }

    private suspend fun frameWithFfmpeg(file: File, durationMs: Long): ByteArray? = withContext(Dispatchers.IO) {
        if (!file.isFile) return@withContext null
        // 10% in skips black intros and title cards; capped so long videos don't seek far.
        val atSeconds = if (durationMs > 0) (durationMs / 1000.0 * 0.1).coerceIn(1.0, 60.0) else 5.0
        runCatching {
            val process = ProcessBuilder(
                ffmpegPath(), "-hide_banner", "-loglevel", "error", "-ss", "%.2f".format(java.util.Locale.ROOT, atSeconds),
                "-i", file.absolutePath, "-frames:v", "1", "-vf", "scale=640:-2", "-q:v", "4", "-f", "image2", "-c:v", "mjpeg", "pipe:1",
            ).redirectError(ProcessBuilder.Redirect.DISCARD).start()
            val bytes = process.inputStream.use { it.readBytes() }
            if (!process.waitFor(30, TimeUnit.SECONDS)) { process.destroyForcibly(); return@runCatching null }
            bytes.takeIf { process.exitValue() == 0 && it.size > 1_000 && isJpeg(it) }
        }.getOrNull()
    }

    companion object {
        private val ID_IN_NAME = Regex("""\[([A-Za-z0-9_-]{11})]""")
        private val RESULT = Regex(""""videoRenderer":\{"videoId":"([A-Za-z0-9_-]{11})".{0,4000}?"title":\{"runs":\[\{"text":"((?:[^"\\]|\\.)*)"""")
        private val WORD = Regex("""[\p{L}\p{N}]+""")

        fun videoIdFromName(name: String): String? = ID_IN_NAME.find(name)?.groupValues?.get(1)

        /** Videos in a YouTube results page as (id, title), in order (ads and channels are skipped). */
        fun videoResults(html: String): List<Pair<String, String>> =
            RESULT.findAll(html).map { it.groupValues[1] to unescape(it.groupValues[2]) }.toList()

        /**
         * Whether a YouTube title is the same video as the file: most of the file title's words
         * (3+ letters, ignoring "video", "song", "official"…) must appear in it.
         */
        fun matches(query: String, title: String): Boolean {
            val want = words(query)
            if (want.isEmpty()) return false
            val have = words(title)
            return want.count { it in have } * 100 / want.size >= 70
        }

        /**
         * Only titles that look like a YouTube download are searched: yt-dlp's full-width `｜`/`⧸`,
         * typical upload words, or a long specific title. "Holiday 2024.mp4" is never searched.
         */
        fun worthSearching(query: String): Boolean =
            DOWNLOAD_HINT.containsMatchIn(query) || words(query).size >= 5

        private val DOWNLOAD_HINT = Regex("""[｜⧸]|\((official|full)\b|\b(video song|lyric(al)? video|music video|full video|official (video|trailer|audio)|trailer)\b""", RegexOption.IGNORE_CASE)

        private fun words(text: String): Set<String> =
            WORD.findAll(text.lowercase()).map { it.value }.filter { it.length >= 3 && it !in NOISE }.toSet()

        private val NOISE = setOf("video", "song", "songs", "official", "full", "lyric", "lyrics", "music", "audio", "the", "and", "feat", "with")

        private fun unescape(s: String) = s.replace("\\u0026", "&").replace("\\\"", "\"").replace("\\/", "/").replace("\\\\", "\\")

        /** Title as YouTube shows it: downloads replace `|` with a full-width bar and drop the id. */
        fun searchQuery(track: ServerTrack): String {
            val title = track.title.replace('｜', '|').replace('⧸', '/').replace(ID_IN_NAME, "").trim()
            val artist = track.artistName.takeUnless { it.isBlank() || it.equals("Unknown artist", ignoreCase = true) }
            return if (artist == null || title.contains(artist, ignoreCase = true)) title else "$artist $title"
        }

        fun isJpeg(b: ByteArray) = b.size > 3 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte()
    }
}
