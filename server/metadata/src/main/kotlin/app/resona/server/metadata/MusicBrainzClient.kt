package app.resona.server.metadata

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * MusicBrainz search (recording → recording id; release → cover art) using the public,
 * unauthenticated Web API. Sends a descriptive `User-Agent` and respects the 1 req/sec rate
 * limit required by `docs.musicbrainz.org` client guidelines.
 */
class MusicBrainzClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .build(),
    private val minIntervalMs: Long = 1_100L,
) {

    data class Match(val recordingMbid: String?, val coverArtUrl: String?)

    private val rateLock = Mutex()
    private var lastCallMs = 0L

    /** Best-effort: recording mbid from the recording search, cover art URL from the release search. */
    suspend fun searchAsync(title: String, artist: String?): Match? {
        val mbid = recordingMbid(title, artist)
        val coverUrl = if (!artist.isNullOrBlank() && artist != "Unknown artist") coverArtUrl(title, artist) else null
        return if (mbid == null && coverUrl == null) null else Match(mbid, coverUrl)
    }

    private suspend fun recordingMbid(title: String, artist: String?): String? {
        val query = buildList {
            add("recording:\"${title.trim().replace("\"", "")}\"")
            artist?.takeIf { it.isNotBlank() && it != "Unknown artist" }
                ?.let { add("artist:\"${it.trim().replace("\"", "")}\"") }
        }.joinToString(" AND ")
        val url = "https://musicbrainz.org/ws/2/recording/".toHttpUrl().newBuilder()
            .addQueryParameter("query", query)
            .addQueryParameter("fmt", "json")
            .addQueryParameter("limit", "1")
            .build()
            .toString()
        val recordings = getJsonArray(url, "recordings") ?: return null
        return recordings.firstOrNull()?.jsonObject?.get("id")?.jsonPrimitive?.contentOrNull
    }

    private suspend fun coverArtUrl(title: String, artist: String): String? {
        val query = "type:album AND artist:\"${artist.trim().replace("\"", "")}\" AND release:\"${title.trim().replace("\"", "")}\""
        val url = "https://musicbrainz.org/ws/2/release/".toHttpUrl().newBuilder()
            .addQueryParameter("query", query)
            .addQueryParameter("fmt", "json")
            .addQueryParameter("limit", "1")
            .build()
            .toString()
        val releases = getJsonArray(url, "releases") ?: return null
        val release = releases.firstOrNull()?.jsonObject ?: return null
        val releaseId = release["id"]?.jsonPrimitive?.contentOrNull
        if (releaseId != null) return "https://coverartarchive.org/release/$releaseId/front"
        val rgId = release["release-group"]?.jsonObject?.get("id")?.jsonPrimitive?.contentOrNull
        if (rgId != null) return "https://coverartarchive.org/release-group/$rgId/front"
        return null
    }

    private suspend fun getJsonArray(url: String, key: String): List<JsonElement>? = rateLock.withLock {
        val elapsed = System.currentTimeMillis() - lastCallMs
        if (elapsed in 0 until minIntervalMs) delay(minIntervalMs - elapsed)
        lastCallMs = System.currentTimeMillis()
        withContext(Dispatchers.IO) {
            val req = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
            val body = client.newCall(req).execute()
                .use { response -> if (!response.isSuccessful) return@withContext null; response.body?.string() }
            try {
                val root = Json.parseToJsonElement(body ?: return@withContext null).jsonObject
                root[key]?.jsonArray
            } catch (_: Exception) {
                null
            }
        }
    }

    private companion object {
        const val USER_AGENT = "ResonaServer/0.1 (https://resona.senthiltechspot.in)"
    }
}
