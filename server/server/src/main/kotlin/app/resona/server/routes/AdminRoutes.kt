package app.resona.server.routes

import app.resona.server.admin.ActivityLog
import app.resona.server.admin.JobRegistry
import app.resona.server.http.parseJsonObject
import app.resona.server.http.respondJson
import app.resona.server.http.str
import app.resona.server.shared.ScanRoot
import app.resona.server.shared.ServerUser
import app.resona.server.shared.TrackKind
import app.resona.server.shared.TrackStatus
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receiveText
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import app.resona.server.tools.ToolManager
import kotlinx.serialization.json.booleanOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * Admin-only API behind the dashboard: server overview, library health, background jobs,
 * sessions and devices, roles, and the activity feed. Every route requires an admin session.
 */
internal class AdminRoutes(private val api: ServerApi) {

    fun install(route: Route) = with(route) {
        get("/api/admin/overview") {
            call.requireAdmin() ?: return@get
            call.respondJson(HttpStatusCode.OK, overview())
        }

        get("/api/admin/library") {
            call.requireAdmin() ?: return@get
            val filter = call.parameters["filter"]?.lowercase() ?: "all"
            val q = call.parameters["q"]?.trim()?.lowercase().orEmpty()
            val offset = call.parameters["offset"]?.toIntOrNull()?.coerceAtLeast(0) ?: 0
            val limit = call.parameters["limit"]?.toIntOrNull()?.coerceIn(1, 1000) ?: 200
            val all = withContext(Dispatchers.IO) { api.store.libraryStatus() }
            val matching = all.filter { matchesFilter(it, filter) }
                .filter { q.isEmpty() || it.title.lowercase().contains(q) || it.artistName.lowercase().contains(q) || it.albumTitle.orEmpty().lowercase().contains(q) }
            val counts = jsonOf(
                "all" to all.size,
                "missing-lyrics" to all.count { !it.hasLyrics },
                "plain-only" to all.count { it.hasLyrics && !it.hasSyncedLyrics },
                "missing-artwork" to all.count { !it.hasArtwork },
                "videos" to all.count { it.isVideo },
            )
            call.respondJson(
                HttpStatusCode.OK,
                jsonOf(
                    "total" to matching.size,
                    "counts" to counts,
                    "items" to JsonArray(matching.drop(offset).take(limit).map { statusJson(it) }),
                ),
            )
        }

        get("/api/admin/jobs") {
            call.requireAdmin() ?: return@get
            call.respondJson(HttpStatusCode.OK, JsonArray(api.jobs.list().map { jobJson(it) }))
        }

        post("/api/admin/jobs/lyrics") {
            val admin = call.requireAdmin() ?: return@post
            val ids = requestedTrackIds(call)
            val targets = withContext(Dispatchers.IO) { api.store.libraryStatus() }
                .filter { if (ids != null) it.trackId in ids else !it.hasLyrics }
                .mapNotNull { api.store.track(it.trackId) }
            startJob(call, admin, JOB_LYRICS, "Fetch missing lyrics", targets.size) { job ->
                for (track in targets) {
                    if (job.cancelRequested) return@startJob
                    runCatching { api.enrichLyrics(listOf(track)) }
                    if (api.store.lyrics(track.id) != null) job.succeeded++ else job.failed++
                    job.processed++
                }
            }
        }

        post("/api/admin/jobs/artwork") {
            val admin = call.requireAdmin() ?: return@post
            val ids = requestedTrackIds(call)
            val targets = withContext(Dispatchers.IO) { api.store.libraryStatus() }
                .filter { if (ids != null) it.trackId in ids else !it.hasArtwork }
                .mapNotNull { api.store.trackWithCoverArt(it.trackId) }
            startJob(call, admin, JOB_ARTWORK, "Find missing artwork", targets.size) { job ->
                for (track in targets) {
                    if (job.cancelRequested) return@startJob
                    runCatching { api.enrichMetadata(listOf(track)) }
                    if (api.store.thumbnail(track.id) != null) job.succeeded++ else job.failed++
                    job.processed++
                }
            }
        }

        post("/api/admin/jobs/{id}/cancel") {
            call.requireAdmin() ?: return@post
            val job = api.jobs.get(call.parameters["id"].orEmpty())
                ?: run { call.respondJson(HttpStatusCode.NotFound, errorJson("Job not found")); return@post }
            job.cancelRequested = true
            call.respondJson(HttpStatusCode.OK, jobJson(job))
        }

        get("/api/admin/sessions") {
            call.requireAdmin() ?: return@get
            val current = with(api) { call.currentSessionHash() }
            val now = System.currentTimeMillis()
            val list = api.store.sessionDetails().filter { it.expiresEpochMs >= now }.map { s ->
                jsonOf(
                    "id" to s.tokenHash.take(SESSION_ID_LENGTH),
                    "userId" to s.userId,
                    "username" to s.username,
                    "createdAtMs" to s.createdAtMs,
                    "lastSeenMs" to s.lastSeenMs,
                    "expiresAtMs" to s.expiresEpochMs,
                    "userAgent" to s.userAgent,
                    "ip" to s.ip,
                    "current" to (s.tokenHash == current),
                )
            }
            call.respondJson(HttpStatusCode.OK, JsonArray(list))
        }

        delete("/api/admin/sessions/{id}") {
            val admin = call.requireAdmin() ?: return@delete
            val id = call.parameters["id"].orEmpty()
            if (id.length != SESSION_ID_LENGTH) { call.respondJson(HttpStatusCode.BadRequest, errorJson("Invalid session id")); return@delete }
            val target = api.store.sessionDetails().firstOrNull { it.tokenHash.startsWith(id) }
                ?: run { call.respondJson(HttpStatusCode.NotFound, errorJson("Session not found")); return@delete }
            api.store.deleteSession(target.tokenHash)
            api.activity.record("sessions", "Signed out a session of “${target.username}”", admin.username)
            call.respondJson(HttpStatusCode.OK, jsonOf("ok" to true))
        }

        post("/api/users/{id}/signout") {
            val admin = call.requireAdmin() ?: return@post
            val target = api.store.user(call.parameters["id"].orEmpty())
                ?: run { call.respondJson(HttpStatusCode.NotFound, errorJson("User not found")); return@post }
            api.store.deleteSessionsForUser(target.id)
            api.activity.record("sessions", "Signed “${target.username}” out of all devices", admin.username)
            call.respondJson(HttpStatusCode.OK, jsonOf("ok" to true))
        }

        post("/api/users/{id}/role") {
            val admin = call.requireAdmin() ?: return@post
            val target = api.store.user(call.parameters["id"].orEmpty())
                ?: run { call.respondJson(HttpStatusCode.NotFound, errorJson("User not found")); return@post }
            val role = parseJsonObject(call.receiveText())?.str("role")
            if (role != ServerUser.ROLE_ADMIN && role != ServerUser.ROLE_USER) {
                call.respondJson(HttpStatusCode.BadRequest, errorJson("Role must be admin or user")); return@post
            }
            if (role == ServerUser.ROLE_USER && target.role == ServerUser.ROLE_ADMIN &&
                api.store.users().count { it.role == ServerUser.ROLE_ADMIN } <= 1
            ) {
                call.respondJson(HttpStatusCode.BadRequest, errorJson("The server needs at least one admin")); return@post
            }
            api.store.updateUserRole(target.id, role)
            api.activity.record("users", "Changed “${target.username}” to ${role}", admin.username)
            call.respondJson(HttpStatusCode.OK, userJson(target.copy(role = role)))
        }

        get("/api/admin/activity") {
            call.requireAdmin() ?: return@get
            val limit = call.parameters["limit"]?.toIntOrNull() ?: 50
            call.respondJson(HttpStatusCode.OK, JsonArray(api.activity.recent(limit).map { activityJson(it) }))
        }

        // --- tools and settings ---------------------------------------------------------------------

        get("/api/admin/tools") {
            call.requireAdmin() ?: return@get
            val fresh = call.parameters["fresh"] == "1"
            val list = withContext(Dispatchers.IO) { api.tools.statuses(fresh) }
            call.respondJson(HttpStatusCode.OK, JsonArray(list.map { toolJson(it) }))
        }

        // Installs (or updates) yt-dlp / ffmpeg in the data folder; runs in the background.
        post("/api/admin/tools/{id}/install") {
            val admin = call.requireAdmin() ?: return@post
            val tool = ToolManager.Tool.of(call.parameters["id"].orEmpty())
                ?: run { call.respondJson(HttpStatusCode.NotFound, errorJson("Unknown tool")); return@post }
            if (api.tools.isInstalling(tool)) { call.respondJson(HttpStatusCode.Conflict, errorJson("Already installing")); return@post }
            val wasAvailable = api.tools.status(tool).available
            api.application.launch {
                runCatching { api.tools.install(tool) }.fold(
                    onSuccess = { v -> api.activity.record("settings", (if (wasAvailable) "Updated " else "Installed ") + "${tool.id} $v", admin.username) },
                    onFailure = { t -> api.activity.record("settings", "Couldn’t install ${tool.id}: ${t.message}", admin.username, level = "error") },
                )
            }
            call.respondJson(HttpStatusCode.Accepted, toolJson(api.tools.status(tool)))
        }

        get("/api/admin/settings") {
            call.requireAdmin() ?: return@get
            call.respondJson(HttpStatusCode.OK, settingsJson())
        }

        put("/api/admin/settings") {
            val admin = call.requireAdmin() ?: return@put
            val obj = parseJsonObject(runCatching { call.receiveText() }.getOrNull().orEmpty())
                ?: run { call.respondJson(HttpStatusCode.BadRequest, errorJson("Expected a JSON object")); return@put }
            obj["linkImport"]?.jsonPrimitive?.booleanOrNull?.let { on ->
                withContext(Dispatchers.IO) { api.store.setSetting(LinkImports.SETTING_ENABLED, if (on) "true" else null) }
                api.activity.record("settings", "Link import turned " + (if (on) "on" else "off"), admin.username)
            }
            call.respondJson(HttpStatusCode.OK, settingsJson())
        }
    }

