package app.resona.server.http

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

suspend fun ApplicationCall.respondJson(status: HttpStatusCode, obj: JsonObject) {
    respondJson(status, obj.toString())
}

suspend fun ApplicationCall.respondJson(status: HttpStatusCode, elements: List<JsonElement>) {
    respondJson(status, JsonArray(elements).toString())
}

private suspend fun ApplicationCall.respondJson(status: HttpStatusCode, body: String) {
    respondText(body, ContentType.Application.Json, status)
}

/**
 * A list players fetch often (the library): sends an ETag and answers `304 Not Modified` when the
 * client already has this exact body, so an unchanged library costs a few bytes.
 */
suspend fun ApplicationCall.respondJsonCached(elements: List<JsonElement>) {
    val body = JsonArray(elements).toString()
    val bytes = body.toByteArray()
    val etag = "\"" + java.util.zip.CRC32().apply { update(bytes) }.value.toString(16) + "-" + bytes.size + "\""
    response.headers.append(HttpHeaders.CacheControl, "private, no-cache")
    response.headers.append(HttpHeaders.ETag, etag)
    if (request.headers[HttpHeaders.IfNoneMatch]?.split(',')?.any { it.trim().removePrefix("W/") == etag } == true) {
        respond(HttpStatusCode.NotModified)
        return
    }
    respondText(body, ContentType.Application.Json, HttpStatusCode.OK)
}

fun parseJsonObject(text: String): JsonObject? =
    try {
        Json.parseToJsonElement(text) as? JsonObject
    } catch (_: Exception) {
        null
    }

fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

fun JsonObject.intOrNull(key: String): Int? = (this[key] as? JsonPrimitive)?.content?.toIntOrNull()
