package app.resona.server.routes

import app.resona.server.http.parseJsonObject
import app.resona.server.http.respondJson
import app.resona.server.http.str
import app.resona.server.shared.PlaybackState
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receiveText
import io.ktor.server.response.header
import io.ktor.server.response.respondBytesWriter
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import io.ktor.utils.io.writeStringUtf8
import kotlinx.serialization.json.JsonObject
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
 *
 * Every save is also pushed live to the user's other signed-in devices over
 * `GET /api/playback/events` (see [PlaybackHub]), which also carries remote-control commands
 * (`POST /api/playback/command`). Clients that can't open the stream fall back to reading
 * `GET /api/playback` now and then.
 */
internal class PlaybackSyncRoutes(private val api: ServerApi) {

    fun install(route: Route) = with(route) {
        get("/api/playback") {
            val user = with(api) { call.authenticated() }
                ?: run { call.respondJson(HttpStatusCode.Unauthorized, errorJson("Authentication required")); return@get }
            call.respondJson(HttpStatusCode.OK, stateJson(user.id))
        }

        // Live push (Server-Sent Events): the user's current state, then every change, the devices
        // online and remote-control commands meant for this device. Authenticated by the session
        // in the Authorization header only (clients read it with fetch/OkHttp, not EventSource).
        get("/api/playback/events") {
            val user = with(api) { call.authenticated() }
                ?: run { call.respondJson(HttpStatusCode.Unauthorized, errorJson("Authentication required")); return@get }
            val sessionHash = with(api) { call.currentSessionHash() }
                ?: run { call.respondJson(HttpStatusCode.Unauthorized, errorJson("Authentication required")); return@get }
            val deviceId = HistoryRoutes.deviceIdOf(call.request.queryParameters["deviceId"])
                ?: run { call.respondJson(HttpStatusCode.BadRequest, errorJson("Missing device id")); return@get }
            val deviceName = call.request.queryParameters["deviceName"]?.trim()?.take(80)?.takeIf { it.isNotEmpty() }
            val sub = PlaybackHub.Subscriber(user.id, sessionHash, deviceId, deviceName)
            val first = stateJson(user.id)
            // No caching or buffering on the way (nginx honours X-Accel-Buffering; gzip is off for this type).
            call.response.header(HttpHeaders.CacheControl, "no-cache, no-transform")
            call.response.header("X-Accel-Buffering", "no")
            call.respondBytesWriter(contentType = ContentType.Text.EventStream) {
                hub.subscribe(sub)
                try {
                    writeStringUtf8(PlaybackHub.frame("hello", jsonOf("deviceId" to deviceId, "heartbeatMs" to hub.heartbeatMs, "serverTimeMs" to System.currentTimeMillis())))
                    writeStringUtf8(PlaybackHub.frame("state", first))
                    flush()
                    hub.publishDevices(user.id)
                    while (true) {
                        val next = withTimeoutOrNull(hub.heartbeatMs) { sub.outbox.receiveCatching() }
                        if (next == null) {
                            // Signed out, expired or deleted since the stream opened: end it.
                            if (!sessionLive(sessionHash)) break
                            writeStringUtf8(PlaybackHub.frame("ping", jsonOf("serverTimeMs" to System.currentTimeMillis())))
                        } else {
                            writeStringUtf8(next.getOrNull() ?: break)
                        }
                        flush()
                    }
                } finally {
                    hub.unsubscribe(sub)
                    hub.publishDevices(user.id)
                }
            }
        }

        // Remote control of another of the user's devices: delivered only to that device's streams.
        post("/api/playback/command") {
            val user = with(api) { call.authenticated() }
                ?: run { call.respondJson(HttpStatusCode.Unauthorized, errorJson("Authentication required")); return@post }
            val obj = parseJsonObject(runCatching { call.receiveText() }.getOrNull().orEmpty())
                ?: run { call.respondJson(HttpStatusCode.BadRequest, errorJson("Expected a JSON object")); return@post }
            val target = HistoryRoutes.deviceIdOf(obj.str("targetDeviceId"))
                ?: run { call.respondJson(HttpStatusCode.BadRequest, errorJson("Missing target device")); return@post }
            val action = obj.str("action")?.takeIf { it in COMMANDS }
                ?: run { call.respondJson(HttpStatusCode.BadRequest, errorJson("Unknown command")); return@post }
            val position = obj["positionMs"]?.jsonPrimitive?.longOrNull?.coerceIn(0, 24L * 60 * 60 * 1000)
            if (action == "seek" && position == null) { call.respondJson(HttpStatusCode.BadRequest, errorJson("Missing position")); return@post }
            val command = jsonOf(
                "action" to action, "positionMs" to position, "targetDeviceId" to target,
                "fromDeviceId" to HistoryRoutes.deviceIdOf(obj.str("deviceId")),
                "fromDeviceName" to obj.str("deviceName")?.trim()?.take(80),
                "serverTimeMs" to System.currentTimeMillis(),
            )
            val delivered = hub.publish(user.id, PlaybackHub.frame("command", command), toDevice = target)
            if (delivered == 0) { call.respondJson(HttpStatusCode.Conflict, errorJson("That device is offline")); return@post }
            call.respondJson(HttpStatusCode.Accepted, jsonOf("delivered" to delivered))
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
            if (hub.hasSubscribers(user.id)) hub.publish(user.id, PlaybackHub.frame("state", stateJson(user.id)))
        }
    }

    private val hub get() = api.playbackHub

    /** `{state, serverTimeMs}`: the saved state with its track and queue, as GET and the stream send it. */
    private suspend fun stateJson(userId: String): JsonObject {
        val state = withContext(Dispatchers.IO) { api.store.playbackState(userId) }
            ?: return jsonOf("state" to null, "serverTimeMs" to System.currentTimeMillis())
        val tracks = withContext(Dispatchers.IO) {
            (state.queue + listOfNotNull(state.trackId)).distinct().mapNotNull { api.store.track(it) }.associateBy { it.id }
        }
        val queue = state.queue.mapNotNull { tracks[it] }
        return jsonOf(
            "state" to jsonOf(
                "deviceId" to state.deviceId, "deviceName" to state.deviceName,
                "trackId" to state.trackId, "positionMs" to state.positionMs, "playing" to state.playing,
                "queueIndex" to state.queueIndex, "updatedAtMs" to state.updatedAtMs,
                "track" to (state.trackId?.let { tracks[it]?.toJson() } ?: JsonNull),
                "queue" to JsonArray(queue.map { it.toJson() }),
            ),
            "serverTimeMs" to System.currentTimeMillis(),
        )
    }

    private suspend fun sessionLive(sessionHash: String): Boolean = withContext(Dispatchers.IO) {
        val session = api.store.session(sessionHash) ?: return@withContext false
        session.expiresEpochMs > System.currentTimeMillis() && api.store.user(session.userId) != null
    }

    private companion object {
        const val MAX_QUEUE = 1000
        val COMMANDS = setOf("play", "pause", "next", "previous", "seek")
    }
}
