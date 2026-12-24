package app.resona.server

import app.resona.core.provider.net.HttpOptions
import app.resona.core.provider.net.applyHttpOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Client-side DTOs for the Resona Server API. Mirrors `server:shared` shapes — the client cannot
 * depend on the server artifact. All timestamps are Unix epoch ms, durations are integer ms.
 */
data class ServerUser(val id: String, val username: String, val role: String)

data class ServerTrack(
    val id: String,
    val title: String,
    val artistId: String,
    val artistName: String,
    val albumId: String?,
    val albumTitle: String?,
    val durationMs: Long,
    val mimeType: String?,
    val sizeBytes: Long,
    val codec: String?,
    val year: Int?,
    val addedAtMs: Long,
)

data class ServerAlbum(
    val id: String,
    val title: String,
    val artistId: String,
    val artistName: String?,
    val year: Int?,
)

data class ServerArtist(val id: String, val name: String)

data class LyricsRecord(val trackId: String, val synced: String, val plain: String)

/** A non-2xx response from the Resona Server. */
class ResonaServerHttpException(val status: Int, message: String?) : Exception(message)

/** Keeps a server session across app restarts. Implementations must store it encrypted. */
interface SessionStore {
    /** The session saved for [key] (server and user), or null; never one saved for another key. */
    fun load(key: String): String?
    fun save(key: String, token: String)
}

/** Refused because plain HTTP was not explicitly opted into for this server (SEC-2/SEC-16). */
class ResonaCleartextNotAllowedException : Exception("Cleartext HTTP requires explicit opt-in")

private fun JsonObject.str(key: String): String? = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content
private fun JsonObject.long(key: String): Long? = (get(key) as? JsonPrimitive)?.content?.toLongOrNull()
private fun JsonObject.int(key: String): Int? = (get(key) as? JsonPrimitive)?.content?.toIntOrNull()

private fun JsonObject.serverAlbum(): ServerAlbum = ServerAlbum(
    id = str("id") ?: "",
    title = str("title") ?: "",
    artistId = str("artistId") ?: "",
    artistName = str("artistName"),
    year = int("year"),
)

private fun JsonObject.serverTrack(): ServerTrack = ServerTrack(
    id = str("id") ?: "",
    title = str("title") ?: "",
    artistId = str("artistId") ?: "",
    artistName = str("artistName") ?: "Unknown artist",
    albumId = str("albumId"),
    albumTitle = str("albumTitle"),
    durationMs = long("durationMs") ?: 0L,
    mimeType = str("mimeType"),
    sizeBytes = long("sizeBytes") ?: 0L,
    codec = str("codec"),
    year = int("year"),
    addedAtMs = long("addedAtMs") ?: 0L,
)

/**
 * OkHttp-based client for the Resona Server REST API.
 *
 * Keeps bearer tokens in memory keyed by `(baseUrl, username)`, and in [sessions] (encrypted) across
 * app restarts, so the app stays one signed-in device instead of making a new session every launch.
 * Re-authenticates once on HTTP 401 when credentials are supplied, so an expired session never
 * strands the user. Enforces per-account cleartext opt-in (SEC-2) and strips credentials off-host on redirects
 * (SEC-5).
 */
