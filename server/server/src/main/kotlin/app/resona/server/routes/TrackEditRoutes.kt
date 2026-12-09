package app.resona.server.routes

import app.resona.server.http.parseJsonObject
import app.resona.server.http.respondJson
import app.resona.server.http.str
import app.resona.server.metadata.ArtworkFinder
import app.resona.server.shared.ServerUser
import app.resona.server.shared.ThumbnailRecord
import app.resona.server.shared.TrackOverride
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receiveText
import io.ktor.server.response.header
import io.ktor.server.response.respondBytes
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Admin editing of a track: its details (title, artist, album, year), kept as overrides that
 * survive rescans and never touch the media file, and its artwork (search covers / YouTube,
 * apply one, or remove a custom one; uploads go through `PUT /api/thumbnails`).
 */
internal class TrackEditRoutes(
    private val api: ServerApi,
    private val finder: ArtworkFinder = ArtworkFinder(),
) {

    fun install(route: Route) = with(route) {
        get("/api/tracks/details") {
            call.requireAdmin() ?: return@get
            val track = api.store.track(call.trackIdParam())
                ?: run { call.respondJson(HttpStatusCode.NotFound, errorJson("Track not found")); return@get }
            val o = api.store.trackOverride(track.id)
            call.respondJson(HttpStatusCode.OK, JsonObject(track.toJson() + mapOf(
                "edited" to JsonPrimitive(o != null),
                "editedAtMs" to (o?.updatedAtMs?.let { JsonPrimitive(it) } ?: JsonNull),
            )))
        }

        put("/api/tracks/details") {
            val admin = call.requireAdmin() ?: return@put
            val trackId = call.trackIdParam()
            if (api.store.track(trackId) == null) { call.respondJson(HttpStatusCode.NotFound, errorJson("Track not found")); return@put }
            val obj = parseJsonObject(runCatching { call.receiveText() }.getOrNull().orEmpty())
                ?: run { call.respondJson(HttpStatusCode.BadRequest, errorJson("Expected a JSON object")); return@put }
            val title = obj.str("title")?.trim().orEmpty()
            if (title.isEmpty()) { call.respondJson(HttpStatusCode.BadRequest, errorJson("A title is required")); return@put }
            val fields = listOf(title, obj.str("artistName").orEmpty(), obj.str("albumTitle").orEmpty())
            if (fields.any { it.length > MAX_FIELD }) { call.respondJson(HttpStatusCode.BadRequest, errorJson("Keep each field under $MAX_FIELD characters")); return@put }
            val yearEl = obj["year"]
            val year = if (yearEl == null || yearEl is JsonNull) null else runCatching { yearEl.jsonPrimitive.intOrNull ?: yearEl.jsonPrimitive.content.trim().takeIf { it.isNotEmpty() }?.toInt() }.getOrNull()
            if (year != null && year !in 1000..2999) { call.respondJson(HttpStatusCode.BadRequest, errorJson("Enter a four-digit year")); return@put }
            val override = TrackOverride(
                trackId = trackId,
                title = title,
                artistName = obj.str("artistName")?.trim()?.ifEmpty { UNKNOWN_ARTIST } ?: UNKNOWN_ARTIST,
                // An empty album removes the song from its album.
                albumTitle = obj.str("albumTitle")?.trim().orEmpty(),
                year = year,
                updatedAtMs = System.currentTimeMillis(),
            )
            val updated = withContext(Dispatchers.IO) { api.store.setTrackOverride(override) }
                ?: run { call.respondJson(HttpStatusCode.NotFound, errorJson("Track not found")); return@put }
            api.activity.record("library", "Edited details of “${updated.title}”", admin.username)
            call.respondJson(HttpStatusCode.OK, JsonObject(updated.toJson() + ("edited" to JsonPrimitive(true))))
        }

        delete("/api/tracks/details") {
            val admin = call.requireAdmin() ?: return@delete
            val restored = withContext(Dispatchers.IO) { api.store.clearTrackOverride(call.trackIdParam()) }
                ?: run { call.respondJson(HttpStatusCode.NotFound, errorJson("Track not found")); return@delete }
            api.activity.record("library", "Restored the file's details for “${restored.title}”", admin.username)
            call.respondJson(HttpStatusCode.OK, JsonObject(restored.toJson() + ("edited" to JsonPrimitive(false))))
        }

        // --- artwork ----------------------------------------------------------------------------

        get("/api/artwork/search") {
            call.requireAdmin() ?: return@get
            val track = api.store.track(call.trackIdParam())
                ?: run { call.respondJson(HttpStatusCode.NotFound, errorJson("Track not found")); return@get }
            val title = call.parameters["title"]?.trim()?.takeIf { it.isNotEmpty() } ?: track.title
            val artist = call.parameters["artist"]?.trim()?.takeIf { it.isNotEmpty() } ?: track.artistName
            val album = call.parameters["album"]?.trim()?.takeIf { it.isNotEmpty() } ?: track.albumTitle
            val isVideo = track.mimeType?.startsWith("video/") == true
            val includeYouTube = call.parameters["youtube"]?.let { it == "1" || it == "true" } ?: true
            val results = finder.search(title, artist, if (isVideo) null else album, includeYouTube)
            // Videos look best with video thumbnails first; songs with album covers first.
            val ordered = if (isVideo) results.sortedBy { if (it.source == ArtworkFinder.SOURCE_YOUTUBE) 0 else 1 } else results
            call.respondJson(HttpStatusCode.OK, JsonArray(ordered.map { jsonOf("source" to it.source, "id" to it.id, "title" to it.title, "subtitle" to it.subtitle) }))
        }

        // Images can't send headers, so the preview proxy takes the media token (?mt=) like other media.
        get("/api/artwork/preview") {
            val user = with(api) { call.authenticatedForMedia() }
                ?: run { call.respondJson(HttpStatusCode.Unauthorized, errorJson("Authentication required")); return@get }
            if (user.role != ServerUser.ROLE_ADMIN) { call.respondJson(HttpStatusCode.Forbidden, errorJson("Admin required")); return@get }
            val bytes = finder.preview(call.parameters["source"].orEmpty(), call.parameters["id"].orEmpty())
                ?: run { call.respondJson(HttpStatusCode.NotFound, errorJson("No image")); return@get }
            call.response.header(HttpHeaders.CacheControl, "private, max-age=86400")
            call.respondBytes(bytes, ContentType.parse(ArtworkFinder.imageMime(bytes) ?: "image/jpeg"))
        }

        post("/api/artwork/apply") {
            val admin = call.requireAdmin() ?: return@post
            val obj = parseJsonObject(runCatching { call.receiveText() }.getOrNull().orEmpty())
                ?: run { call.respondJson(HttpStatusCode.BadRequest, errorJson("Expected a JSON object")); return@post }
            val track = api.store.track(obj.str("trackId").orEmpty())
                ?: run { call.respondJson(HttpStatusCode.NotFound, errorJson("Track not found")); return@post }
            val bytes = finder.full(obj.str("source").orEmpty(), obj.str("id").orEmpty())
                ?: run { call.respondJson(HttpStatusCode.BadGateway, errorJson("Couldn’t download that image. Try another one.")); return@post }
            withContext(Dispatchers.IO) { api.store.setThumbnail(ThumbnailRecord(track.id, bytes, ArtworkFinder.imageMime(bytes) ?: "image/jpeg")) }
            api.activity.record("library", "Changed the artwork of “${track.title}”", admin.username)
            call.respondJson(HttpStatusCode.OK, jsonOf("trackId" to track.id, "bytes" to bytes.size))
        }

        delete("/api/thumbnails") {
            val admin = call.requireAdmin() ?: return@delete
            val track = api.store.trackWithCoverArt(call.trackIdParam())
                ?: run { call.respondJson(HttpStatusCode.NotFound, errorJson("Track not found")); return@delete }
            withContext(Dispatchers.IO) {
                api.store.deleteThumbnail(track.id)
                // Fall back to the artwork embedded in the file, if it has any.
                track.coverArt?.let { api.store.setThumbnail(ThumbnailRecord(track.id, it, track.coverArtMime ?: "image/jpeg")) }
            }
            api.activity.record("library", "Removed the custom artwork of “${track.title}”", admin.username)
            call.respondJson(HttpStatusCode.OK, jsonOf("trackId" to track.id, "embedded" to (track.coverArt != null)))
        }
    }

    private fun ApplicationCall.trackIdParam() = parameters["trackId"]?.trim().orEmpty()

    private suspend fun ApplicationCall.requireAdmin(): ServerUser? {
        val user = with(api) { authenticated() }
        if (user == null) { respondJson(HttpStatusCode.Unauthorized, errorJson("Authentication required")); return null }
        if (user.role != ServerUser.ROLE_ADMIN) { respondJson(HttpStatusCode.Forbidden, errorJson("Admin required")); return null }
        return user
    }

    private companion object {
        const val MAX_FIELD = 300
        const val UNKNOWN_ARTIST = "Unknown artist"
    }
}
