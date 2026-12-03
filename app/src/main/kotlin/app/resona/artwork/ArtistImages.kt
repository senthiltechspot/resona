package app.resona.artwork

import android.content.Context
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * Best-effort artist photos from Deezer's public, unauthenticated search endpoint, used only when
 * the user turns it on (it sends artist names to a third party, which the rest of the app never
 * does). Results are cached on disk by name so a given artist is looked up at most once.
 */
private val SEPARATORS = arrayOf(",", " & ", " feat.", " feat ", " ft.", " ft ", " x ", " and ")

class ArtistImageResolver(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("resona_artist_images", Context.MODE_PRIVATE)
    private val settings = context.applicationContext.getSharedPreferences("resona_settings", Context.MODE_PRIVATE)

    /** Mirrors AppSettings.artistImagesOnline so the resolver can be provided unconditionally. */
    fun enabled(): Boolean = settings.getBoolean("artist_images_online", true)
    private val http = OkHttpClient.Builder()
        .callTimeout(8, TimeUnit.SECONDS)
        .build()
    private val memory = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** Cached URL for [name], or null if none is cached yet. */
    fun cached(name: String): String? {
        val key = name.trim().lowercase()
        if (key.isEmpty()) return null
        memory[key]?.let { return it.ifEmpty { null } }
        return prefs.getString(key, null)?.also { memory[key] = it }?.ifEmpty { null }
    }

    /** Resolve and cache [name]'s image. Returns null on any failure and remembers the miss. */
    suspend fun resolve(name: String): String? {
        val key = name.trim().lowercase()
        if (key.isEmpty()) return null
        cached(name)?.let { return it }
        if (memory.containsKey(key) || prefs.contains(key)) return null // a remembered miss

        // "A, B, C" / "A & B" / "A feat. B" name the same photo as "A" on Deezer, so fall back to
        // the lead name when the full credit finds nothing.
        val candidates = buildList {
            add(name.trim())
            val lead = name.trim().split(*SEPARATORS).firstOrNull()?.trim()
            if (!lead.isNullOrBlank() && !lead.equals(name.trim(), ignoreCase = true)) add(lead)
        }
        val url = withContext(Dispatchers.IO) {
            candidates.firstNotNullOfOrNull { candidate ->
                runCatching {
                    val request = Request.Builder()
                        .url(
                            "https://api.deezer.com/search/artist?limit=1&q=" +
                                java.net.URLEncoder.encode(candidate, "UTF-8"),
                        )
                        .build()
                    http.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) return@use null
                        val data = JSONObject(response.body?.string().orEmpty())
                            .optJSONArray("data") ?: return@use null
                        if (data.length() == 0) return@use null
                        val artist = data.getJSONObject(0)
                        listOf("picture_xl", "picture_big", "picture_medium")
                            .firstNotNullOfOrNull { artist.optString(it).takeIf { s -> s.isNotBlank() } }
                    }
                }.getOrNull()
            }
        }
        prefs.edit().putString(key, url.orEmpty()).apply()
        memory[key] = url.orEmpty()
        return url
    }
}
