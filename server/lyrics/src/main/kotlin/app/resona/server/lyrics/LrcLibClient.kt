package app.resona.server.lyrics

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlin.math.abs

/**
 * [LrcLib](https://lrclib.net) client — public, unauthenticated lyrics API (synced + plain).
 * No authentication, no keys; zero runtime configuration.
 *
 * Titles coming from YouTube carry noise ("(Official Music Video)", "| Label"), so every lookup
 * tries the cleaned title first and the raw one last. Matches are ranked by duration proximity,
 * then synced-over-plain ([Candidate.hasSynced]).
 */
class LrcLibClient(
    private val client: OkHttpClient = OkHttpClient(),
    private val baseUrl: String = "https://lrclib.net",
) {

    data class Lyrics(val synced: String, val plain: String)

    data class Candidate(
        val id: Long,
        val trackName: String,
        val artistName: String,
        val albumName: String,
        val durationSeconds: Double?,
        val instrumental: Boolean,
        val synced: String,
        val plain: String,
    ) {
        val hasSynced: Boolean get() = synced.isNotBlank()
        val hasText: Boolean get() = synced.isNotBlank() || plain.isNotBlank()
    }

    /** Best match for a track, preferring synced lyrics. */
    suspend fun findBest(title: String, artist: String, durationMs: Long? = null): Lyrics? {
        val best = candidates(title, artist, durationMs).firstOrNull { it.hasText } ?: return null
        return Lyrics(best.synced, best.plain)
    }

    /** Every usable match, best first. Stops querying once a synced answer is found. */
    suspend fun candidates(title: String, artist: String, durationMs: Long? = null): List<Candidate> {
        val cleanTitle = TitleCleaner.cleanTitle(title)
        val cleanArtist = TitleCleaner.cleanArtist(artist)
        val queries = LinkedHashSet<Map<String, String>>()
        if (cleanTitle.isNotBlank() && cleanArtist.isNotBlank()) {
            queries += mapOf("artist_name" to cleanArtist, "track_name" to cleanTitle)
            queries += mapOf("q" to "$cleanTitle $cleanArtist")
        }
        if (cleanTitle.isNotBlank()) queries += mapOf("q" to cleanTitle)
        if (cleanTitle != title.trim() || cleanArtist != artist.trim()) {
            queries += mapOf("artist_name" to artist.trim(), "track_name" to title.trim())
        }
        val found = LinkedHashMap<Long, Candidate>()
        for ((position, query) in queries.withIndex()) {
            for (candidate in searchQuery(query)) found.putIfAbsent(candidate.id, candidate)
            if (found.values.any { it.hasSynced }) break
            // The precise artist+title query already returned usable text: accept it instead of
            // spending extra requests on broader queries.
            if (position == 0 && found.isNotEmpty()) break
        }
        return found.values.sortedWith(
            compareBy<Candidate> { durationDistance(it, durationMs) }
                .thenBy { if (it.hasSynced) 0 else 1 },
        ).take(20)
    }

    /** Fetch one candidate by its LrcLib id (used when the user picks a search result). */
    suspend fun byId(id: Long): Candidate? = withContext(Dispatchers.IO) {
        val url = "$baseUrl/api/get/$id".toHttpUrlOrNull() ?: return@withContext null
        val body = fetch(url.toString()) ?: return@withContext null
        runCatching { Json.parseToJsonElement(body).jsonObject.toCandidateOrNull() }.getOrNull()
    }

    private suspend fun searchQuery(params: Map<String, String>): List<Candidate> = withContext(Dispatchers.IO) {
        val url = "$baseUrl/api/search".toHttpUrlOrNull()?.newBuilder()?.apply {
            params.forEach { (key, value) -> addQueryParameter(key, value) }
        }?.build() ?: return@withContext emptyList()
        val body = fetch(url.toString()) ?: return@withContext emptyList()
        val array = runCatching { Json.parseToJsonElement(body).jsonArray }.getOrNull()
            ?: return@withContext emptyList()
        array.take(50).mapNotNull { entry ->
            runCatching { entry.jsonObject.toCandidateOrNull() }.getOrNull()
        }
    }

    private fun fetch(url: String): String? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .build()
        return client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            response.body?.string()
        }
    }

    private fun durationDistance(candidate: Candidate, durationMs: Long?): Double {
        val seconds = candidate.durationSeconds ?: return Double.MAX_VALUE
        val expected = durationMs?.takeIf { it > 0 }?.div(1000.0) ?: return 0.0
        return abs(seconds - expected)
    }

    private fun JsonObject.toCandidateOrNull(): Candidate? {
        val id = (this["id"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull() ?: return null
        val synced = (this["syncedLyrics"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        val plain = (this["lyrics"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        if (synced.isBlank() && plain.isBlank()) return null
        return Candidate(
            id = id,
            trackName = (this["trackName"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
            artistName = (this["artistName"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
            albumName = (this["albumName"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
            durationSeconds = (this["duration"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull(),
            instrumental = (this["instrumental"] as? JsonPrimitive)?.booleanOrNull ?: false,
            synced = synced,
            plain = plain,
        )
    }

    private companion object {
        const val USER_AGENT = "Resona/0.1 (https://github.com/senthiltechspot/resona)"
    }
}
