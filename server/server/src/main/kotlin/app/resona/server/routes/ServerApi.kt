package app.resona.server.routes

import app.resona.scanner.Scanner
import app.resona.server.admin.ActivityLog
import app.resona.server.admin.JobRegistry
import app.resona.server.ServerConfig
import app.resona.server.ServerLog
import app.resona.server.auth.MediaTokens
import app.resona.server.auth.SessionManager
import app.resona.server.http.parseJsonObject
import app.resona.server.http.respondJson
import app.resona.server.http.respondJsonCached
import app.resona.server.http.str
import app.resona.server.lyrics.LrcLibClient
import app.resona.server.lyrics.LocalLrcFinder
import app.resona.server.media.Subtitles
import app.resona.server.shared.LyricsRecord
import app.resona.server.shared.ScanRoot
import app.resona.server.shared.ServerTrack
import app.resona.server.shared.ServerUser
import app.resona.server.shared.ThumbnailRecord
import app.resona.server.shared.TrackKind
import app.resona.server.sqlite.ServerStore
import app.resona.server.sqlite.isIntegrityConstraint
import app.resona.server.streaming.StreamVariants
import app.resona.server.streaming.parseRangeHeader
import io.ktor.http.ContentType
import io.ktor.http.HeadersBuilder
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.install
import io.ktor.server.plugins.compression.Compression
import io.ktor.server.plugins.compression.excludeContentType
import io.ktor.server.plugins.compression.gzip
import io.ktor.server.plugins.compression.matchContentType
import io.ktor.server.plugins.compression.minimumSize
import io.ktor.server.plugins.origin
import io.ktor.server.request.receiveChannel
import io.ktor.server.request.receiveText
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.head
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.routing
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.readAvailable
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.mindrot.jbcrypt.BCrypt
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.sql.SQLException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Route wiring for the Resona Server. All routes except login/health require auth. */
class ServerApi(
    val store: ServerStore,
    val sessions: SessionManager,
    val scanner: Scanner,
    val config: ServerConfig,
    val log: ServerLog,
    val application: Application,
    /** Best-effort metadata + lyrics lookups for newly added tracks, run in the background. */
    val enrich: suspend (List<ServerTrack>) -> Unit = {},
    /** Lyrics lookups only (local .lrc, then LrcLib); used by the dashboard's bulk lyrics job. */
    val enrichLyrics: suspend (List<ServerTrack>) -> Unit = {},
    /** Metadata + artwork lookups only; used by the dashboard's bulk artwork job. */
    val enrichMetadata: suspend (List<ServerTrack>) -> Unit = {},
) {
    /** Recent admin-relevant events for the dashboard (in memory, capped). */
    val activity = ActivityLog()

    /** Background jobs started from the dashboard. */
    val jobs = JobRegistry()

    /** Media-only URL tokens (`?mt=`), so session tokens never appear in URLs. */
    val mediaTokens = MediaTokens(object : MediaTokens.Storage {
        override fun save(tokenHash: String, grant: MediaTokens.Grant) =
            store.saveMediaToken(tokenHash, grant.userId, grant.sessionHash, grant.expiresAtMs)
        override fun find(tokenHash: String): MediaTokens.Grant? =
            store.mediaToken(tokenHash)?.let { (user, session, expires) -> MediaTokens.Grant(user, session, expires) }
        override fun deleteExpired(nowMs: Long) = store.deleteExpiredMediaTokens(nowMs)
    })

    /** Open live playback streams (`/api/playback/events`), per user. */
    internal val playbackHub = PlaybackHub()

    val startedAtMs: Long = System.currentTimeMillis()

    /** What the dashboard shows about library scans. */
    data class ScanState(
        val running: Boolean = false,
        val lastAtMs: Long? = null,
        val lastDurationMs: Long? = null,
        val lastTrackCount: Int? = null,
        val lastTrigger: String? = null,
    )

    @Volatile var scanState = ScanState()
        private set

    /** Scans every root, replaces the library and starts background enrichment. Returns the track count. */
    suspend fun scanLibrary(trigger: String, actor: String? = null): Int {
        val started = System.currentTimeMillis()
        scanState = scanState.copy(running = true)
        try {
            val tracks = withContext(Dispatchers.IO) { scanner.scanRoots(allScanRoots) }
            store.replaceAll(tracks)
            val took = System.currentTimeMillis() - started
            scanState = ScanState(false, started, took, tracks.size, trigger)
            activity.record("library", "Library scanned ($trigger): ${tracks.size} song(s) in ${took / 1000.0}s", actor)
            log.info("library scanned ($trigger): ${tracks.size} track(s)")
            if (tracks.isNotEmpty()) application.launch { enrich(tracks) }
            streamVariants.schedule(tracks)
            return tracks.size
        } catch (t: Throwable) {
            scanState = scanState.copy(running = false)
            activity.record("library", "Library scan failed", actor, level = "error")
            throw t
        }
    }

    /** yt-dlp, ffmpeg and aria2c: found on the system or installed from the dashboard. */
    val tools = app.resona.server.tools.ToolManager(config.dataDir)

    /** Lighter audio-only and 720p copies of videos for streaming (`?variant=`), made with ffmpeg. */
    val streamVariants = app.resona.server.streaming.StreamVariants(config.dataDir, { tools.path(app.resona.server.tools.ToolManager.Tool.FFMPEG) }, log, application)

    /** Background imports from links (direct files, yt-dlp sites, magnet links). */
    internal val linkImports by lazy { LinkImports(this, tools) }

    /** Where uploaded files land (shared); scanned when uploads happen. */
    val uploadsDir: File = File(config.dataDir, "uploads")

    /** Folders added at runtime (the desktop app's "Add music folder…"); scanned with the rest. */
    @Volatile var extraScanRoots: List<ScanRoot> = emptyList()

    /** Every root the server should scan: user roots + desktop folders + uploads (incl. imports). */
    val allScanRoots: List<ScanRoot> get() = config.scanRoots + extraScanRoots + ScanRoot.Local(uploadsDir)

    private val loginAttempts = ConcurrentHashMap<String, LoginAttemptWindow>()

    fun routes() {
        // Gzip text responses (JSON, HTML, CSS, JS): a 10k-song library list shrinks ~8x.
        // Media is never compressed, so byte-range streaming stays intact.
        application.install(Compression) {
            gzip {
                minimumSize(1024)
                matchContentType(ContentType.Application.Json, ContentType.Text.Any, ContentType.Application.JavaScript, ContentType.parse("application/javascript"))
                // Live playback events must reach the client frame by frame, not in gzip blocks.
                excludeContentType(ContentType.Text.EventStream)
            }
        }
        application.routing {
            get("/health") {
                call.respondJson(HttpStatusCode.OK, jsonOf("status" to "ok", "service" to "resona-server"))
            }
            authRoutes()
            libraryRoutes()
            lyricsRoutes()
            thumbnailRoutes()
            streamRoutes()
            userRoutes()
            adminRoutes()
            webRoutes()
            uploadRoutes()
            linkImports.install(this)
            AdminRoutes(this@ServerApi).install(this)
            HistoryRoutes(this@ServerApi).install(this)
            PlaybackSyncRoutes(this@ServerApi).install(this)
            TrackEditRoutes(this@ServerApi).install(this)
            AccountSetupRoutes(this@ServerApi).install(this)
        }
    }

    // --- auth --------------------------------------------------------------------------------------

    private fun Route.authRoutes() {
        post("/api/auth/login") {
            val obj = parseJsonObject(call.receiveText())
            val username = obj?.str("username")?.trim()
            val password = obj?.str("password")
            if (username.isNullOrEmpty() || password.isNullOrEmpty()) {
                call.respondJson(HttpStatusCode.BadRequest, errorJson("Missing username or password")); return@post
            }
            val rateKey = "${call.request.origin.remoteHost}|$username"
            if (isRateLimited(rateKey)) {
                call.respondJson(HttpStatusCode.TooManyRequests, errorJson("Too many login attempts — wait a minute")); return@post
            }
            val user = store.userByUsername(username)
            val hash = user?.let { store.userWithPasswordHash(it.id)?.second }
            val verified = if (user != null && hash != null) {
                withContext(Dispatchers.Default) { BCrypt.checkpw(password, hash) }
            } else {
                false
            }
            if (!verified || user == null) {
                recordLoginFailure(rateKey)
                activity.record("auth", "Failed sign-in for “$username” from ${call.request.origin.remoteHost}", level = "warn")
                call.respondJson(HttpStatusCode.Unauthorized, errorJson("Wrong username or password")); return@post
            }
            loginAttempts.remove(rateKey)
            val issued = sessions.create(user.id, call.request.headers[HttpHeaders.UserAgent], call.request.origin.remoteHost)
            activity.record("auth", "Signed in", user.username)
            call.respondJson(HttpStatusCode.OK, jsonOf("token" to issued.token, "user" to userJson(user)))
        }
        get("/api/auth/me") {
            val user = call.authenticated() ?: run {
                call.respondJson(HttpStatusCode.Unauthorized, errorJson("Authentication required")); return@get
            }
            call.respondJson(HttpStatusCode.OK, userJson(user))
        }
        // A media-only token for <audio>/<video>/<img>/<track> and Media3 URLs (`?mt=`).
        get("/api/auth/media-token") {
            val user = call.authenticated() ?: run {
                call.respondJson(HttpStatusCode.Unauthorized, errorJson("Authentication required")); return@get
            }
            val sessionHash = call.currentSessionHash()!!
            // Players keep their media token across page loads so artwork URLs (and the browser's
            // image cache) stay the same; hand it back while it is still good for an hour or more.
            val current = call.request.queryParameters["current"]?.takeIf { it.isNotEmpty() }
            val kept = current?.let { c -> mediaTokens.resolve(c)?.takeIf { it.sessionHash == sessionHash && it.userId == user.id && it.expiresAtMs - System.currentTimeMillis() > 3_600_000 }?.let { c to it.expiresAtMs } }
            val (tokenOut, expires) = kept ?: mediaTokens.issue(user.id, sessionHash).let { it.token to it.expiresAtMs }
            call.respondJson(HttpStatusCode.OK, jsonOf("token" to tokenOut, "expiresAtMs" to expires))
        }
        post("/api/auth/logout") {
            val hash = call.currentSessionHash()
            if (hash != null) { store.deleteSession(hash); playbackHub.closeSession(hash) }
            call.respondJson(HttpStatusCode.OK, jsonOf("ok" to true))
        }
        // Any signed-in user can change their own password; it signs out their other sessions.
        post("/api/auth/password") {
            val user = call.authenticated() ?: run {
                call.respondJson(HttpStatusCode.Unauthorized, errorJson("Authentication required")); return@post
            }
            val obj = parseJsonObject(call.receiveText())
            val current = obj?.str("currentPassword")
            val next = obj?.str("newPassword")
            if (current.isNullOrEmpty() || next.isNullOrEmpty()) {
                call.respondJson(HttpStatusCode.BadRequest, errorJson("Missing password")); return@post
            }
            if (next.length < MIN_PASSWORD_LENGTH) {
                call.respondJson(HttpStatusCode.BadRequest, errorJson("Use at least $MIN_PASSWORD_LENGTH characters")); return@post
            }
            val hash = store.userWithPasswordHash(user.id)?.second
            val ok = hash != null && withContext(Dispatchers.Default) { BCrypt.checkpw(current, hash) }
            if (!ok) { call.respondJson(HttpStatusCode.Forbidden, errorJson("Current password is wrong")); return@post }
            val newHash = withContext(Dispatchers.Default) { BCrypt.hashpw(next, BCrypt.gensalt()) }
            store.updateUserPassword(user.id, newHash)
            val keep = call.currentSessionHash()
            store.sessionDetails().filter { it.userId == user.id && it.tokenHash != keep }.forEach { store.deleteSession(it.tokenHash) }
            activity.record("users", "Changed their password", user.username)
            call.respondJson(HttpStatusCode.OK, jsonOf("ok" to true))
        }
    }

    private data class LoginAttemptWindow(val count: Int, val windowStartMs: Long)

    private fun isRateLimited(key: String): Boolean {
        val now = System.currentTimeMillis()
        val entry = loginAttempts[key] ?: return false
        if (now - entry.windowStartMs > LOGIN_WINDOW_MS) {
            loginAttempts.remove(key, entry)
            return false
        }
        return entry.count >= MAX_LOGIN_ATTEMPTS
    }

    private fun recordLoginFailure(key: String) {
        val now = System.currentTimeMillis()
        if (loginAttempts.size > 4096) loginAttempts.clear()
        loginAttempts.compute(key) { _, cur ->
            if (cur == null || now - cur.windowStartMs > LOGIN_WINDOW_MS) {
                LoginAttemptWindow(1, now)
            } else {
                cur.copy(count = cur.count + 1)
            }
        }
    }

    // --- library -------------------------------------------------------------------------------------

    private fun Route.libraryRoutes() {
        get("/api/library/albums") {
            if (call.authenticated() == null) { call.respondJson(HttpStatusCode.Unauthorized, errorJson("Authentication required")); return@get }
            call.respondJsonCached(store.albums().map { it.toJson() })
        }
        get("/api/library/artists") {
            if (call.authenticated() == null) { call.respondJson(HttpStatusCode.Unauthorized, errorJson("Authentication required")); return@get }
            call.respondJsonCached(store.artists().map { it.toJson() })
        }
        get("/api/library/albums/{id}/tracks") {
            if (call.authenticated() == null) { call.respondJson(HttpStatusCode.Unauthorized, errorJson("Authentication required")); return@get }
            val id = call.parameters.getAll("id")?.firstOrNull().orEmpty()
            if (id.isEmpty()) { call.respondJson(HttpStatusCode.BadRequest, errorJson("Missing album id")); return@get }
            call.respondJson(HttpStatusCode.OK, withLyricsFlags(store.albumListing(id)))
        }
        // Query-param variants: album/artist ids contain `|`, `:` and spaces, which are fragile in
        // path segments for browser clients. The web app uses these.
        get("/api/library/album-tracks") {
            if (call.authenticated() == null) { call.respondJson(HttpStatusCode.Unauthorized, errorJson("Authentication required")); return@get }
            val id = call.parameters.getAll("albumId")?.firstOrNull().orEmpty()
            if (id.isEmpty()) { call.respondJson(HttpStatusCode.BadRequest, errorJson("Missing albumId")); return@get }
            call.respondJson(HttpStatusCode.OK, withLyricsFlags(store.albumListing(id)))
        }
        get("/api/library/artist-tracks") {
            if (call.authenticated() == null) { call.respondJson(HttpStatusCode.Unauthorized, errorJson("Authentication required")); return@get }
            val id = call.parameters.getAll("artistId")?.firstOrNull().orEmpty()
            if (id.isEmpty()) { call.respondJson(HttpStatusCode.BadRequest, errorJson("Missing artistId")); return@get }
            call.respondJson(HttpStatusCode.OK, withLyricsFlags(store.artistListing(id)))
        }
        get("/api/library/album-cover") {
            if (call.authenticatedForMedia() == null) { call.respondJson(HttpStatusCode.Unauthorized, errorJson("Authentication required")); return@get }
            val id = call.parameters.getAll("albumId")?.firstOrNull().orEmpty()
            val cover = if (id.isEmpty()) null else store.albumThumbnail(id)
            if (cover == null) { call.respondJson(HttpStatusCode.NotFound, errorJson("No cover")); return@get }
            call.respondArtwork(cover.blob, cover.mimeType, cover.trackId)
        }
        get("/api/library/tracks") {
            if (call.authenticated() == null) { call.respondJson(HttpStatusCode.Unauthorized, errorJson("Authentication required")); return@get }
            call.respondJsonCached(withLyricsFlags(store.trackListing()))
        }
        get("/api/library/search") {
            if (call.authenticated() == null) { call.respondJson(HttpStatusCode.Unauthorized, errorJson("Authentication required")); return@get }
            val q = call.parameters.getAll("q")?.firstOrNull()?.trim().orEmpty()
            if (q.isEmpty()) { call.respondJson(HttpStatusCode.BadRequest, errorJson("Missing 'q' parameter")); return@get }
            call.respondJson(HttpStatusCode.OK, withLyricsFlags(store.searchListing(q)))
        }
    }

    /** Track JSON plus `lyrics`: `synced`, `plain` or `none`, so players can show it without extra calls. */
    private fun withLyricsFlags(listed: List<ServerStore.Listed>): List<JsonObject> {
        val status = store.lyricsStatus()
        val subtitleDirs = HashMap<String, Int>()
        return listed.map { (t, artVersion) ->
            val flag = when (status[t.id]) { true -> "synced"; false -> "plain"; null -> "none" }
            val isVideo = t.mimeType?.startsWith("video/") == true
            val subs = if (isVideo && t.kind == TrackKind.LOCAL) subtitleDirs.getOrPut(t.path) { runCatching { Subtitles.find(t.path).size }.getOrDefault(0) } else 0
            JsonObject(t.toJson() + mapOf(
                "lyrics" to JsonPrimitive(flag), "subtitles" to JsonPrimitive(subs),
                "hasArtwork" to JsonPrimitive(artVersion != null), "artVersion" to (artVersion?.let { JsonPrimitive(it) } ?: kotlinx.serialization.json.JsonNull),
            ))
        }
    }

    // --- lyrics --------------------------------------------------------------------------------------

    /** LrcLib lookups for the editor (find/fetch); search and save need no configuration. */
    private val lrcLib = LrcLibClient()

    private fun Route.lyricsRoutes() {
        // Track id rides as `?trackId=` — server track ids contain slashes, which {id} path
        // params cannot carry.
        get("/api/lyrics") {
            if (call.authenticated() == null) { call.respondJson(HttpStatusCode.Unauthorized, errorJson("Authentication required")); return@get }
            val trackId = call.parameters.getAll("trackId")?.firstOrNull()?.trim().orEmpty()
            if (trackId.isEmpty()) { call.respondJson(HttpStatusCode.BadRequest, errorJson("Missing track id")); return@get }
            val record = store.lyrics(trackId)
            if (record == null) { call.respondJson(HttpStatusCode.NotFound, errorJson("No lyrics found for track")); return@get }
            call.respondJson(HttpStatusCode.OK, lyricsJson(record.synced, record.plain))
        }

        // Online candidates from LrcLib for the current track (metadata only; fetch with `/candidate`).
        get("/api/lyrics/search") {
            if (call.authenticated() == null) { call.respondJson(HttpStatusCode.Unauthorized, errorJson("Authentication required")); return@get }
            val track = call.lyricsTrack() ?: return@get
            // The editor may refine the query; it falls back to the track's own tags.
            val title = call.parameters["title"]?.trim()?.takeIf { it.isNotEmpty() }?.take(200) ?: track.title
            val artist = call.parameters["artist"]?.trim()?.take(200) ?: track.artistName
            val candidates = lrcLib.candidates(title, artist, track.durationMs)
            call.respondJson(HttpStatusCode.OK, jsonOf("candidates" to JsonArray(candidates.map(::candidateJson))))
        }

        // One candidate's raw text, for previewing before saving.
        get("/api/lyrics/candidate") {
            if (call.authenticated() == null) { call.respondJson(HttpStatusCode.Unauthorized, errorJson("Authentication required")); return@get }
            val id = call.parameters.getAll("candidateId")?.firstOrNull()?.toLongOrNull()
            if (id == null) { call.respondJson(HttpStatusCode.BadRequest, errorJson("Missing candidate id")); return@get }
            val candidate = lrcLib.byId(id)
                ?: run { call.respondJson(HttpStatusCode.NotFound, errorJson("Candidate not found")); return@get }
            call.respondJson(HttpStatusCode.OK, lyricsJson(candidate.synced, candidate.plain))
        }

        // Auto-match (or apply a chosen candidate) and store it.
        post("/api/lyrics/fetch") {
            val actor = call.authenticated() ?: run { call.respondJson(HttpStatusCode.Unauthorized, errorJson("Authentication required")); return@post }
            val track = call.lyricsTrack() ?: return@post
            val candidateId = call.parameters.getAll("candidateId")?.firstOrNull()?.toLongOrNull()
            val chosen = candidateId?.let { lrcLib.byId(it) }
            val found = when {
                chosen != null -> LrcLibClient.Lyrics(chosen.synced, chosen.plain)
                else -> lrcLib.findBest(track.title, track.artistName, track.durationMs)
            } ?: run { call.respondJson(HttpStatusCode.NotFound, errorJson("No lyrics found online")); return@post }
            store.setLyrics(LyricsRecord(track.id, found.synced, found.plain))
            activity.record("lyrics", "Fetched lyrics for “${track.title}”", actor.username)
            call.respondJson(HttpStatusCode.OK, lyricsJson(found.synced, found.plain))
        }

        // Save hand-edited lyrics. Accepts LRC (`[mm:ss.xx] line`) or plain text in `lrc`.
        put("/api/lyrics") {
            val actor = call.authenticated() ?: run { call.respondJson(HttpStatusCode.Unauthorized, errorJson("Authentication required")); return@put }
            val track = call.lyricsTrack() ?: return@put
            val body = parseJsonObject(call.receiveText())
                ?: run { call.respondJson(HttpStatusCode.BadRequest, errorJson("Expected a JSON body")); return@put }
            val lrc = body.str("lrc")
                ?: run { call.respondJson(HttpStatusCode.BadRequest, errorJson("Missing lrc")); return@put }
            val text = lrc.trim()
            if (text.isEmpty()) {
                store.deleteLyrics(track.id)
                call.respondJson(HttpStatusCode.OK, lyricsJson("", ""))
                return@put
            }
            val parsed = LocalLrcFinder.parseLrc(text)
            store.setLyrics(LyricsRecord(track.id, parsed.synced, parsed.plain))
            activity.record("lyrics", "Edited lyrics for “${track.title}”", actor.username)
            call.respondJson(HttpStatusCode.OK, lyricsJson(parsed.synced, parsed.plain))
        }

        delete("/api/lyrics") {
            val actor = call.authenticated() ?: run { call.respondJson(HttpStatusCode.Unauthorized, errorJson("Authentication required")); return@delete }
            val track = call.lyricsTrack() ?: return@delete
            store.deleteLyrics(track.id)
            activity.record("lyrics", "Removed lyrics for “${track.title}”", actor.username)
            call.respondJson(HttpStatusCode.OK, lyricsJson("", ""))
        }
    }

    private suspend fun ApplicationCall.lyricsTrack(): ServerTrack? {
        val trackId = parameters.getAll("trackId")?.firstOrNull()?.trim().orEmpty()
        if (trackId.isEmpty()) {
            respondJson(HttpStatusCode.BadRequest, errorJson("Missing track id"))
            return null
        }
        val track = store.track(trackId)
        if (track == null) respondJson(HttpStatusCode.NotFound, errorJson("Track not found"))
        return track
    }

    private fun lyricsJson(synced: String, plain: String): JsonObject =
        jsonOf("synced" to synced, "plain" to plain, "syncedLines" to synced.lines().count { it.isNotBlank() })

    private fun candidateJson(candidate: LrcLibClient.Candidate): JsonObject = jsonOf(
        "id" to candidate.id,
        "trackName" to candidate.trackName,
        "artistName" to candidate.artistName,
        "albumName" to candidate.albumName,
        "durationMs" to ((candidate.durationSeconds ?: 0.0) * 1000).toLong(),
        "synced" to candidate.hasSynced,
        "instrumental" to candidate.instrumental,
    )

    private fun Route.thumbnailRoutes() {
        // Track id rides as `?trackId=` (slashes, see lyricsRoutes). Auth accepts
        // `Authorization: Bearer <token>` or `?token=<token>` (image fetchers can't set headers).
        get("/api/thumbnails") {
            if (call.authenticatedForMedia() == null) { call.respondJson(HttpStatusCode.Unauthorized, errorJson("Authentication required")); return@get }
            val trackId = call.parameters.getAll("trackId")?.firstOrNull()?.trim().orEmpty()
            val thumb = store.thumbnail(trackId) ?: run {
                call.respondJson(HttpStatusCode.NotFound, errorJson("No thumbnail")); return@get
            }
            call.respondArtwork(thumb.blob, thumb.mimeType, trackId)
        }

        // A player that found no thumbnail captures a frame from the video and uploads it (JPEG or
        // PNG, at most 2 MB). Any signed-in user may fill a missing one; only admins may replace one.
        put("/api/thumbnails") {
            val user = call.authenticated() ?: run { call.respondJson(HttpStatusCode.Unauthorized, errorJson("Authentication required")); return@put }
            val track = store.track(call.parameters["trackId"]?.trim().orEmpty())
                ?: run { call.respondJson(HttpStatusCode.NotFound, errorJson("Track not found")); return@put }
            if (store.thumbnail(track.id) != null && user.role != ServerUser.ROLE_ADMIN) {
                call.respondJson(HttpStatusCode.Conflict, errorJson("This track already has a thumbnail")); return@put
            }
            val channel = call.receiveChannel()
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(32 * 1024)
            while (true) {
                val n = channel.readAvailable(buf, 0, buf.size)
                if (n < 0) break
                out.write(buf, 0, n)
                if (out.size() > MAX_THUMBNAIL_BYTES) { call.respondJson(HttpStatusCode.PayloadTooLarge, errorJson("Thumbnail too large (max 2 MB)")); return@put }
            }
            val bytes = out.toByteArray()
            val mime = when {
                bytes.size > 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() -> "image/jpeg"
                bytes.size > 8 && bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte() && bytes[2] == 'N'.code.toByte() -> "image/png"
                else -> null
            } ?: run { call.respondJson(HttpStatusCode.UnsupportedMediaType, errorJson("Send a JPEG or PNG image")); return@put }
            withContext(Dispatchers.IO) { store.setThumbnail(ThumbnailRecord(track.id, bytes, mime)) }
            call.respondJson(HttpStatusCode.OK, jsonOf("trackId" to track.id, "bytes" to bytes.size))
        }
    }

    // --- streaming -----------------------------------------------------------------------------------

    private fun Route.streamRoutes() {
        get("/api/tracks/stream") { call.streamTrack(isHead = false) }
        head("/api/tracks/stream") { call.streamTrack(isHead = true) }

        // Which videos have lighter copies ready (`variant=audio|video` on the stream URL), and how
        // the background work is going. Clients ask for `video` only for ids listed here, so a
        // playing stream never switches files halfway through.
        get("/api/streams") {
            if (call.authenticated() == null) { call.respondJson(HttpStatusCode.Unauthorized, errorJson("Authentication required")); return@get }
            val v = streamVariants
            val st = withContext(Dispatchers.IO) { v.status() }
            call.respondJson(HttpStatusCode.OK, jsonOf(
                "audio" to JsonArray(v.readyIds(StreamVariants.Kind.AUDIO).map { JsonPrimitive(it) }),
                "video" to JsonArray(v.readyIds(StreamVariants.Kind.VIDEO).map { JsonPrimitive(it) }),
                "status" to jsonOf(
                    "enabled" to st.enabled, "running" to st.running, "videos" to st.videos,
                    "audioReady" to st.audioReady, "videoReady" to st.videoReady, "failed" to st.failed,
                    "currentTitle" to st.currentTitle, "currentKind" to st.currentKind,
                    "currentProgress" to st.currentProgress, "bytesOnDisk" to st.bytesOnDisk,
                ),
            ))
        }

        // Subtitle files beside a local video (`Movie.srt`, `Movie.en.vtt`, …), served as WebVTT.
        get("/api/tracks/subtitles") {
            if (call.authenticated() == null) { call.respondJson(HttpStatusCode.Unauthorized, errorJson("Authentication required")); return@get }
            val track = store.track(call.parameters["id"].orEmpty())
                ?: run { call.respondJson(HttpStatusCode.NotFound, errorJson("Track not found")); return@get }
            val list = subtitlesFor(track).map { jsonOf("id" to it.id, "lang" to it.lang, "label" to it.label, "format" to it.format) }
            call.respondJson(HttpStatusCode.OK, JsonArray(list))
        }
        get("/api/tracks/subtitle") {
            if (call.authenticatedForMedia() == null) { call.respondJson(HttpStatusCode.Unauthorized, errorJson("Authentication required")); return@get }
            val track = store.track(call.parameters["id"].orEmpty())
                ?: run { call.respondJson(HttpStatusCode.NotFound, errorJson("Track not found")); return@get }
            val wanted = call.parameters["sub"].orEmpty()
            val entry = subtitlesFor(track).firstOrNull { it.id == wanted }
                ?: run { call.respondJson(HttpStatusCode.NotFound, errorJson("Subtitle not found")); return@get }
            val vtt = withContext(Dispatchers.IO) { Subtitles.readAsVtt(entry) }
            call.respondBytes(vtt.toByteArray(Charsets.UTF_8), ContentType.parse("text/vtt; charset=utf-8"))
        }
    }

    private suspend fun subtitlesFor(track: ServerTrack): List<Subtitles.Entry> =
        if (track.kind != TrackKind.LOCAL) emptyList() else withContext(Dispatchers.IO) { runCatching { Subtitles.find(track.path) }.getOrDefault(emptyList()) }

    private suspend fun ApplicationCall.streamTrack(isHead: Boolean) {
        if (authenticatedForMedia() == null) { respondJson(HttpStatusCode.Unauthorized, errorJson("Authentication required")); return }
        val track = store.track(parameters.getAll("id")?.firstOrNull().orEmpty())
        if (track == null) { respondJson(HttpStatusCode.NotFound, errorJson("Track not found")); return }
        // `variant=audio`: the sound of a video only (made now if needed, a second or two).
        // `variant=video`: the 720p copy when it is ready; the original otherwise.
        // `variant=low`: ~96 kbit/s sound for slow connections (made now if needed); files that are
        // already small are sent as they are.
        val variant = when (StreamVariants.Kind.of(parameters["variant"])) {
            StreamVariants.Kind.AUDIO -> streamVariants.ensure(track, StreamVariants.Kind.AUDIO)?.let { StreamVariants.Kind.AUDIO to it }
            StreamVariants.Kind.LOW -> streamVariants.ensure(track, StreamVariants.Kind.LOW)?.let { StreamVariants.Kind.LOW to it }
            StreamVariants.Kind.VIDEO -> streamVariants.ready(track, StreamVariants.Kind.VIDEO)?.let { StreamVariants.Kind.VIDEO to it }
            null -> null
        }
        val total = variant?.second?.length() ?: track.sizeBytes
        val mime = variant?.first?.mimeType ?: track.mimeType
        val range = parseRangeHeader(request.headers[HttpHeaders.Range], total)
        respond(object : OutgoingContent.WriteChannelContent() {
            override val contentType: ContentType =
                mime?.let { runCatching { ContentType.parse(it) }.getOrNull() } ?: ContentType.Application.OctetStream
            override val status: HttpStatusCode = if (range != null) HttpStatusCode.PartialContent else HttpStatusCode.OK
            override val contentLength: Long? = if (range != null) range.endInclusive - range.start + 1 else total
            override val headers = HeadersBuilder().apply {
                set(HttpHeaders.AcceptRanges, "bytes")
                set("X-Resona-Variant", variant?.first?.id ?: "original")
                // The bytes behind one URL never change (copies are keyed by the source file), so
                // the browser and Media3 may keep what they fetched.
                set(HttpHeaders.CacheControl, "private, max-age=86400")
                if (range != null) set(HttpHeaders.ContentRange, "bytes ${range.start}-${range.endInclusive}/$total")
            }.build()
            override suspend fun writeTo(channel: ByteWriteChannel) {
                if (isHead) return
                val length = if (range != null) range.endInclusive - range.start + 1 else total
                val input = if (variant != null) {
                    withContext(Dispatchers.IO) {
                        java.io.RandomAccessFile(variant.second, "r").let { raf ->
                            raf.seek(range?.start ?: 0L)
                            java.nio.channels.Channels.newInputStream(raf.channel)
                        }
                    }
                } else scanner.openStream(track, range?.start)
                input?.use { streamBytes(it, length, channel) }
            }
        })
    }

    private suspend fun streamBytes(input: InputStream, length: Long, channel: ByteWriteChannel) {
        val buf = ByteArray(64 * 1024)
        var remaining = length
        while (remaining > 0) {
            val n = withContext(Dispatchers.IO) {
                input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
            }
            if (n < 0) break
            channel.writeFully(buf, 0, n)
            remaining -= n
        }
    }

    // --- users ---------------------------------------------------------------------------------------

    private fun Route.userRoutes() {
        get("/api/users") {
            val user = call.authenticated() ?: run { call.respondJson(HttpStatusCode.Unauthorized, errorJson("Authentication required")); return@get }
            if (user.role != ServerUser.ROLE_ADMIN) { call.respondJson(HttpStatusCode.Forbidden, errorJson("Admin required")); return@get }
            call.respondJson(HttpStatusCode.OK, store.users().map { userJson(it) })
        }
        post("/api/users") {
            val user = call.authenticated() ?: run { call.respondJson(HttpStatusCode.Unauthorized, errorJson("Authentication required")); return@post }
            if (user.role != ServerUser.ROLE_ADMIN) { call.respondJson(HttpStatusCode.Forbidden, errorJson("Admin required")); return@post }
            val obj = parseJsonObject(call.receiveText())
            val username = obj?.str("username")?.trim()
            val password = obj?.str("password")
            val role = obj?.str("role")?.takeIf { it.isNotBlank() } ?: ServerUser.ROLE_USER
            if (username.isNullOrEmpty() || password.isNullOrEmpty()) { call.respondJson(HttpStatusCode.BadRequest, errorJson("Missing username or password")); return@post }
            if (role != ServerUser.ROLE_USER && role != ServerUser.ROLE_ADMIN) { call.respondJson(HttpStatusCode.BadRequest, errorJson("Invalid role")); return@post }
            val hash = withContext(Dispatchers.Default) { BCrypt.hashpw(password, BCrypt.gensalt()) }
            val newUser = ServerUser(id = "user-" + UUID.randomUUID(), username = username, role = role, createdAtMs = System.currentTimeMillis())
            try {
                store.createUser(newUser, hash)
            } catch (e: SQLException) {
                if (e.isIntegrityConstraint()) { call.respondJson(HttpStatusCode.Conflict, errorJson("Username already exists")); return@post }
                throw e
            }
            activity.record("users", "Added ${role} “${username}”", user.username)
            call.respondJson(HttpStatusCode.Created, userJson(newUser))
        }
        delete("/api/users/{id}") {
            val user = call.authenticated() ?: run { call.respondJson(HttpStatusCode.Unauthorized, errorJson("Authentication required")); return@delete }
            if (user.role != ServerUser.ROLE_ADMIN) { call.respondJson(HttpStatusCode.Forbidden, errorJson("Admin required")); return@delete }
            val id = call.parameters.getAll("id")?.firstOrNull().orEmpty()
            if (id.isEmpty()) { call.respondJson(HttpStatusCode.BadRequest, errorJson("Missing user id")); return@delete }
            if (id == user.id) { call.respondJson(HttpStatusCode.BadRequest, errorJson("Cannot delete the signed-in user")); return@delete }
            val target = store.user(id) ?: run { call.respondJson(HttpStatusCode.NotFound, errorJson("User not found")); return@delete }
            store.deleteUser(id)
            activity.record("users", "Deleted user “${target.username}”", user.username)
            call.respond(HttpStatusCode.NoContent)
        }
        post("/api/users/{id}/password") {
            val user = call.authenticated() ?: run { call.respondJson(HttpStatusCode.Unauthorized, errorJson("Authentication required")); return@post }
            if (user.role != ServerUser.ROLE_ADMIN) { call.respondJson(HttpStatusCode.Forbidden, errorJson("Admin required")); return@post }
            val id = call.parameters.getAll("id")?.firstOrNull().orEmpty()
            val obj = parseJsonObject(call.receiveText())
            val password = obj?.str("password")
            if (id.isEmpty() || password.isNullOrEmpty()) { call.respondJson(HttpStatusCode.BadRequest, errorJson("Missing password")); return@post }
            val target = store.user(id) ?: run { call.respondJson(HttpStatusCode.NotFound, errorJson("User not found")); return@post }
            val hash = withContext(Dispatchers.Default) { BCrypt.hashpw(password, BCrypt.gensalt()) }
            store.updateUserPassword(id, hash)
            store.deleteSessionsForUser(id)
            activity.record("users", "Reset the password of “${target.username}”", user.username)
            call.respond(HttpStatusCode.NoContent)
        }
    }

    // --- admin ---------------------------------------------------------------------------------------

    private fun Route.adminRoutes() {
        post("/api/admin/rescan") {
            val user = call.authenticated() ?: run { call.respondJson(HttpStatusCode.Unauthorized, errorJson("Authentication required")); return@post }
            if (user.role != ServerUser.ROLE_ADMIN) { call.respondJson(HttpStatusCode.Forbidden, errorJson("Admin required")); return@post }
            if (scanState.running) { call.respondJson(HttpStatusCode.Conflict, errorJson("A scan is already running")); return@post }
            val count = scanLibrary("manual", user.username)
            call.respondJson(HttpStatusCode.OK, jsonOf("tracks" to count))
        }
    }

    // --- web app (player + dashboard) -------------------------------------------------------------------

    /**
     * Serves the browser player at `/` and the admin console at `/dashboard`, plus their static
     * assets from `classpath:web/`. The player is the cross-platform client (Linux/macOS/Windows)
     * and works for audio and video tracks alike.
     */
    private fun Route.webRoutes() {
        get("/") { call.serveWeb("index.html") }
        get("/dashboard") { call.serveWeb("dashboard.html") }
        get("/favicon.ico") { call.respond(HttpStatusCode.NoContent) }
        get("/web/{path...}") {
            val parts = call.parameters.getAll("path").orEmpty()
            if (parts.isEmpty()) { call.respondJson(HttpStatusCode.NotFound, errorJson("Not found")); return@get }
            call.serveWeb(parts.joinToString("/"))
        }
    }

    private suspend fun ApplicationCall.serveWeb(name: String) {
        val safe = name.replace("..", "").trimStart('/')
        val bytes = javaClass.classLoader.getResourceAsStream("web/$safe")?.use { it.readBytes() }
            ?: run { respondJson(HttpStatusCode.NotFound, errorJson("Not found")); return }
        // The app is self-contained: no third-party scripts, styles, media or frames. Tokens ride in
        // media URLs, so never leak them through the Referer header.
        response.headers.append("Referrer-Policy", "no-referrer")
        response.headers.append("X-Content-Type-Options", "nosniff")
        response.headers.append("X-Frame-Options", "DENY")
        response.headers.append(
            "Content-Security-Policy",
            "default-src 'self'; img-src 'self' data:; media-src 'self'; style-src 'self' 'unsafe-inline'; " +
                "script-src 'self'; connect-src 'self'; frame-ancestors 'none'",
        )
        if (safe.endsWith(".html")) {
            response.headers.append(HttpHeaders.CacheControl, "no-store")
            respondBytes(versionAssetUrls(bytes), contentTypeFor(safe))
            return
        }
        val stamp = request.queryParameters["v"]
        if (stamp != null && stamp == assetVersion(safe)) {
            // A versioned URL (see versionAssetUrls) never changes content: cache it for good. Proxies
            // that rewrite Cache-Control (e.g. Cloudflare's browser TTL) can't serve stale files,
            // because an upgrade changes the URL.
            response.headers.append(HttpHeaders.CacheControl, "public, max-age=31536000, immutable")
        } else {
            // Revalidate every time so an upgraded server never runs with stale scripts; unchanged
            // files answer 304 without a body.
            val etag = "\"" + java.util.zip.CRC32().apply { update(bytes) }.value.toString(16) + "-" + bytes.size + "\""
            response.headers.append(HttpHeaders.CacheControl, "no-cache")
            response.headers.append(HttpHeaders.ETag, etag)
            if (request.headers[HttpHeaders.IfNoneMatch] == etag) { respond(HttpStatusCode.NotModified); return }
        }
        respondBytes(bytes, contentTypeFor(safe))
    }

    private val assetVersions = ConcurrentHashMap<String, String>()

    /** A short hash of a bundled web asset's bytes, or null when there is no such asset. */
    private fun assetVersion(name: String): String? = assetVersions[name] ?: run {
        val bytes = javaClass.classLoader.getResourceAsStream("web/${name.replace("..", "").trimStart('/')}")?.use { it.readBytes() }
            ?: return null
        java.util.zip.CRC32().apply { update(bytes) }.value.toString(36).also { assetVersions[name] = it }
    }

    /** Adds `?v=<hash>` to the page's `/web/...` script and stylesheet URLs, so each upgrade loads fresh files. */
    private fun versionAssetUrls(html: ByteArray): ByteArray =
        ASSET_REF.replace(html.decodeToString()) { m ->
            val v = assetVersion(m.groupValues[2]) ?: return@replace m.value
            "${m.groupValues[1]}=\"/web/${m.groupValues[2]}?v=$v\""
        }.encodeToByteArray()

    private fun contentTypeFor(name: String): ContentType = when {
        name.endsWith(".html") -> ContentType.Text.Html
        name.endsWith(".css") -> ContentType.Text.CSS
        name.endsWith(".js") -> ContentType.parse("application/javascript; charset=utf-8")
        name.endsWith(".svg") -> ContentType.parse("image/svg+xml")
        name.endsWith(".png") -> ContentType.Image.PNG
        name.endsWith(".webmanifest") -> ContentType.parse("application/manifest+json")
        else -> ContentType.Application.OctetStream
    }

    // --- upload ------------------------------------------------------------------------------------------

    private fun sanitizeUploadName(raw: String?): String {
        val leaf = File(raw.orEmpty()).name.trim()
        val cleaned = leaf.replace(Regex("[^A-Za-z0-9._-]"), "_").trimStart('.')
        return if (cleaned.isBlank() || cleaned == "." || cleaned == "..") "upload.bin" else cleaned
    }

    private fun Route.uploadRoutes() {
        post("/api/tracks/upload") {
            val uploader = call.authenticated() ?: run { call.respondJson(HttpStatusCode.Unauthorized, errorJson("Authentication required")); return@post }
            val name = sanitizeUploadName(call.request.queryParameters["file"])
            val ext = File(name).extension.lowercase()
            if (ext !in ALLOWED_UPLOAD_EXTENSIONS) {
                call.respondJson(HttpStatusCode.BadRequest, errorJson("Unsupported media format: .$ext")); return@post
            }
            val maxMb = System.getenv("RESONA_MAX_UPLOAD_MB")?.toLongOrNull()?.takeIf { it > 0 } ?: 512L
            val maxBytes = maxMb * 1024L * 1024L
            uploadsDir.mkdirs()
            val target = File(uploadsDir, name)
            val uploadsCanonical = uploadsDir.canonicalFile.toPath()
            if (!target.canonicalFile.toPath().startsWith(uploadsCanonical)) {
                call.respondJson(HttpStatusCode.BadRequest, errorJson("Invalid filename")); return@post
            }
            val tempFile = File(uploadsDir, ".part-${UUID.randomUUID()}")
            val channel = call.receiveChannel()
            var totalBytes = 0L
            try {
                withContext(Dispatchers.IO) {
                    FileOutputStream(tempFile).use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = channel.readAvailable(buf, 0, buf.size)
                            if (n < 0) break
                            totalBytes += n
                            if (totalBytes > maxBytes) {
                                throw UploadTooLargeException(maxMb)
                            }
                            out.write(buf, 0, n)
                        }
                    }
                }
                if (totalBytes == 0L) {
                    tempFile.delete()
                    call.respondJson(HttpStatusCode.BadRequest, errorJson("Empty upload")); return@post
                }
                withContext(Dispatchers.IO) {
                    Files.move(tempFile.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            } catch (tooBig: UploadTooLargeException) {
                tempFile.delete()
                call.respondJson(HttpStatusCode.PayloadTooLarge, errorJson("Upload exceeds ${tooBig.maxMb} MB limit")); return@post
            } catch (t: Throwable) {
                tempFile.delete()
                call.respondJson(HttpStatusCode.InternalServerError, errorJson("Upload failed: ${t.message}")); return@post
            }
            val tracks = withContext(Dispatchers.IO) { scanner.scanRoot(ScanRoot.Local(target)) }
            if (tracks.isEmpty()) {
                target.delete()
                call.respondJson(HttpStatusCode.BadRequest, errorJson("Unsupported or unreadable media file")); return@post
            }
            store.upsertTracks(tracks)
            application.launch { enrich(tracks) }
            if (tracks.any { streamVariants.eligible(it) }) streamVariants.schedule(store.tracks())
            activity.record("library", "Uploaded “${target.name}”", uploader.username)
            call.respondJson(HttpStatusCode.OK, jsonOf("ok" to true, "file" to target.name, "trackCount" to tracks.size))
        }
    }

    private class UploadTooLargeException(val maxMb: Long) : RuntimeException()

    // --- artwork -------------------------------------------------------------------------------------

    private val artworkCache = app.resona.server.media.ArtworkSizes()

    /**
     * Artwork with cache headers. Players ask for `?size=` (in px) and get a small JPEG, made once and
     * kept in memory; with `?v=<artVersion>` in the URL the image can be cached for a long time.
     */
    private suspend fun ApplicationCall.respondArtwork(blob: ByteArray, mime: String, key: String) {
        val size = request.queryParameters["size"]?.toIntOrNull()?.coerceIn(64, 1200)
        val versioned = request.queryParameters["v"] != null
        val (bytes, type) = if (size != null) withContext(Dispatchers.Default) { artworkCache.resized(key, blob, mime, size) } else blob to mime
        val etag = "\"" + blob.size.toString(16) + "-" + (size ?: 0) + "\""
        response.headers.append(HttpHeaders.CacheControl, if (versioned) "private, max-age=2592000, immutable" else "private, max-age=300")
        response.headers.append(HttpHeaders.ETag, etag)
        if (request.headers[HttpHeaders.IfNoneMatch] == etag) { respond(HttpStatusCode.NotModified); return }
        respondBytes(bytes, ContentType.parse(type))
    }

    // --- auth helpers --------------------------------------------------------------------------------

    /** The session token, from the `Authorization: Bearer` header only (never from a URL). */
    private fun ApplicationCall.requestToken(): String? {
        val header = request.headers[HttpHeaders.Authorization]
        return header?.substringAfter("Bearer ", "").takeIf { !it.isNullOrEmpty() }
    }

    /** Media routes: a session (header) or a media token (`?mt=`) whose session is still live. */
    internal suspend fun ApplicationCall.authenticatedForMedia(): ServerUser? {
        authenticated()?.let { return it }
        val mt = request.queryParameters["mt"]?.takeIf { it.isNotEmpty() } ?: return null
        val grant = mediaTokens.resolve(mt) ?: return null
        val session = store.session(grant.sessionHash) ?: return null
        if (session.expiresEpochMs < System.currentTimeMillis()) return null
        return store.user(grant.userId)
    }

    private val lastTouched = ConcurrentHashMap<String, Long>()

    internal suspend fun ApplicationCall.authenticated(): ServerUser? {
        val token = requestToken() ?: return null
        val session = sessions.findByToken(token) ?: return null
        val now = System.currentTimeMillis()
        // Record "last seen" for the dashboard at most once a minute per session.
        val last = lastTouched[session.tokenHash]
        if (last == null || now - last > 60_000L) {
            lastTouched[session.tokenHash] = now
            if (lastTouched.size > 10_000) lastTouched.clear()
            runCatching {
                store.touchSession(session.tokenHash, now)
                // Sliding expiry: active sessions stay signed in, up to SESSION_MAX_AGE_MS after sign-in.
                if (session.expiresEpochMs - now < SESSION_IDLE_MS / 2) {
                    val created = store.sessionCreatedAt(session.tokenHash) ?: now
                    val extended = minOf(now + SESSION_IDLE_MS, created + SESSION_MAX_AGE_MS)
                    if (extended > session.expiresEpochMs) store.extendSession(session.tokenHash, extended)
                }
            }
        }
        return store.user(session.userId)
    }

    /** SHA-256 of the caller's token, or null when the request carries none. */
    internal fun ApplicationCall.currentSessionHash(): String? = requestToken()?.let { sessions.sha256Hex(it) }

    internal companion object {
        /** Server version shown on the dashboard (jar manifest, else `dev`). */
        private val ASSET_REF = Regex("""(src|href)="/web/([A-Za-z0-9_./-]+\.(?:js|css))"""")
        val VERSION: String = ServerApi::class.java.`package`?.implementationVersion ?: "dev"
        const val MAX_THUMBNAIL_BYTES = 2 * 1024 * 1024
        const val MIN_PASSWORD_LENGTH = 8
        val SESSION_IDLE_MS: Long = SessionManager.IDLE_MS
        val SESSION_MAX_AGE_MS: Long = SessionManager.MAX_AGE_MS
        const val MAX_LOGIN_ATTEMPTS = 10
        const val LOGIN_WINDOW_MS = 60_000L
        val ALLOWED_UPLOAD_EXTENSIONS = setOf(
            "mp3", "m4a", "m4b", "mp4", "alac", "webm", "mkv", "aac", "flac", "wav",
            "ogg", "oga", "opus", "aiff", "aif", "wma", "ape", "wv", "mpc", "dsf", "dff",
        )
    }
}
