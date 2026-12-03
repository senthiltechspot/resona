package app.resona.server.routes

import app.resona.server.shared.ServerAlbum
import app.resona.server.shared.ServerArtist
import app.resona.server.shared.ServerTrack
import app.resona.server.shared.ServerUser
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

fun jsonOf(vararg pairs: Pair<String, Any?>): JsonObject = JsonObject(buildMap {
    for ((k, v) in pairs) {
        put(k, when (v) {
            null -> JsonNull
            is JsonElement -> v
            is String -> JsonPrimitive(v)
            is Int -> JsonPrimitive(v)
            is Long -> JsonPrimitive(v)
            is Double -> JsonPrimitive(v)
            is Boolean -> JsonPrimitive(v)
            else -> JsonPrimitive(v.toString())
        })
    }
})

fun errorJson(message: String): JsonObject = jsonOf("error" to message)

fun userJson(user: ServerUser): JsonObject = jsonOf(
    "id" to user.id, "username" to user.username, "role" to user.role, "createdAtMs" to user.createdAtMs,
)

fun ServerTrack.toJson(): JsonObject = jsonOf(
    "id" to id, "path" to path, "kind" to kind.name, "artistId" to artistId, "artistName" to artistName,
    "albumId" to albumId, "albumTitle" to albumTitle, "title" to title, "durationMs" to durationMs,
    "mimeType" to mimeType, "sizeBytes" to sizeBytes, "codec" to codec, "year" to year,
    "addedAtMs" to addedAtMs,
)

fun ServerAlbum.toJson(): JsonObject = jsonOf(
    "id" to id, "title" to title, "artistId" to artistId, "artistName" to artistName, "year" to year,
)

fun ServerArtist.toJson(): JsonObject = jsonOf(
    "id" to id, "name" to name,
)
