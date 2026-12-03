package app.resona.server.routes

import app.resona.server.http.parseJsonObject
import app.resona.server.http.respondJson
import app.resona.server.http.str
import app.resona.server.shared.PlayEvent
import app.resona.server.shared.ServerUser
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receiveText
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Listening and watching history, and the admin's analytics built from it. Everything stays in
 * the server's own database: nothing is sent anywhere else.
 *
 * Players report a play once it has run for a few seconds (`POST /api/history` → `{id}`), then
 * update its listened time with the same id while it plays and when it stops.
 */
internal class HistoryRoutes(private val api: ServerApi) {

    fun install(route: Route) = with(route) {
        post("/api/history") {
            val user = call.requireUser() ?: return@post
            val obj = parseJsonObject(runCatching { call.receiveText() }.getOrNull().orEmpty())
                ?: run { call.respondJson(HttpStatusCode.BadRequest, errorJson("Expected a JSON object")); return@post }
            val durationMs = obj.long("durationMs")?.coerceIn(0, MAX_MS) ?: 0
            // Never more than the track's length (plus slack for seeking back), and never absurd.
            val cap = if (durationMs > 0) durationMs + 60_000 else MAX_MS
            val playedMs = (obj.long("playedMs") ?: 0).coerceIn(0, cap)
            val completed = obj["completed"]?.jsonPrimitive?.booleanOrNull ?: false
            val id = obj.long("id")
            if (id != null) {
                val ok = withContext(Dispatchers.IO) { api.store.updatePlay(id, user.id, playedMs, durationMs, completed) }
                if (!ok) { call.respondJson(HttpStatusCode.NotFound, errorJson("Play not found")); return@post }
                call.respondJson(HttpStatusCode.OK, jsonOf("id" to id))
                return@post
            }
            val track = api.store.track(obj.str("trackId").orEmpty())
                ?: run { call.respondJson(HttpStatusCode.NotFound, errorJson("Track not found")); return@post }
            val client = obj.str("client")?.trim()?.take(40)?.takeIf { it.isNotEmpty() }
            val deviceId = deviceIdOf(obj.str("deviceId"))
            val deviceName = obj.str("deviceName")?.trim()?.take(80)?.takeIf { it.isNotEmpty() }
            val newId = withContext(Dispatchers.IO) {
                api.store.insertPlay(
                    user.id, track, System.currentTimeMillis() - playedMs, playedMs,
                    durationMs.takeIf { it > 0 } ?: track.durationMs, completed, client, deviceId, deviceName,
                )
            }
            call.respondJson(HttpStatusCode.Created, jsonOf("id" to newId))
        }

        get("/api/history") {
            val user = call.requireUser() ?: return@get
            val limit = call.parameters["limit"]?.toIntOrNull()?.coerceIn(1, 200) ?: 50
            val before = call.parameters["before"]?.toLongOrNull()
            val device = call.parameters["deviceId"]
            val plays = withContext(Dispatchers.IO) { api.store.playHistory(user.id, limit, before, deviceId = device) }
            call.respondJson(HttpStatusCode.OK, JsonArray(withTracks(plays)))
        }

        get("/api/history/devices") {
            val user = call.requireUser() ?: return@get
            val devices = withContext(Dispatchers.IO) { api.store.playDevices(user.id) }
            call.respondJson(HttpStatusCode.OK, JsonArray(devices.map { deviceJson(it) }))
        }

        delete("/api/history") {
            val user = call.requireUser() ?: return@delete
            val removed = withContext(Dispatchers.IO) { api.store.deleteHistory(user.id) }
            call.respondJson(HttpStatusCode.OK, jsonOf("removed" to removed))
        }

        delete("/api/history/{id}") {
            val user = call.requireUser() ?: return@delete
            val id = call.parameters["id"]?.toLongOrNull()
                ?: run { call.respondJson(HttpStatusCode.BadRequest, errorJson("Bad id")); return@delete }
            val removed = withContext(Dispatchers.IO) { api.store.deleteHistory(user.id, id) }
            if (removed == 0) call.respondJson(HttpStatusCode.NotFound, errorJson("Play not found"))
            else call.respondJson(HttpStatusCode.OK, jsonOf("removed" to removed))
        }

        // --- admin ---------------------------------------------------------------------------------

        get("/api/admin/history") {
            call.requireAdmin() ?: return@get
            val limit = call.parameters["limit"]?.toIntOrNull()?.coerceIn(1, 500) ?: 100
            val before = call.parameters["before"]?.toLongOrNull()
            val userId = call.parameters["userId"]?.takeIf { it.isNotBlank() }
            val device = call.parameters["deviceId"]
            val plays = withContext(Dispatchers.IO) { api.store.playHistory(userId, limit, before, deviceId = device) }
            call.respondJson(HttpStatusCode.OK, JsonArray(plays.map { playJson(it) }))
        }

        get("/api/admin/history/devices") {
            call.requireAdmin() ?: return@get
            val userId = call.parameters["userId"]?.takeIf { it.isNotBlank() }
            val devices = withContext(Dispatchers.IO) { api.store.playDevices(userId) }
            call.respondJson(HttpStatusCode.OK, JsonArray(devices.map { deviceJson(it) }))
        }

        get("/api/admin/analytics") {
            call.requireAdmin() ?: return@get
            val days = call.parameters["days"]?.toIntOrNull()?.coerceIn(1, 365) ?: 30
            val userId = call.parameters["userId"]?.takeIf { it.isNotBlank() }
            val now = System.currentTimeMillis()
            val zone = ZoneId.systemDefault()
            val firstDay = LocalDate.now(zone).minusDays((days - 1).toLong())
            val since = firstDay.atStartOfDay(zone).toInstant().toEpochMilli()
            val plays = withContext(Dispatchers.IO) { api.store.playsSince(since, userId) }
            call.respondJson(HttpStatusCode.OK, analytics(plays, firstDay, days, zone, now))
        }
    }