    private fun settingsJson() = jsonOf(
        "linkImport" to api.linkImports.enabled,
        "linkImportLockedOn" to api.config.enableLinkImport,
    )

    private fun toolJson(s: ToolManager.Status) = jsonOf(
        "id" to s.tool.id, "available" to s.available, "version" to s.version, "source" to s.source,
        "installable" to s.installable, "installing" to api.tools.isInstalling(s.tool), "hint" to s.hint,
    )

    // --- helpers ---------------------------------------------------------------------------------

    private suspend fun ApplicationCall.requireAdmin(): ServerUser? {
        val user = with(api) { authenticated() }
        if (user == null) { respondJson(HttpStatusCode.Unauthorized, errorJson("Authentication required")); return null }
        if (user.role != ServerUser.ROLE_ADMIN) { respondJson(HttpStatusCode.Forbidden, errorJson("Admin required")); return null }
        return user
    }

    private suspend fun requestedTrackIds(call: ApplicationCall): Set<String>? {
        val body = runCatching { call.receiveText() }.getOrNull().orEmpty()
        val ids = parseJsonObject(body)?.get("trackIds")?.let { el ->
            runCatching { el.jsonArray.mapNotNull { it.jsonPrimitive.content.takeIf(String::isNotBlank) } }.getOrNull()
        }
        return ids?.takeIf { it.isNotEmpty() }?.toSet()
    }

