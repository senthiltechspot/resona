package app.resona.metadata

import app.resona.core.provider.LyricKind
import app.resona.core.provider.TimedLyricLine
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/**
 * Synced lyrics from LRCLIB (lrclib.net) — an open, unauthenticated community database. A fallback
 * for any track whose own provider has no lyrics (a bare file store, a server without the lyrics
 * extension). It sends the track's artist/title/album to a third party, so it is gated on the
 * `onlineLyrics` setting.
 */
class LrcLibLyrics(
    baseUrl: String = "https://lrclib.net",
    httpClient: OkHttpClient? = null,
) {
    private val base = baseUrl.trimEnd('/')
    private val http: OkHttpClient = httpClient ?: OkHttpClient.Builder()
        .callTimeout(10, TimeUnit.SECONDS)
        .build()

    /** Best available lyrics for the track, or an empty list on any miss/error. */
    suspend fun lookup(
        artist: String?,
        title: String?,
        album: String? = null,
        durationMs: Long? = null,
    ): List<TimedLyricLine> {
        if (artist.isNullOrBlank() || title.isNullOrBlank()) return emptyList()
        return withContext(Dispatchers.IO) {
            try {
                exactGet(artist, title, album, durationMs).takeIf { it.isNotEmpty() }
                    ?: searchFirst(artist, title)
            } catch (c: CancellationException) {
                throw c
            } catch (_: Throwable) {
                emptyList()
            }
        }
    }

    private fun exactGet(artist: String, title: String, album: String?, durationMs: Long?): List<TimedLyricLine> {
        val url = "$base/api/get".toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("artist_name", artist)
            ?.addQueryParameter("track_name", title)
            ?.apply {
                if (!album.isNullOrBlank()) addQueryParameter("album_name", album)
                if (durationMs != null && durationMs > 0) addQueryParameter("duration", (durationMs / 1000).toString())
            }
            ?.build()?.toString() ?: return emptyList()
        val body = request(url) ?: return emptyList()
        return runCatching { parse(JSONObject(body)) }.getOrDefault(emptyList())
    }

    private fun searchFirst(artist: String, title: String): List<TimedLyricLine> {
        val url = "$base/api/search".toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("artist_name", artist)
            ?.addQueryParameter("track_name", title)
            ?.build()?.toString() ?: return emptyList()
        val body = request(url) ?: return emptyList()
        val arr = runCatching { JSONArray(body) }.getOrNull() ?: return emptyList()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            parse(obj).takeIf { it.isNotEmpty() }?.let { return it }
        }
        return emptyList()
    }

    private fun request(url: String): String? =
        http.newCall(Request.Builder().url(url).header("User-Agent", "Resona").build())
            .execute().use { resp -> if (resp.isSuccessful) resp.body?.string() else null }

    private fun parse(obj: JSONObject): List<TimedLyricLine> {
        obj.optString("syncedLyrics").takeIf { it.isNotBlank() }?.let { return parseLrc(it) }
        val plain = obj.optString("plainLyrics").takeIf { it.isNotBlank() } ?: return emptyList()
        return plain.split('\n').map { TimedLyricLine(LyricKind.Plain, null, it.trimEnd()) }
    }

    private fun parseLrc(lrc: String): List<TimedLyricLine> {
        val tag = Regex("""\[(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?]""")
        val out = ArrayList<TimedLyricLine>()
        for (raw in lrc.split('\n')) {
            val matches = tag.findAll(raw).toList()
            if (matches.isEmpty()) continue
            val text = raw.substring(matches.last().range.last + 1).trim()
            for (m in matches) {
                val (mm, ss, frac) = m.destructured
                val ms = mm.toLong() * 60_000 + ss.toLong() * 1_000 +
                    frac.ifBlank { "0" }.padEnd(3, '0').take(3).toLong()
                out += TimedLyricLine(LyricKind.Synced, ms, text)
            }
        }
        return out.sortedBy { it.startMs ?: 0 }
    }
}