    // --- analytics -------------------------------------------------------------------------------

    private fun analytics(plays: List<PlayEvent>, firstDay: LocalDate, days: Int, zone: ZoneId, now: Long): JsonObject {
        val counted = plays.filter { counts(it) }
        val dayOf = { e: PlayEvent -> Instant.ofEpochMilli(e.startedAtMs).atZone(zone).toLocalDate() }

        val perDay = (0 until days).map { firstDay.plusDays(it.toLong()) }.let { allDays ->
            val playsByDay = counted.groupingBy(dayOf).eachCount()
            val msByDay = plays.groupBy(dayOf).mapValues { (_, v) -> v.sumOf { it.playedMs } }
            allDays.map { d -> jsonOf("day" to d.toString(), "plays" to (playsByDay[d] ?: 0), "ms" to (msByDay[d] ?: 0L)) }
        }
        val byHour = IntArray(24).also { hours ->
            counted.forEach { hours[Instant.ofEpochMilli(it.startedAtMs).atZone(zone).hour]++ }
        }
        val topTracks = counted.groupBy { it.trackId }.map { (id, list) ->
            val last = list.last()
            jsonOf(
                "trackId" to id, "title" to last.title, "artistName" to last.artistName, "isVideo" to last.isVideo,
                "plays" to list.size, "ms" to list.sumOf { it.playedMs },
            ) to list.size
        }.sortedByDescending { it.second }.take(10).map { it.first }
        val topArtists = counted.groupBy { it.artistName }.map { (name, list) ->
            jsonOf("artistName" to name, "plays" to list.size, "ms" to list.sumOf { it.playedMs }) to list.size
        }.sortedByDescending { it.second }.take(10).map { it.first }
        val topUsers = plays.groupBy { it.userId }.map { (id, list) ->
            jsonOf(
                "userId" to id, "username" to (list.last().username ?: "Deleted user"),
                "plays" to list.count { counts(it) }, "ms" to list.sumOf { it.playedMs },
                "lastPlayedMs" to list.maxOf { it.startedAtMs },
            ) to list.sumOf { it.playedMs }
        }.sortedByDescending { it.second }.take(10).map { it.first }

        return jsonOf(
            "days" to days,
            "since" to firstDay.atStartOfDay(zone).toInstant().toEpochMilli(),
            "generatedAtMs" to now,
            "timeZone" to zone.id,
            "totals" to jsonOf(
                "plays" to counted.size,
                "sessions" to plays.size,
                "listenedMs" to plays.sumOf { it.playedMs },
                "videoMs" to plays.filter { it.isVideo }.sumOf { it.playedMs },
                "audioMs" to plays.filterNot { it.isVideo }.sumOf { it.playedMs },
                "activeUsers" to plays.map { it.userId }.distinct().size,
                "uniqueTracks" to counted.map { it.trackId }.distinct().size,
                "completionRate" to if (plays.isEmpty()) 0 else (plays.count { it.completed } * 100 / plays.size),
            ),
            "perDay" to JsonArray(perDay),
            "byHour" to JsonArray(byHour.map { kotlinx.serialization.json.JsonPrimitive(it) }),
            "topTracks" to JsonArray(topTracks),
            "topArtists" to JsonArray(topArtists),
            "topUsers" to JsonArray(topUsers),
        )
    }