    private suspend fun startJob(
        call: ApplicationCall,
        admin: ServerUser,
        kind: String,
        title: String,
        total: Int,
        work: suspend (JobRegistry.Job) -> Unit,
    ) {
        if (total == 0) { call.respondJson(HttpStatusCode.OK, jsonOf("started" to false, "message" to "Nothing to do")); return }
        val job = api.jobs.start(kind, title, total)
            ?: run { call.respondJson(HttpStatusCode.Conflict, errorJson("A job like this is already running")); return }
        api.activity.record("jobs", "Started “$title” for $total song(s)", admin.username)
        api.application.launch(Dispatchers.IO) {
            try {
                work(job)
                if (job.cancelRequested) {
                    job.finish(JobRegistry.STATE_CANCELLED, "Stopped after ${job.processed} of ${job.total}")
                } else {
                    job.finish(JobRegistry.STATE_DONE, "${job.succeeded} found, ${job.failed} not found")
                }
                api.activity.record("jobs", "“$title” finished: ${job.message}")
            } catch (t: Throwable) {
                job.finish(JobRegistry.STATE_FAILED, t.message ?: t.javaClass.simpleName)
                api.activity.record("jobs", "“$title” failed", level = "error")
            }
        }
        call.respondJson(HttpStatusCode.Accepted, jsonOf("started" to true, "job" to jobJson(job)))
    }

    private fun matchesFilter(t: TrackStatus, filter: String): Boolean = when (filter) {
        "missing-lyrics" -> !t.hasLyrics
        "plain-only" -> t.hasLyrics && !t.hasSyncedLyrics
        "missing-artwork" -> !t.hasArtwork
        "videos" -> t.isVideo
        else -> true
    }

