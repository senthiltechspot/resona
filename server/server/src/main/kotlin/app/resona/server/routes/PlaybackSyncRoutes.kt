package app.resona.server.routes

import app.resona.server.http.parseJsonObject
import app.resona.server.http.respondJson
import app.resona.server.http.str
import app.resona.server.shared.PlaybackState
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receiveText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.put
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * Playback sync between a user's devices. Each player saves where it is (`PUT /api/playback`)
 * while it plays; another device reads it (`GET /api/playback`) to continue from the same song,
 * position and queue. The last device to save wins: a player that sees another device's newer
 * state while it is playing pauses ("Playing on <device>").
 */
internal class PlaybackSyncRoutes(private val api: ServerApi) {

    fun install(route: Route) = with(route) {
        get("/api/playback") {
            val user = with(api) { call.authenticated() }
                ?: run { call.respondJson(HttpStatusCode.Unauthorized, errorJson("Authentication required")); return@get }
            val state = withContext(Dispatchers.IO) { api.store.playbackState(user.id) }
            if (state == null) { call.respondJson(HttpStatusCode.OK, jsonOf("state" to null)); return@get }
            val tracks = withContext(Dispatchers.IO) {
                (state.queue + listOfNotNull(state.trackId)).distinct().mapNotNull { api.store.track(it) }.associateBy { it.id }
            }
            val queue = state.queue.mapNotNull { tracks[it] }
            call.respondJson(
                HttpStatusCode.OK,
                jsonOf(
                    "state" to jsonOf(
                        "deviceId" to state.deviceId, "deviceName" to state.deviceName,
                        "trackId" to state.trackId, "positionMs" to state.positionMs, "playing" to state.playing,
                        "queueIndex" to state.queueIndex, "updatedAtMs" to state.updatedAtMs,
                        "track" to (state.trackId?.let { tracks[it]?.toJson() } ?: JsonNull),
                        "queue" to JsonArray(queue.map { it.toJson() }),
                    ),
                    "serverTimeMs" to System.currentTimeMillis(),
                ),
            )
        }

        put("/api/playback") {
            val user = with(api) { call.authenticated() }
                ?: run { call.respondJson(HttpStatusCode.Unauthorized, errorJson("Authentication required")); return@put }
            val obj = parseJsonObject(runCatching { call.receiveText() }.getOrNull().orEmpty())
                ?: run { call.respondJson(HttpStatusCode.BadRequest, errorJson("Expected a JSON object")); return@put }
            val deviceId = HistoryRoutes.deviceIdOf(obj.str("deviceId"))
                ?: run { call.respondJson(HttpStatusCode.BadRequest, errorJson("Missing device id")); return@put }
            // Routine saves (position updates) don't take playback back from a device that took it
            // over since this one last saved: they get 409 and the player steps aside. Starting
            // playback here sends takeover=true.
            val takeover = obj["takeover"]?.jsonPrimitive?.booleanOrNull ?: false
            if (!takeover) {
                val since = obj["since"]?.jsonPrimitive?.longOrNull ?: 0
                val current = withContext(Dispatchers.IO) { api.store.playbackState(user.id) }
                if (current != null && current.deviceId != deviceId && current.updatedAtMs > since) {
                    call.respondJson(HttpStatusCode.Conflict, jsonOf("error" to "Playing on another device", "deviceName" to current.deviceName, "updatedAtMs" to current.updatedAtMs))
                    return@put
                }
            }
            val trackId = obj.str("trackId")?.takeIf { it.isNotBlank() }
            if (trackId != null && api.store.track(trackId) == null) {
                call.respondJson(HttpStatusCode.NotFound, errorJson("Track not found")); return@put
            }
            val queue = runCatching { obj["queue"]?.jsonArray?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } }.getOrNull()
                .orEmpty().filter { it.length in 1..512 }.take(MAX_QUEUE)
            val state = PlaybackState(
                userId = user.id,
                deviceId = deviceId,
                deviceName = obj.str("deviceName")?.trim()?.take(80)?.takeIf { it.isNotEmpty() },
                trackId = trackId,
                positionMs = (obj["positionMs"]?.jsonPrimitive?.longOrNull ?: 0).coerceIn(0, 24L * 60 * 60 * 1000),
                playing = obj["playing"]?.jsonPrimitive?.booleanOrNull ?: false,
                queue = queue,
                queueIndex = (obj["queueIndex"]?.jsonPrimitive?.intOrNull ?: 0).coerceIn(0, maxOf(0, queue.size - 1)),
                updatedAtMs = System.currentTimeMillis(),
            )
            withContext(Dispatchers.IO) { api.store.savePlaybackState(state) }
            call.respondJson(HttpStatusCode.OK, jsonOf("updatedAtMs" to state.updatedAtMs))
        }
    }

    private companion object {
        const val MAX_QUEUE = 1000
    }
}