    // --- helpers ---------------------------------------------------------------------------------

    /** History entries plus the current track (null once the file is gone), so players can replay. */
    private fun withTracks(plays: List<PlayEvent>): List<JsonObject> {
        val tracks = plays.map { it.trackId }.distinct().mapNotNull { api.store.track(it) }.associateBy { it.id }
        return plays.map { p -> JsonObject(playJson(p) + ("track" to (tracks[p.trackId]?.toJson() ?: kotlinx.serialization.json.JsonNull))) }
    }

    private fun playJson(p: PlayEvent) = jsonOf(
        "id" to p.id, "userId" to p.userId, "username" to p.username, "trackId" to p.trackId,
        "title" to p.title, "artistName" to p.artistName, "albumTitle" to p.albumTitle, "isVideo" to p.isVideo,
        "startedAtMs" to p.startedAtMs, "playedMs" to p.playedMs, "durationMs" to p.durationMs,
        "completed" to p.completed, "client" to p.client, "deviceId" to p.deviceId, "deviceName" to p.deviceName,
    )

    private fun deviceJson(d: app.resona.server.shared.PlayDevice) = jsonOf(
        "userId" to d.userId, "username" to d.username, "deviceId" to d.deviceId, "deviceName" to d.deviceName,
        "client" to d.client, "plays" to d.plays, "playedMs" to d.playedMs, "lastPlayedMs" to d.lastPlayedMs,
    )

    private fun JsonObject.long(key: String): Long? = this[key]?.let { runCatching { it.jsonPrimitive.longOrNull }.getOrNull() }

    private suspend fun ApplicationCall.requireUser(): ServerUser? {
        val user = with(api) { authenticated() }
        if (user == null) respondJson(HttpStatusCode.Unauthorized, errorJson("Authentication required"))
        return user
    }

    private suspend fun ApplicationCall.requireAdmin(): ServerUser? {
        val user = requireUser() ?: return null
        if (user.role != ServerUser.ROLE_ADMIN) { respondJson(HttpStatusCode.Forbidden, errorJson("Admin required")); return null }
        return user
    }

    companion object {
        private const val MAX_MS = 24L * 60 * 60 * 1000
        private val DEVICE_ID = Regex("^[A-Za-z0-9_-]{8,64}$")

        /** A client's device id, or null when missing or not a plain random id. */
        fun deviceIdOf(raw: String?): String? = raw?.trim()?.takeIf { DEVICE_ID.matches(it) }

        /** A play counts once it reached 30 seconds or half the track, or finished (scrobble rule). */
        fun counts(p: PlayEvent): Boolean =
            p.completed || p.playedMs >= 30_000 || (p.durationMs > 0 && p.playedMs * 2 >= p.durationMs)
    }
}