    private suspend fun overview(): JsonObject {
        val status = withContext(Dispatchers.IO) { api.store.libraryStatus() }
        val users = api.store.users()
        val now = System.currentTimeMillis()
        val sessions = api.store.sessionDetails().filter { it.expiresEpochMs >= now }
        val uploadsBytes = withContext(Dispatchers.IO) { folderSize(api.uploadsDir) }
        val roots = api.allScanRoots.map { root ->
            when (root) {
                is ScanRoot.Local -> {
                    val prefix = runCatching { root.path.canonicalPath }.getOrDefault(root.path.absolutePath)
                    val count = status.count { it.kind == TrackKind.LOCAL && it.path.startsWith(prefix) }
                    val isUploads = runCatching { root.path.canonicalFile == api.uploadsDir.canonicalFile }.getOrDefault(false)
                    jsonOf(
                        "kind" to if (isUploads) "uploads" else "folder",
                        "label" to root.path.absolutePath,
                        "tracks" to count,
                        "available" to root.path.exists(),
                    )
                }
                is ScanRoot.WebDav -> jsonOf(
                    "kind" to "webdav",
                    "label" to withoutUserInfo(root.url),
                    "tracks" to status.count { it.kind == TrackKind.WEBDAV },
                    "available" to null,
                )
            }
        }
        val scan = api.scanState
        return jsonOf(
            "server" to jsonOf(
                "version" to ServerApi.VERSION,
                "startedAtMs" to api.startedAtMs,
                "uptimeMs" to (now - api.startedAtMs),
                "host" to api.config.host,
                "port" to api.config.port,
                "dataDir" to api.config.dataDir.absolutePath,
                "ytDlp" to api.tools.status(ToolManager.Tool.YT_DLP).available,
                "ffmpeg" to api.tools.status(ToolManager.Tool.FFMPEG).available,
                "aria2c" to api.tools.status(ToolManager.Tool.ARIA2C).available,
                "linkImport" to api.linkImports.enabled,
                "lookups" to JsonArray(listOf(JsonPrimitive("MusicBrainz"), JsonPrimitive("Cover Art Archive"), JsonPrimitive("LrcLib"))),
            ),
            "library" to jsonOf(
                "tracks" to status.size,
                "albums" to api.store.albums().size,
                "artists" to api.store.artists().size,
                "videos" to status.count { it.isVideo },
                "totalBytes" to status.sumOf { it.sizeBytes },
                "uploadsBytes" to uploadsBytes,
                "withLyrics" to status.count { it.hasLyrics },
                "withSyncedLyrics" to status.count { it.hasSyncedLyrics },
                "withArtwork" to status.count { it.hasArtwork },
                "addedLast7Days" to status.count { now - it.addedAtMs <= TimeUnit.DAYS.toMillis(7) },
            ),
            "users" to jsonOf(
                "total" to users.size,
                "admins" to users.count { it.role == ServerUser.ROLE_ADMIN },
                "activeSessions" to sessions.size,
                "activeUsers" to sessions.map { it.userId }.distinct().size,
            ),
            "scan" to jsonOf(
                "running" to scan.running,
                "lastAtMs" to scan.lastAtMs,
                "lastDurationMs" to scan.lastDurationMs,
                "lastTrackCount" to scan.lastTrackCount,
                "lastTrigger" to scan.lastTrigger,
                "roots" to JsonArray(roots),
            ),
        )
    }

    private fun statusJson(t: TrackStatus): JsonObject = jsonOf(
        "id" to t.trackId,
        "title" to t.title,
        "artistName" to t.artistName,
        "albumTitle" to t.albumTitle,
        "mimeType" to t.mimeType,
        "codec" to t.codec,
        "sizeBytes" to t.sizeBytes,
        "durationMs" to t.durationMs,
        "addedAtMs" to t.addedAtMs,
        "lyrics" to when { t.hasSyncedLyrics -> "synced"; t.hasLyrics -> "plain"; else -> "none" },
        "hasArtwork" to t.hasArtwork,
        "artVersion" to t.artVersion,
        "isVideo" to t.isVideo,
    )

    private fun jobJson(j: JobRegistry.Job): JsonObject = jsonOf(
        "id" to j.id, "kind" to j.kind, "title" to j.title, "state" to j.state, "total" to j.total,
        "processed" to j.processed, "succeeded" to j.succeeded, "failed" to j.failed,
        "startedAtMs" to j.startedAtMs, "finishedAtMs" to j.finishedAtMs, "message" to j.message,
    )

    private fun activityJson(e: ActivityLog.Entry): JsonObject = jsonOf(
        "id" to e.id, "atMs" to e.atMs, "level" to e.level, "kind" to e.kind, "actor" to e.actor, "message" to e.message,
    )

    private fun folderSize(dir: File): Long =
        if (!dir.exists()) 0L else dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    private fun withoutUserInfo(url: String): String = runCatching {
        val u = URI(url)
        URI(u.scheme, null, u.host, u.port, u.path, null, null).toString()
    }.getOrDefault("WebDAV")


    private companion object {
        const val JOB_LYRICS = "lyrics"
        const val JOB_ARTWORK = "artwork"
        /** Hex chars of the token hash the dashboard sees; enough to be unique, useless as a credential. */
        const val SESSION_ID_LENGTH = 16
    }
}
