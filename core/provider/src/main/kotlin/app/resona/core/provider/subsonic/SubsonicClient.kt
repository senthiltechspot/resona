package app.resona.core.provider.subsonic

import app.resona.core.provider.ProviderFailure
import app.resona.core.provider.ProviderResult
import app.resona.core.provider.net.HttpOptions
import app.resona.core.provider.net.applyHttpOptions
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Thin transport for the Subsonic / OpenSubsonic REST API. Every call returns a typed
 * [ProviderResult]; transport, HTTP and Subsonic-level errors are mapped to [ProviderFailure].
 * No secret (token, salt, password) is ever placed in a returned message.
 */
class SubsonicClient internal constructor(
    private val credentials: SubsonicCredentials,
    httpClient: OkHttpClient?,
) {
    constructor(credentials: SubsonicCredentials) : this(credentials, null)

    /**
     * SEC-5: a redirect that leaves the credentialed host must not carry auth. This runs per network
     * hop, so it also covers hops OkHttp follows internally.
     */
    private val stripCredentialsOffHost = okhttp3.Interceptor { chain ->
        val request = chain.request()
        if (request.url.host.equals(credentials.host, ignoreCase = true)) {
            chain.proceed(request)
        } else {
            val sanitized = request.url.newBuilder()
                .apply { AUTH_PARAMS.forEach(::removeAllQueryParameters) }
                .build()
            chain.proceed(request.newBuilder().url(sanitized).removeHeader("Authorization").build())
        }
    }

    private val http: OkHttpClient = (httpClient?.newBuilder() ?: OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true))
        .addNetworkInterceptor(stripCredentialsOffHost)
        .applyHttpOptions(
            HttpOptions(
                host = credentials.host,
                allowInsecureTls = credentials.allowInsecureTls,
                extraHeaders = credentials.extraHeaders,
            ),
        )
        .build()

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    fun streamUrl(songId: String, maxBitRate: Int? = null): String =
        buildUrl("stream", buildList {
            add("id" to songId)
            if (maxBitRate != null && maxBitRate > 0) add("maxBitRate" to maxBitRate.toString())
        })

    // In-memory only: avoid re-running salted authentication for every composition and row.
    private val artworkUrls = object : LinkedHashMap<Pair<String, Int?>, String>(512, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<String, Int?>, String>?): Boolean = size > 512
    }

    fun coverArtUrl(coverArtId: String, size: Int? = null): String = synchronized(artworkUrls) {
        artworkUrls.getOrPut(coverArtId to size) {
            buildUrl("getCoverArt", buildList {
                add("id" to coverArtId)
                if (size != null && size > 0) add("size" to size.toString())
            })
        }
    }

    suspend fun ping(): ProviderResult<SubsonicServerInfo> = call("ping") {
        SubsonicServerInfo(
            version = it.version,
            type = it.type ?: "subsonic",
            serverVersion = it.serverVersion,
            openSubsonic = it.openSubsonic,
        )
    }

    internal suspend fun albumList2(type: String, size: Int, offset: Int): ProviderResult<List<AlbumDto>> =
        call("getAlbumList2", listOf("type" to type, "size" to size.toString(), "offset" to offset.toString())) {
            it.albumList2?.album.orEmpty()
        }

    internal suspend fun album(albumId: String): ProviderResult<AlbumDto> =
        call("getAlbum", listOf("id" to albumId)) {
            it.album ?: throw MalformedResponse("album")
        }

    internal suspend fun artist(artistId: String): ProviderResult<ArtistDto> =
        call("getArtist", listOf("id" to artistId)) {
            it.artist ?: throw MalformedResponse("artist")
        }

    internal suspend fun search3(
        query: String,
        songCount: Int,
        songOffset: Int,
        albumCount: Int = 0,
    ): ProviderResult<SearchResult3Dto> =
        call(
            "search3",
            listOf(
                "query" to query,
                "songCount" to songCount.toString(),
                "songOffset" to songOffset.toString(),
                "albumCount" to albumCount.toString(),
                "artistCount" to "0",
            ),
        ) { it.searchResult3 ?: SearchResult3Dto() }

    internal suspend fun starred2(): ProviderResult<List<SongDto>> =
        call("getStarred2", emptyList()) { it.starred2?.song.orEmpty() }

    internal suspend fun setStar(songId: String, starred: Boolean): ProviderResult<Unit> =
        call(if (starred) "star" else "unstar", listOf("id" to songId)) { }

    internal suspend fun playlists(): ProviderResult<List<PlaylistDto>> =
        call("getPlaylists", emptyList()) { it.playlists?.playlist.orEmpty() }

    internal suspend fun playlist(playlistId: String): ProviderResult<PlaylistDto> =
        call("getPlaylist", listOf("id" to playlistId)) { it.playlist ?: throw MalformedResponse("playlist") }

    internal suspend fun createPlaylistFrom(
        playlistId: String,
        songIds: List<String>,
    ): ProviderResult<Unit> =
        call(
            "createPlaylist",
            buildList {
                add("playlistId" to playlistId)
                songIds.forEach { add("songId" to it) }
            },
        ) { }

    /** `createPlaylist` without a playlistId creates a new one and echoes it back. */
    internal suspend fun createPlaylist(name: String): ProviderResult<PlaylistDto> =
        call("createPlaylist", listOf("name" to name)) {
            it.playlist ?: throw MalformedResponse("playlist")
        }

    internal suspend fun updatePlaylistName(playlistId: String, name: String): ProviderResult<Unit> =
        call("updatePlaylist", listOf("playlistId" to playlistId, "name" to name)) { }

    internal suspend fun deletePlaylist(playlistId: String): ProviderResult<Unit> =
        call("deletePlaylist", listOf("id" to playlistId)) { }

    internal suspend fun scrobble(songId: String, timeMs: Long, submission: Boolean): ProviderResult<Unit> =
        call(
            "scrobble",
            listOf("id" to songId, "time" to timeMs.toString(), "submission" to submission.toString()),
        ) { }

    internal suspend fun lyricsBySongId(songId: String): ProviderResult<List<StructuredLyricsDto>> =
        call("getLyricsBySongId", listOf("id" to songId)) { it.lyricsList?.structuredLyrics.orEmpty() }

    /**
     * Legacy Subsonic `getLyrics`, matched on artist + title. Servers that do not implement the
     * OpenSubsonic structured-lyrics extension — and tracks whose lyrics live in file tags — are
     * only reachable this way, so it backs up [lyricsBySongId].
     */
    internal suspend fun lyricsBySearch(artist: String?, title: String?): ProviderResult<String> =
        call(
            "getLyrics",
            buildList {
                artist?.takeIf { it.isNotBlank() }?.let { add("artist" to it) }
                title?.takeIf { it.isNotBlank() }?.let { add("title" to it) }
            },
        ) { it.lyrics?.value.orEmpty() }

    private fun buildUrl(endpoint: String, params: List<Pair<String, String>>): String {
        val root = "${credentials.normalizedBaseUrl}/rest/$endpoint".toHttpUrlOrNull()
            ?: error("Invalid server URL")
        val builder = root.newBuilder()
        credentials.authParams().forEach { (k, v) -> builder.addQueryParameter(k, v) }
        params.forEach { (k, v) -> builder.addQueryParameter(k, v) }
        return builder.build().toString()
    }

    private suspend fun <T> call(
        endpoint: String,
        params: List<Pair<String, String>> = emptyList(),
        transform: (SubsonicResponse) -> T,
    ): ProviderResult<T> = withContext(Dispatchers.IO) {
        if (credentials.isCleartext && !credentials.allowCleartext) {
            return@withContext ProviderResult.Failure(
                ProviderFailure.Remote(null, "Cleartext HTTP requires explicit opt-in for this server"),
            )
        }
        val url = runCatching { buildUrl(endpoint, params) }.getOrElse {
            return@withContext ProviderResult.Failure(ProviderFailure.MalformedData("serverUrl"))
        }
        try {
            http.newCall(Request.Builder().url(url).get().build()).execute().use { httpResponse ->
                if (httpResponse.code == 401 || httpResponse.code == 403) {
                    return@withContext ProviderResult.Failure(ProviderFailure.AuthenticationRequired)
                }
                if (httpResponse.code == 429) {
                    val retryAfter = httpResponse.header("Retry-After")?.toLongOrNull()?.times(1000)
                    return@withContext ProviderResult.Failure(ProviderFailure.RateLimited(retryAfter))
                }
                if (httpResponse.code in 500..599) {
                    return@withContext ProviderResult.Failure(ProviderFailure.Unavailable)
                }
                val body = httpResponse.body?.string()
                    ?: return@withContext ProviderResult.Failure(ProviderFailure.MalformedData("emptyBody"))
                val envelope = runCatching { json.decodeFromString<SubsonicEnvelope>(body) }.getOrElse {
                    return@withContext ProviderResult.Failure(ProviderFailure.MalformedData("json"))
                }
                val response = envelope.response
                if (response.status == "failed") {
                    return@withContext ProviderResult.Failure(mapSubsonicError(response.error))
                }
                ProviderResult.Success(transform(response))
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (malformed: MalformedResponse) {
            ProviderResult.Failure(ProviderFailure.MalformedData(malformed.field))
        } catch (io: IOException) {
            ProviderResult.Failure(ProviderFailure.Transport(app.resona.core.provider.errorDetail(io)))
        }
    }

    private fun mapSubsonicError(error: SubsonicError?): ProviderFailure = when (error?.code) {
        10 -> ProviderFailure.MalformedData("missingParameter")
        20, 30 -> ProviderFailure.Remote(error.code, "Incompatible Subsonic server version")
        40, 41, 44 -> ProviderFailure.AuthenticationRequired
        50 -> ProviderFailure.Forbidden
        60 -> ProviderFailure.Forbidden
        70 -> ProviderFailure.NotFound
        null -> ProviderFailure.Remote(null, "Unknown Subsonic error")
        else -> ProviderFailure.Remote(error.code, "Subsonic error ${error.code}")
    }

    private class MalformedResponse(val field: String) : RuntimeException(field)

    private companion object {
        /** Subsonic auth carriers that must never cross to another host. */
        val AUTH_PARAMS = listOf("u", "t", "s", "p")
    }
}

data class SubsonicServerInfo(
    val version: String,
    val type: String,
    val serverVersion: String?,
    val openSubsonic: Boolean,
)
