/**
 * Server-side contracts shared between `server:scanner` (producer) and
 * `server:server` + `server:metadata`/`server:lyrics` (consumers). Pure Kotlin, JVM-only.
 */

package app.resona.server.shared

import java.io.File

// ---------------------------------------------------------------------------
// Library entities
// ---------------------------------------------------------------------------

/** A track as the server canonicalized it (ids assigned during scan). */
class ServerTrack(
    /** Opaque canonical identity: "track:local:<path>" / "track:webdav:<url>:<nodeId>". */
    val id: String,
    /** Absolute local path for [TrackKind.LOCAL], WebDAV node id for [TrackKind.WEBDAV]. */
    val path: String,
    val kind: TrackKind,
    val artistId: String,
    val artistName: String,
    val albumId: String?,
    val albumTitle: String?,
    val title: String,
    /** Best-effort duration estimate in integer milliseconds. */
    val durationMs: Long,
    val mimeType: String?,
    val sizeBytes: Long,
    val codec: String?,
    val year: Int?,
    val addedAtMs: Long,
    /** Embedded artwork bytes (mp3 APIC, mp4 covr, flac pictures), when found during scan. */
    val coverArt: ByteArray? = null,
    val coverArtMime: String? = null,
    /** For `TrackKind.WEBDAV`: the node id relative to the WebDAV root. */
    val webDavNodeId: String? = null,
) {
    override fun equals(other: Any?): Boolean = other is ServerTrack && other.id == id
    override fun hashCode(): Int = id.hashCode()
}

enum class TrackKind { LOCAL, WEBDAV }

data class ServerArtist(val id: String, val name: String)

data class ServerAlbum(
    val id: String,
    val title: String,
    val artistId: String,
    /** Display name of the album's artist, joined at query time. */
    val artistName: String? = null,
    val year: Int?,
)

/** Lyrics record: `synced` when available, `plain` otherwise. Empty string = none. */
data class LyricsRecord(val trackId: String, val synced: String, val plain: String)

data class ThumbnailRecord(val trackId: String, val blob: ByteArray, val mimeType: String)

data class MetadataRecord(
    val trackId: String,
    val musicbrainzRecordingId: String? = null,
    val youtubeVideoId: String? = null,
    val source: String = "scan",
)

// ---------------------------------------------------------------------------
// Users & sessions (server-side only — never leave the server)
// ---------------------------------------------------------------------------

data class ServerUser(
    val id: String,
    val username: String,
    val role: String,
    val createdAtMs: Long = 0,
) {
    companion object {
        const val ROLE_ADMIN = "admin"
        const val ROLE_USER = "user"
    }
}

data class ServerSession(val tokenHash: String, val userId: String, val expiresEpochMs: Long)

/** A session as the admin dashboard lists it. [tokenHash] never leaves the server whole. */
data class SessionDetail(
    val tokenHash: String,
    val userId: String,
    val username: String,
    val createdAtMs: Long?,
    val lastSeenMs: Long?,
    val expiresEpochMs: Long,
    val userAgent: String?,
    val ip: String?,
)

/** One library row with what the dashboard needs to judge its health. */
data class TrackStatus(
    val trackId: String,
    val title: String,
    val artistName: String,
    val albumTitle: String?,
    val mimeType: String?,
    val codec: String?,
    val sizeBytes: Long,
    val durationMs: Long,
    val addedAtMs: Long,
    val path: String,
    val kind: TrackKind,
    val hasLyrics: Boolean,
    val hasSyncedLyrics: Boolean,
    val hasArtwork: Boolean,
    /** Changes when the artwork does (for cache-busting image URLs); null without artwork. */
    val artVersion: Long? = null,
) {
    val isVideo: Boolean get() = mimeType?.startsWith("video/") == true
}

/**
 * Details an admin edited for a track. They are applied over the file's own tags on every scan,
 * so edits survive rescans without changing the (often read-only) media file. Null = keep the tag.
 */
data class TrackOverride(
    val trackId: String,
    val title: String?,
    val artistName: String?,
    val albumTitle: String?,
    val year: Int?,
    val updatedAtMs: Long,
)

/** Applies [o] to this track; identity (id, path) is unchanged so lyrics, artwork and history stay. */
fun ServerTrack.withOverride(o: TrackOverride?): ServerTrack {
    if (o == null) return this
    val artist = o.artistName ?: artistName
    val album = o.albumTitle ?: albumTitle
    return ServerTrack(
        id = id, path = path, kind = kind,
        artistId = if (o.artistName != null) artistIdOf(artist) else artistId,
        artistName = artist,
        albumId = when {
            album.isNullOrBlank() -> null
            o.albumTitle != null || o.artistName != null -> albumIdOf(album, artist)
            else -> albumId
        },
        albumTitle = album?.takeIf { it.isNotBlank() },
        title = o.title ?: title,
        durationMs = durationMs, mimeType = mimeType, sizeBytes = sizeBytes, codec = codec,
        year = o.year ?: year, addedAtMs = addedAtMs,
        coverArt = coverArt, coverArtMime = coverArtMime, webDavNodeId = webDavNodeId,
    )
}

/**
 * One listening or watching session of a track by a user (play history + analytics). Title, artist
 * and album are copied when the play starts, so history survives rescans and deleted files.
 */
data class PlayEvent(
    val id: Long,
    val userId: String,
    val username: String?,
    val trackId: String,
    val title: String,
    val artistName: String,
    val albumTitle: String?,
    val isVideo: Boolean,
    val startedAtMs: Long,
    val playedMs: Long,
    val durationMs: Long,
    val completed: Boolean,
    val client: String?,
    val deviceId: String? = null,
    val deviceName: String? = null,
)

/** One device's share of a user's history. [deviceId] is "" for plays recorded before devices were. */
data class PlayDevice(
    val userId: String,
    val username: String?,
    val deviceId: String,
    val deviceName: String?,
    val client: String?,
    val plays: Int,
    val playedMs: Long,
    val lastPlayedMs: Long,
)

/** Where a user's playback is, so another device can continue it. Queue holds track ids. */
data class PlaybackState(
    val userId: String,
    val deviceId: String,
    val deviceName: String?,
    val trackId: String?,
    val positionMs: Long,
    val playing: Boolean,
    val queue: List<String>,
    val queueIndex: Int,
    val updatedAtMs: Long,
)

/** A freshly issued token: the raw token is given once at login (`IssuedToken.token`);
 *  `session.tokenHash` is what the store keeps. */
data class IssuedToken(val token: String, val session: ServerSession)

// ---------------------------------------------------------------------------
// Scan roots
// ---------------------------------------------------------------------------

sealed interface ScanRoot {
    /** Local file system root (or a single file/folder the user picked). */
    data class Local(val path: File) : ScanRoot

    /**
     * A WebDAV share (PROPFIND + GET) — reuses the transport from the client-side
     * `core:provider/filetree` (`WebDavFileSource`).
     */
    data class WebDav(val url: String, val username: String? = null, val password: String? = null) : ScanRoot
}

// ---------------------------------------------------------------------------
// Id helpers
// ---------------------------------------------------------------------------

fun artistIdOf(name: String): String = "artist:" + name.lowercase().trim()

fun albumIdOf(title: String, artistName: String): String =
    "album:" + title.lowercase().trim() + "|" + artistName.lowercase().trim()
