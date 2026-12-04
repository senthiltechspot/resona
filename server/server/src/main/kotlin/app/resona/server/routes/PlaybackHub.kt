package app.resona.server.routes

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/**
 * Live playback push: the open `GET /api/playback/events` streams, grouped by user. Everything is
 * per user: a frame published for one user only ever reaches that user's own streams.
 *
 * Kept in memory only: a restart drops every stream and clients reconnect (with backoff) and get
 * the current state again as their first frame, so nothing depends on missed frames.
 */
internal class PlaybackHub {

    /** One open stream: a signed-in device of [userId], on the session [sessionHash]. */
    class Subscriber(
        val userId: String,
        val sessionHash: String,
        val deviceId: String,
        val deviceName: String?,
    ) {
        /** Frames waiting to be written. State frames are full snapshots, so dropping old ones is safe. */
        val outbox = Channel<String>(capacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    }

    /** How often an idle stream sends a ping (keeps proxies from closing it; re-checks the session). */
    @Volatile var heartbeatMs: Long = 20_000

    private val lock = Any()
    private val byUser = HashMap<String, MutableList<Subscriber>>()

    /** Adds [sub]; past [MAX_PER_USER] streams the user's oldest one is closed. */
    fun subscribe(sub: Subscriber) {
        val evicted = synchronized(lock) {
            val list = byUser.getOrPut(sub.userId) { mutableListOf() }
            list += sub
            if (list.size > MAX_PER_USER) list.removeAt(0) else null
        }
        evicted?.outbox?.close()
    }

    fun unsubscribe(sub: Subscriber) {
        synchronized(lock) {
            val list = byUser[sub.userId] ?: return
            list.remove(sub)
            if (list.isEmpty()) byUser.remove(sub.userId)
        }
        sub.outbox.close()
    }

    private fun subscribers(userId: String): List<Subscriber> = synchronized(lock) { byUser[userId]?.toList().orEmpty() }

    fun hasSubscribers(userId: String): Boolean = synchronized(lock) { !byUser[userId].isNullOrEmpty() }

    fun isOnline(userId: String, deviceId: String): Boolean = subscribers(userId).any { it.deviceId == deviceId }

    /** The user's devices with a stream open, one entry per device id. */
    fun devices(userId: String): List<Subscriber> = subscribers(userId).distinctBy { it.deviceId }

    /** Sends [frame] to the user's streams (only [toDevice]'s when given). Returns how many got it. */
    fun publish(userId: String, frame: String, toDevice: String? = null): Int {
        var sent = 0
        for (s in subscribers(userId)) {
            if (toDevice != null && s.deviceId != toDevice) continue
            if (s.outbox.trySend(frame).isSuccess) sent++
        }
        return sent
    }

    /** Tells the user's streams which devices are online now. */
    fun publishDevices(userId: String) {
        publish(userId, frame("devices", devicesJson(userId)))
    }

    fun devicesJson(userId: String): JsonObject = jsonOf(
        "devices" to JsonArray(devices(userId).map { jsonOf("deviceId" to it.deviceId, "deviceName" to it.deviceName) }),
        "serverTimeMs" to System.currentTimeMillis(),
    )

    /** Closes the streams of a session that was signed out. */
    fun closeSession(sessionHash: String) {
        val closing = synchronized(lock) { byUser.values.flatten().filter { it.sessionHash == sessionHash } }
        closing.forEach { it.outbox.close() }
    }

    companion object {
        /** Streams per user (tabs + devices); a runaway client can't hold more. */
        const val MAX_PER_USER = 16

        /** One Server-Sent Events frame; the JSON is compact, so `data` is one line. */
        fun frame(event: String, data: JsonObject): String = "event: $event\ndata: $data\n\n"
    }
}