class ResonaServerClient(
    rawBaseUrl: String,
    private val username: String = "",
    private val password: String = "",
    initialToken: String? = null,
    private val allowCleartext: Boolean = false,
    allowInsecureTls: Boolean = false,
    extraHeaders: Map<String, String> = emptyMap(),
    httpClient: OkHttpClient? = null,
    private val sessions: SessionStore? = null,
) {
    /** Convenience constructor when an already-minted bearer token is held in memory (tests/scripts). */
    constructor(baseUrl: String, token: String, http: OkHttpClient) : this(
        rawBaseUrl = baseUrl,
        initialToken = token,
        allowCleartext = baseUrl.trim().startsWith("http://", ignoreCase = true),
        httpClient = http,
    )

    val baseUrl: String = rawBaseUrl.trim().trimEnd('/')
    private val baseHttpUrl = baseUrl.toHttpUrlOrNull()
    private val host: String = baseHttpUrl?.host.orEmpty()
    private val sessionKey: String = "$baseUrl|$username"
    private val authLock: Mutex = sharedAuthLocks.computeIfAbsent(sessionKey) { Mutex() }
    private val mediaLock: Mutex = sharedAuthLocks.computeIfAbsent("media|$sessionKey") { Mutex() }
    @Volatile private var persisted: String? = null

    init {
        if (!initialToken.isNullOrBlank()) {
            sharedTokens[sessionKey] = initialToken
        }
    }

    val token: String
        get() = sharedTokens[sessionKey].orEmpty()

    /**
     * Media-only token for stream/artwork URLs (`?mt=`). Players and image loaders can't send
     * headers, and the session token must never be put in a URL; the server issues these for
     * 12 hours, tied to the session.
     */
    val mediaToken: String
        get() = sharedMediaTokens[sessionKey]?.first.orEmpty()

    private val stripCredentialsOffHost = Interceptor { chain ->
        val request = chain.request()
        if (request.url.host.equals(host, ignoreCase = true)) {
            chain.proceed(request)
        } else {
            val sanitized = request.url.newBuilder().removeAllQueryParameters("token").removeAllQueryParameters("mt").build()
            chain.proceed(request.newBuilder().url(sanitized).removeHeader("Authorization").build())
        }
    }

    private val http: OkHttpClient = (httpClient?.newBuilder() ?: OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true))
        .addNetworkInterceptor(stripCredentialsOffHost)
        .applyHttpOptions(HttpOptions(host = host, allowInsecureTls = allowInsecureTls, extraHeaders = extraHeaders))
        .build()

    companion object {
        private const val LIGHT_VIDEO_TTL_MS = 60_000L
        /** Long side, in px, of the artwork the app asks the server for. */
        const val ART_SIZE = 720
        private val sharedTokens = ConcurrentHashMap<String, String>()
        private val sharedMediaTokens = ConcurrentHashMap<String, Pair<String, Long>>()
        /** Refresh a media token when less than this much of its life is left. */
        private const val MEDIA_TOKEN_REFRESH_MS = 60 * 60 * 1000L
        private val sharedAuthLocks = ConcurrentHashMap<String, Mutex>()
        /** Three missed pings (the server sends one every ~20 s) and the stream is dead. */
        private const val STREAM_READ_TIMEOUT_S = 70L

        /** POST /api/auth/login; throws [ResonaServerHttpException] or [ResonaCleartextNotAllowedException]. */
        suspend fun login(
            baseUrl: String,
            username: String,
            password: String,
            http: OkHttpClient,
            allowCleartext: Boolean = baseUrl.trim().startsWith("http://", ignoreCase = true),
            allowInsecureTls: Boolean = false,
            extraHeaders: Map<String, String> = emptyMap(),
        ): ResonaServerClient {
            val client = ResonaServerClient(
                rawBaseUrl = baseUrl,
                username = username,
                password = password,
                allowCleartext = allowCleartext,
                allowInsecureTls = allowInsecureTls,
                extraHeaders = extraHeaders,
                httpClient = http,
            )
            client.authenticate(force = true)
            return client
        }
    }

    private fun checkTransportAllowed() {
        val parsed = baseHttpUrl ?: throw ResonaServerHttpException(400, "Invalid server URL")
        if (parsed.scheme == "http" && !allowCleartext) {
            throw ResonaCleartextNotAllowedException()
        }
    }

    private suspend fun ensureToken(): String {
        val existing = sharedTokens[sessionKey]
        if (!existing.isNullOrBlank()) {
            // Signed in by another instance (the sign-in screen): keep that session for next time.
            if (persisted != existing) persist(existing)
            return existing
        }
        return authenticate(force = false)
    }

    private suspend fun persist(token: String) {
        persisted = token
        if (sessions != null) withContext(Dispatchers.IO) { runCatching { sessions.save(sessionKey, token) } }
    }

    /** Whether [url] is this server's own (same scheme, host and port). */
    fun serves(url: okhttp3.HttpUrl): Boolean =
        baseHttpUrl != null && url.host.equals(host, ignoreCase = true) && url.port == baseHttpUrl.port && url.scheme == baseHttpUrl.scheme

    /** A valid media token, fetching a new one when missing or close to expiry. */
    suspend fun ensureMediaToken(): String = ensureMediaToken(rejected = null)

    /**
     * As [ensureMediaToken], but never answers with [rejected]: a token the server just refused (it
     * was restarted, or the session ended). Many images can be refused at once; one of them asks.
     */
    suspend fun ensureMediaToken(rejected: String?): String {
        validMediaToken()?.takeIf { it != rejected }?.let { return it }
        return mediaLock.withLock {
            validMediaToken()?.takeIf { it != rejected } ?: fetchMediaToken()
        }
    }

    private fun validMediaToken(): String? = sharedMediaTokens[sessionKey]
        ?.takeIf { (tok, expires) -> tok.isNotBlank() && expires - System.currentTimeMillis() > MEDIA_TOKEN_REFRESH_MS }?.first

    private suspend fun fetchMediaToken(): String {
        val obj = getObj("/api/auth/media-token") ?: throw ResonaServerHttpException(500, "no media token")
        val tok = obj.str("token")?.takeIf { it.isNotBlank() } ?: throw ResonaServerHttpException(500, "no media token")
        val expires = obj.long("expiresAtMs") ?: (System.currentTimeMillis() + MEDIA_TOKEN_REFRESH_MS)
        sharedMediaTokens[sessionKey] = tok to expires
        return tok
    }

    /**
     * Signs in, unless a session other than [rejected] (one the server just refused) is already
     * there: several calls refused at once then share one new session instead of making one each.
     */
    suspend fun authenticate(force: Boolean = false, rejected: String? = null): String {
        checkTransportAllowed()
        return authLock.withLock {
            if (!force) {
                sharedTokens[sessionKey]?.takeIf { it.isNotBlank() && it != rejected }?.let { return@withLock it }
                val kept = sessions?.let { withContext(Dispatchers.IO) { runCatching { it.load(sessionKey) }.getOrNull() } }
                if (!kept.isNullOrBlank() && kept != rejected) {
                    persisted = kept
                    sharedTokens[sessionKey] = kept
                    return@withLock kept
                }
            }
            if (password.isBlank()) throw ResonaServerHttpException(401, "Missing credentials")
            val loginUrl = buildUrl("/api/auth/login")
            val payload = buildJsonObject {
                put("username", JsonPrimitive(username))
                put("password", JsonPrimitive(password))
            }.toString().toRequestBody("application/json".toMediaTypeOrNull())
            val obj = withContext(Dispatchers.IO) {
                http.newCall(Request.Builder().url(loginUrl).post(payload).build()).execute().use { r ->
                    if (!r.isSuccessful) throw ResonaServerHttpException(r.code, r.body?.string())
                    val text = r.body?.string() ?: throw ResonaServerHttpException(r.code, "empty body")
                    Json.parseToJsonElement(text) as? JsonObject
                        ?: throw ResonaServerHttpException(r.code, "malformed response")
                }
            }
            val issued = obj.str("token")?.takeIf { it.isNotBlank() }
                ?: throw ResonaServerHttpException(400, "no token in response")
            sharedTokens[sessionKey] = issued
            // A new session invalidates media tokens from the old one.
            sharedMediaTokens.remove(sessionKey)
            persist(issued)
            issued
        }
    }

    private fun buildUrl(path: String, query: List<Pair<String, String>> = emptyList()): okhttp3.HttpUrl {
        val root = (baseUrl + path).toHttpUrlOrNull() ?: throw ResonaServerHttpException(400, "Invalid URL")
        return root.newBuilder().apply {
            query.forEach { (k, v) -> addQueryParameter(k, v) }
        }.build()
    }

    /**
     * `http://host:port/api/tracks/stream?id=<id>&mt=<media token>` for Media3, plus
     * `&variant=audio|video|low` for the server's lighter copies (servers without them ignore it
     * and send the original).
     */
    suspend fun streamUrlAsync(trackId: String, variant: String? = null): String {
        checkTransportAllowed()
        val tok = ensureMediaToken()
        val query = listOf("id" to trackId, "mt" to tok) + listOfNotNull(variant?.let { "variant" to it })
        return buildUrl("/api/tracks/stream", query).toString()
    }

    @Volatile private var lightVideos: Pair<Long, Set<String>>? = null

    /**
     * Ids of videos whose 720p copy is ready (`/api/streams`), cached for a minute. Empty for servers
     * that don't make copies. Copies only ever appear, so a stale answer just means the original.
     */
    suspend fun lightVideoIds(): Set<String> {
        val now = System.currentTimeMillis()
        lightVideos?.let { (at, ids) -> if (now - at < LIGHT_VIDEO_TTL_MS) return ids }
        val ids = runCatching {
            getObj("/api/streams")?.get("video")?.let { it as? JsonArray }
                ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }?.toSet()
        }.getOrNull() ?: emptySet()
        lightVideos = now to ids
        return ids
    }

    fun streamUrl(trackId: String): String =
        buildUrl("/api/tracks/stream", listOf("id" to trackId, "mt" to mediaToken)).toString()

    // Artwork asks for a resized JPEG (the server makes it once and keeps it in memory): embedded
    // covers are often 1–3 MB, which made grids slow to fill on mobile data. 720 px stays sharp on
    // the Now Playing screen; rows and cards are smaller still.
    fun thumbnailUrl(trackId: String): String =
        buildUrl("/api/thumbnails", listOf("trackId" to trackId, "size" to ART_SIZE.toString(), "mt" to mediaToken)).toString()

    fun albumCoverUrl(albumId: String): String =
        buildUrl("/api/library/album-cover", listOf("albumId" to albumId, "size" to ART_SIZE.toString(), "mt" to mediaToken)).toString()

    suspend fun albums(): List<ServerAlbum> = getJson("/api/library/albums").map { it.serverAlbum() }

    suspend fun artists(): List<ServerArtist> =
        getJson("/api/library/artists").map { ServerArtist(it.str("id") ?: "", it.str("name") ?: "") }

    suspend fun tracks(albumId: String?): List<ServerTrack> {
        val list = if (albumId == null) {
            getJson("/api/library/tracks")
        } else {
            getJson("/api/library/album-tracks", listOf("albumId" to albumId))
        }
        return list.map { it.serverTrack() }
    }

    suspend fun artistTracks(artistId: String): List<ServerTrack> =
        getJson("/api/library/artist-tracks", listOf("artistId" to artistId)).map { it.serverTrack() }

    suspend fun search(query: String): List<ServerTrack> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        return getJson("/api/library/search", listOf("q" to trimmed)).map { it.serverTrack() }
    }

    suspend fun lyrics(trackId: String): LyricsRecord? {
        val obj = try {
            getObj("/api/lyrics", listOf("trackId" to trackId)) ?: return null
        } catch (e: ResonaServerHttpException) {
            if (e.status == 404) return null
            throw e
        }
        return LyricsRecord(trackId, obj.str("synced") ?: "", obj.str("plain") ?: "")
    }

    suspend fun thumbnail(trackId: String): ByteArray? = try {
        getBytes("/api/thumbnails", listOf("trackId" to trackId))
    } catch (e: ResonaServerHttpException) {
        if (e.status == 404) null else throw e
    }

    // --- internals ----------------------------------------------------------------------------

    private suspend fun <T> request(
        path: String,
        query: List<Pair<String, String>> = emptyList(),
        method: String = "GET",
        jsonBody: String? = null,
        body: okhttp3.RequestBody? = null,
        client: OkHttpClient = http,
        parse: (okhttp3.Response) -> T,
    ): T {
        checkTransportAllowed()
        val url = buildUrl(path, query)
        var tok = ensureToken()
        return withContext(Dispatchers.IO) {
            fun executeWith(tokenToUse: String): Pair<Int, T?> {
                val req = Request.Builder().url(url).header("Authorization", "Bearer $tokenToUse")
                    .method(method, body ?: jsonBody?.toRequestBody("application/json; charset=utf-8".toMediaTypeOrNull()))
                    .build()
                client.newCall(req).execute().use { r ->
                    if (r.code == 401) return 401 to null
                    if (!r.isSuccessful) throw ResonaServerHttpException(r.code, r.body?.string())
                    return r.code to parse(r)
                }
            }
            val (code, first) = executeWith(tok)
            if (code != 401) return@withContext first as T
            if (password.isBlank()) throw ResonaServerHttpException(401, "Authentication required")
            tok = authenticate(rejected = tok)
            val (retryCode, second) = executeWith(tok)
            if (retryCode == 401) throw ResonaServerHttpException(401, "Authentication required")
            second as T
        }
    }

    private suspend fun getJson(path: String, query: List<Pair<String, String>> = emptyList()): List<JsonObject> =
        request(path, query) { resp ->
            val text = resp.body?.string() ?: throw ResonaServerHttpException(resp.code, "empty body")
            (Json.parseToJsonElement(text) as? JsonArray)?.filterIsInstance<JsonObject>()
                ?: throw ResonaServerHttpException(resp.code, "malformed response")
        }

    private suspend fun getObj(path: String, query: List<Pair<String, String>> = emptyList()): JsonObject? =
        request(path, query) { resp ->
            val text = resp.body?.string() ?: throw ResonaServerHttpException(resp.code, "empty body")
            Json.parseToJsonElement(text) as? JsonObject
        }

    private suspend fun getBytes(path: String, query: List<Pair<String, String>> = emptyList()): ByteArray? =
        request(path, query) { resp -> resp.body?.bytes() }

    private suspend fun sendJson(method: String, path: String, body: JsonObject): JsonObject? =
        request(path, method = method, jsonBody = body.toString()) { resp ->
            resp.body?.string()?.let { runCatching { Json.parseToJsonElement(it) as? JsonObject }.getOrNull() }
        }

    // --- listening history and playback sync ---------------------------------------------------

    /** Records a play in the server's history (per device); returns the play's id. */
    suspend fun reportPlay(trackId: String, playedMs: Long, durationMs: Long, completed: Boolean, deviceId: String, deviceName: String): Long? =
        sendJson("POST", "/api/history", buildJsonObject {
            put("trackId", JsonPrimitive(trackId))
            put("playedMs", JsonPrimitive(playedMs))
            put("durationMs", JsonPrimitive(durationMs))
            put("completed", JsonPrimitive(completed))
            put("client", JsonPrimitive("Android"))
            put("deviceId", JsonPrimitive(deviceId))
            put("deviceName", JsonPrimitive(deviceName))
        })?.long("id")

    /** The user's saved playback (`state` is null when nothing was saved yet). */
    suspend fun playback(): JsonObject? = getObj("/api/playback")?.get("state") as? JsonObject

    /**
     * Saves where this device is. Returns the server's save time, or throws
     * [ResonaServerHttpException] 409 (body names the other device) when another device took over.
     */
    suspend fun savePlayback(body: JsonObject): Long? = sendJson("PUT", "/api/playback", body)?.long("updatedAtMs")

    /** One frame of the live playback stream: its event name and JSON data. */
    data class ServerEvent(val name: String, val data: JsonObject)

    /**
     * `GET /api/playback/events` (Server-Sent Events): the user's live playback, pushed. The
     * session goes in the Authorization header as for every call; the query carries only this
     * device's id and name. Emits until the server ends the stream (completes) or the connection
     * drops (throws). The server pings every ~20 s, so a read that waits longer than
     * [STREAM_READ_TIMEOUT_S] means the connection is dead. Cancelling closes the connection.
     */
    fun playbackEvents(deviceId: String, deviceName: String): Flow<ServerEvent> = callbackFlow {
        checkTransportAllowed()
        val url = buildUrl("/api/playback/events", listOf("deviceId" to deviceId, "deviceName" to deviceName))
        val stream = http.newBuilder().callTimeout(0, TimeUnit.SECONDS).readTimeout(STREAM_READ_TIMEOUT_S, TimeUnit.SECONDS).build()
        val current = AtomicReference<Call?>(null)
        val reader = launch(Dispatchers.IO) {
            try {
                fun open(token: String): Response {
                    val call = stream.newCall(
                        Request.Builder().url(url).header("Authorization", "Bearer $token").header("Accept", "text/event-stream").build(),
                    )
                    current.set(call)
                    return call.execute()
                }
                var token = ensureToken()
                var response = open(token)
                if (response.code == 401 && password.isNotBlank()) {
                    response.close()
                    token = authenticate(rejected = token)
                    response = open(token)
                }
                response.use { r ->
                    // The body may name a device or say why; never the token, so it's safe to keep.
                    if (!r.isSuccessful) throw ResonaServerHttpException(r.code, null)
                    val source = r.body?.source() ?: throw ResonaServerHttpException(r.code, "empty body")
                    var event = "message"
                    val data = StringBuilder()
                    while (isActive) {
                        val line = source.readUtf8Line() ?: break
                        when {
                            line.isEmpty() -> {
                                if (data.isNotEmpty()) {
                                    (runCatching { Json.parseToJsonElement(data.toString()) }.getOrNull() as? JsonObject)
                                        ?.let { send(ServerEvent(event, it)) }
                                }
                                event = "message"
                                data.setLength(0)
                            }
                            line.startsWith("event:") -> event = line.substring(6).trim()
                            line.startsWith("data:") -> data.append(line.substring(5).trim())
                            else -> Unit // comments and fields this client doesn't use
                        }
                    }
                }
                channel.close()
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                channel.close(t)
            }
        }
        awaitClose {
            current.get()?.cancel()
            reader.cancel()
        }
    }

    /** `POST /api/playback/command`: remote control of another of the user's devices (409 when it's offline). */
    suspend fun playbackCommand(body: JsonObject) {
        sendJson("POST", "/api/playback/command", body)
    }

    // --- admin: account, track details, adding music --------------------------------------------

    /** Who this account signs in as; [ServerMe.isAdmin] unlocks the library tools. */
    suspend fun me(): ServerMe? = getObj("/api/auth/me")?.let { ServerMe(it.str("username").orEmpty(), it.str("role").orEmpty()) }

    /** A track's current details (with the admin's edits applied). */
    suspend fun trackDetails(trackId: String): TrackDetails? =
        getObj("/api/tracks/details", listOf("trackId" to trackId))?.let { it.trackDetails() }

    /** Saves edited details (kept on the server across rescans; the file is never changed). */
    suspend fun saveTrackDetails(trackId: String, title: String, artist: String, album: String, year: Int?): TrackDetails? =
        request("/api/tracks/details", listOf("trackId" to trackId), method = "PUT", jsonBody = buildJsonObject {
            put("title", JsonPrimitive(title))
            put("artistName", JsonPrimitive(artist))
            put("albumTitle", JsonPrimitive(album))
            put("year", year?.let { JsonPrimitive(it) } ?: kotlinx.serialization.json.JsonNull)
        }.toString()) { r -> r.body?.string()?.let { runCatching { (Json.parseToJsonElement(it) as JsonObject).trackDetails() }.getOrNull() } }

    /** Drops the edits and goes back to what the file's tags say. */
    suspend fun restoreTrackDetails(trackId: String): TrackDetails? =
        request("/api/tracks/details", listOf("trackId" to trackId), method = "DELETE") { r ->
            r.body?.string()?.let { runCatching { (Json.parseToJsonElement(it) as JsonObject).trackDetails() }.getOrNull() }
        }

    /**
     * Uploads one media file into the server's library (it is scanned straight away). [open] is
     * read once; [onProgress] gets the bytes sent so far. Returns how many tracks it added.
     */
    suspend fun upload(fileName: String, sizeBytes: Long, mimeType: String?, open: () -> java.io.InputStream, onProgress: (Long) -> Unit = {}): Int {
        val body = object : okhttp3.RequestBody() {
            override fun contentType() = (mimeType ?: "application/octet-stream").toMediaTypeOrNull()
            override fun contentLength() = if (sizeBytes > 0) sizeBytes else -1L
            override fun writeTo(sink: okio.BufferedSink) {
                open().use { input ->
                    val buf = ByteArray(64 * 1024)
                    var sent = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        sink.write(buf, 0, n)
                        sent += n
                        onProgress(sent)
                    }
                }
            }
        }
        // Big files take a while: no overall time limit, only for a stalled connection.
        val slow = http.newBuilder().callTimeout(0, TimeUnit.SECONDS).writeTimeout(2, TimeUnit.MINUTES).readTimeout(5, TimeUnit.MINUTES).build()
        return request("/api/tracks/upload", listOf("file" to fileName), method = "POST", body = body, client = slow) { r ->
            r.body?.string()?.let { runCatching { (Json.parseToJsonElement(it) as JsonObject).int("trackCount") }.getOrNull() } ?: 0
        }
    }

    /** Starts a link import (a direct file, a site yt-dlp knows, or a magnet link). */
    suspend fun importLink(url: String, format: String): ImportJob? =
        request("/api/tracks/import", listOf("url" to url, "format" to format), method = "POST", jsonBody = "{}") { r ->
            r.body?.string()?.let { runCatching { (Json.parseToJsonElement(it) as JsonObject).importJob() }.getOrNull() }
        }

    /** Link imports this account can see, and whether link import is turned on. */
    suspend fun imports(): ImportsState? = getObj("/api/imports")?.let { o ->
        ImportsState(
            enabled = (o["enabled"] as? JsonPrimitive)?.content == "true",
            jobs = (o["jobs"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().map { it.importJob() },
        )
    }

    /** Cancels a running import, or clears a finished one. */
    suspend fun removeImport(id: String) {
        request("/api/imports/$id", method = "DELETE") { }
    }

    /** Rescans the whole library; returns the number of tracks found. 409 while a scan runs. */
    suspend fun rescan(): Int? =
        request("/api/admin/rescan", method = "POST", jsonBody = "{}") { r ->
            r.body?.string()?.let { runCatching { (Json.parseToJsonElement(it) as JsonObject).int("tracks") }.getOrNull() }
        }
}

data class ServerMe(val username: String, val role: String) {
    val isAdmin: Boolean get() = role == "admin"
}

data class TrackDetails(
    val id: String,
    val title: String,
    val artistName: String,
    val albumTitle: String,
    val year: Int?,
    val path: String?,
    val edited: Boolean,
)

data class ImportJob(
    val id: String,
    val label: String,
    val state: String,
    /** 0..1, or null when unknown. */
    val progress: Double?,
    val detail: String?,
    val message: String?,
) {
    val active: Boolean get() = state == "queued" || state == "running"
}

data class ImportsState(val enabled: Boolean, val jobs: List<ImportJob>)

private fun JsonObject.trackDetails() = TrackDetails(
    id = str("id").orEmpty(),
    title = str("title").orEmpty(),
    artistName = str("artistName").orEmpty(),
    albumTitle = str("albumTitle").orEmpty(),
    year = int("year"),
    path = str("path"),
    edited = (get("edited") as? JsonPrimitive)?.content == "true",
)

private fun JsonObject.importJob() = ImportJob(
    id = str("id").orEmpty(),
    label = str("label").orEmpty(),
    state = str("state").orEmpty(),
    progress = (get("progress") as? JsonPrimitive)?.content?.toDoubleOrNull(),
    detail = str("detail"),
    message = str("message"),
)
