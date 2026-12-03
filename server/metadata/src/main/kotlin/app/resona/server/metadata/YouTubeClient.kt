package app.resona.server.metadata

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlinx.serialization.json.*

/**
 * YouTube auto-match: "artist - title" → best matching video id + thumbnail URL.
 *
 * Uses the public YouTube Data API v3 when `RESONA_YOUTUBE_API_KEY` is set in the server
 * environment (documented in README/ADR-003); returns null otherwise — auto-match is a
 * best-effort automation, never a hard requirement.
 */
class YouTubeClient(private val client: OkHttpClient = OkHttpClient()) {

    data class Match(val videoId: String, val thumbnailUrl: String?, val title: String? = null)

    suspend fun search(title: String, artist: String): Match? = withContext(Dispatchers.IO) {
        val key = System.getenv("RESONA_YOUTUBE_API_KEY")?.takeIf { it.isNotBlank() } ?: return@withContext null
        val query = if (artist.isBlank() || artist == "Unknown artist") title else "$artist - $title"
        val encoded = java.net.URLEncoder.encode(query, "UTF-8")
        val url = "https://www.googleapis.com/youtube/v3/search?part=snippet&type=video&maxResults=5&q=$encoded&key=$key"
        val body = client.newCall(Request.Builder().url(url).build()).execute()
            .use { response -> if (!response.isSuccessful) return@withContext null; response.body?.string() }
            ?: return@withContext null
        val obj = try { Json.parseToJsonElement(body).jsonObject } catch (_: Exception) { return@withContext null }
        val item = obj["items"]?.jsonArray?.firstOrNull()?.jsonObject ?: return@withContext null
        val videoId = item["id"]?.jsonObject?.get("videoId")?.jsonPrimitive?.contentOrNull ?: return@withContext null
        val thumbnail = item["snippet"]?.jsonObject?.get("thumbnails")?.jsonObject?.get("medium")?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull
        val title = item["snippet"]?.jsonObject?.get("title")?.jsonPrimitive?.contentOrNull
        if (videoId == null) null else Match(videoId, thumbnail, title)
    }
}
