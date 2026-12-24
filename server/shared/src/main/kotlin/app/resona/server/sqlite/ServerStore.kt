package app.resona.server.sqlite

import app.resona.server.shared.LyricsRecord
import app.resona.server.shared.MetadataRecord
import app.resona.server.shared.PlayDevice
import app.resona.server.shared.PlayEvent
import app.resona.server.shared.PlaybackState
import app.resona.server.shared.ServerAlbum
import app.resona.server.shared.ServerArtist
import app.resona.server.shared.ServerSession
import app.resona.server.shared.ServerTrack
import app.resona.server.shared.ServerUser
import app.resona.server.shared.SessionDetail
import app.resona.server.shared.ThumbnailRecord
import app.resona.server.shared.TrackKind
import app.resona.server.shared.TrackOverride
import app.resona.server.shared.withOverride
import app.resona.server.shared.TrackStatus
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.sql.Connection
import java.sql.DriverManager
import java.sql.ResultSet
import java.sql.SQLException

/**
 * SQLite-backed library + users/sessions store (`jdbc:sqlite`). Schema version 1:
 * `tracks`, `artists`, `albums`, `lyrics`, `thumbnails`, `metadata_cache`, `users`, `sessions`,
 * `play_events` (history + analytics; added later with CREATE TABLE IF NOT EXISTS).
 *
 * Thread-safe: all JDBC reads/writes synchronize on [dbLock] so concurrent Ktor handlers and
 * background enrichment jobs cannot interleave transactions or corrupt `autoCommit`.
 */
class ServerStore(dataDir: File) : AutoCloseable {

    private val dbLock = Any()
    private val conn: Connection

    init {
        dataDir.mkdirs()
        restrictPosixPermissions(dataDir, "rwx------")
        val dbFile = dataDir.resolve("server.db")
        conn = DriverManager.getConnection("jdbc:sqlite:${dbFile.absolutePath}")
            .also {
                it.createStatement().use { s ->
                    s.execute("PRAGMA journal_mode=WAL")
                    s.execute("PRAGMA busy_timeout=10000")
                    s.execute("PRAGMA foreign_keys=ON")
                }
            }
        conn.autoCommit = false
        for (stmt in SCHEMA) conn.prepareStatement(stmt).use { it.execute() }
        ensureColumn("tracks", "web_dav_node_id", "TEXT")
        // Session details for the dashboard's "Sessions & devices" (added later; nullable).
        ensureColumn("sessions", "created_at_ms", "INTEGER")
        ensureColumn("sessions", "last_seen_ms", "INTEGER")
        ensureColumn("sessions", "user_agent", "TEXT")
        ensureColumn("sessions", "ip", "TEXT")
        // Which device a play came from (a per-browser/app id plus a readable name; nullable).
        ensureColumn("play_events", "device_id", "TEXT")
        ensureColumn("play_events", "device_name", "TEXT")
        conn.commit()
        conn.autoCommit = true
        restrictPosixPermissions(dbFile, "rw-------")
    }

    private fun restrictPosixPermissions(target: File, mode: String) {
        runCatching {
            if (target.exists()) {
                Files.setPosixFilePermissions(target.toPath(), PosixFilePermissions.fromString(mode))
            }
        }
    }

    private fun ensureColumn(table: String, column: String, type: String) {
        val exists = conn.prepareStatement("PRAGMA table_info($table)").use { s ->
            val rs = s.executeQuery()
            var found = false
            while (rs.next()) {
                if (rs.getString("name") == column) found = true
            }
            found
        }
        if (!exists) {
            conn.prepareStatement("ALTER TABLE $table ADD COLUMN $column $type").use { it.execute() }
        }
    }

    // --- transactions & primitives ---------------------------------------------------------------

    private fun <T> tx(block: () -> T): T = synchronized(dbLock) {
        conn.autoCommit = false
        try {
            val result = block()
            conn.commit()
            result
        } catch (t: Throwable) {
            try { conn.rollback() } catch (_: Throwable) { /* already closed */ }
            throw t
        } finally {
            try { conn.autoCommit = true } catch (_: Throwable) { }
        }
    }

    private fun exec(sql: String, vararg params: Any?) = synchronized(dbLock) {
        conn.prepareStatement(sql).use { s ->
            params.forEachIndexed { i, p -> s.setObject(i + 1, p) }
            s.executeUpdate()
        }
    }

    private fun <T> query(sql: String, vararg params: Any?, row: (ResultSet) -> T): List<T> = synchronized(dbLock) {
        conn.prepareStatement(sql).use { s ->
            params.forEachIndexed { i, p -> s.setObject(i + 1, p) }
            s.executeQuery().use { rs ->
                val out = mutableListOf<T>()
                while (rs.next()) out += row(rs)
                out
            }
        }
    }

    private fun intOrNull(rs: ResultSet, col: String): Int? = rs.getInt(col).takeUnless { rs.wasNull() }
    private fun longOrNull(rs: ResultSet, col: String): Long? = rs.getLong(col).takeUnless { rs.wasNull() }

    private fun rowToTrack(rs: ResultSet): ServerTrack = ServerTrack(
        id = rs.getString("id")!!,
        path = rs.getString("path")!!,
        kind = if (rs.getString("kind") == "WEBDAV") TrackKind.WEBDAV else TrackKind.LOCAL,
        artistId = rs.getString("artist_id")!!,
        artistName = rs.getString("artist_name")!!,
        albumId = rs.getString("album_id"),
        albumTitle = rs.getString("album_title"),
        title = rs.getString("title")!!,
        durationMs = rs.getLong("duration_ms"),
        sizeBytes = rs.getLong("size_bytes"),
        mimeType = rs.getString("mime_type"),
        codec = rs.getString("codec"),
        year = intOrNull(rs, "year"),
        addedAtMs = rs.getLong("added_at_ms"),
        coverArt = rs.getBytes("cover_art"),
        coverArtMime = rs.getString("cover_art_mime"),
        webDavNodeId = rs.getString("web_dav_node_id"),
    )

    // --- library -----------------------------------------------------------------------------------

    // Everyday reads skip the embedded cover blob (up to a few MB per row): streaming asks for the
    // track on every range request, and loading the blob each time starved memory under load.
    fun tracks(): List<ServerTrack> = query("$TRACK_SELECT FROM tracks ORDER BY title") { rowToTrack(it) }

    fun track(id: String): ServerTrack? = query("$TRACK_SELECT FROM tracks WHERE id = ?", id) { rowToTrack(it) }.firstOrNull()

    /** [track] plus the cover art embedded in the file, for the few callers that need the bytes. */
    fun trackWithCoverArt(id: String): ServerTrack? = query("SELECT * FROM tracks WHERE id = ?", id) { rowToTrack(it) }.firstOrNull()

    fun tracksForAlbum(albumId: String): List<ServerTrack> =
        query("$TRACK_SELECT FROM tracks WHERE album_id = ? ORDER BY title", albumId) { rowToTrack(it) }

    fun tracksForArtist(artistId: String): List<ServerTrack> =
        query("$TRACK_SELECT FROM tracks WHERE artist_id = ? ORDER BY album_id, title", artistId) { rowToTrack(it) }

    /** Artwork for an album: the first track in it that carries a stored thumbnail. */
    fun albumThumbnail(albumId: String): ThumbnailRecord? =
        query(
            "SELECT th.track_id, th.blob, th.mime FROM tracks t JOIN thumbnails th ON th.track_id = t.id " +
                "WHERE t.album_id = ? ORDER BY t.title LIMIT 1",
            albumId,
        ) { ThumbnailRecord(it.getString("track_id")!!, it.getBytes("blob")!!, it.getString("mime")!!) }.firstOrNull()

    /** A track as listed to players: no embedded cover bytes, plus a version of its artwork (or null). */
    data class Listed(val track: ServerTrack, val artVersion: Long?)

    /**
     * Every track for library lists, without reading the embedded cover blobs (a big library has
     * hundreds of MB of them). `artVersion` changes when the artwork does, so clients can cache images.
     */
    fun trackListing(): List<Listed> = query("$LISTING ORDER BY t.title") { rowToListed(it) }

    fun albumListing(albumId: String): List<Listed> = query("$LISTING WHERE t.album_id = ? ORDER BY t.title", albumId) { rowToListed(it) }

    fun artistListing(artistId: String): List<Listed> = query("$LISTING WHERE t.artist_id = ? ORDER BY t.title", artistId) { rowToListed(it) }

    private fun rowToListed(rs: ResultSet) = Listed(rowToTrack(rs), longOrNull(rs, "art_len"))

    fun search(term: String): List<ServerTrack> {
        val q = term.trim().lowercase().ifBlank { return emptyList() }
        val escaped = q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
        val like = "%$escaped%"
        return searchListing(term).map { it.track }
    }

    fun searchListing(term: String): List<Listed> {
        val q = term.trim().lowercase().ifBlank { return emptyList() }
        val like = "%" + q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
        return query(
            "$LISTING WHERE LOWER(t.title) LIKE ? ESCAPE '\\' " +
                "OR LOWER(t.artist_name) LIKE ? ESCAPE '\\' " +
                "OR LOWER(COALESCE(t.album_title, '')) LIKE ? ESCAPE '\\' " +
                "ORDER BY t.title",
            like, like, like,
        ) { rowToListed(it) }
    }

    fun artists(): List<ServerArtist> =
        query("SELECT id, name FROM artists ORDER BY name") { ServerArtist(it.getString("id"), it.getString("name")) }

    fun artist(id: String): ServerArtist? =
        query("SELECT id, name FROM artists WHERE id = ?", id) { ServerArtist(it.getString("id"), it.getString("name")) }.firstOrNull()

    fun albums(): List<ServerAlbum> =
        query(
            "SELECT a.id AS id, a.title AS title, a.artist_id AS artist_id, ar.name AS artist_name, a.year AS year " +
                "FROM albums a LEFT JOIN artists ar ON ar.id = a.artist_id ORDER BY a.title",
        ) {
            ServerAlbum(it.getString("id")!!, it.getString("title")!!, it.getString("artist_id")!!, it.getString("artist_name"), intOrNull(it, "year"))
        }

    fun album(id: String): ServerAlbum? =
        query(
            "SELECT a.id AS id, a.title AS title, a.artist_id AS artist_id, ar.name AS artist_name, a.year AS year " +
                "FROM albums a LEFT JOIN artists ar ON ar.id = a.artist_id WHERE a.id = ?",
            id,
        ) {
            ServerAlbum(it.getString("id")!!, it.getString("title")!!, it.getString("artist_id")!!, it.getString("artist_name"), intOrNull(it, "year"))
        }.firstOrNull()

    /** Add/refresh scan output rows (used for uploads + rescans), keeping unrelated rows. */
    fun upsertTracks(scanned: List<ServerTrack>) = tx { writeTracks(scanned) }

    /** Body of [upsertTracks] without its own transaction (tx blocks must not nest). */
    private fun writeTracks(scanned: List<ServerTrack>) {
        val overrides = trackOverrides()
        for (t in scanned.map { it.withOverride(overrides[it.id]) }) {
            exec(
                "INSERT OR REPLACE INTO tracks(id, path, kind, artist_id, artist_name, album_id, album_title, title, duration_ms, " +
                    "size_bytes, mime_type, codec, year, added_at_ms, cover_art, cover_art_mime, web_dav_node_id) " +
                    "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                t.id, t.path, t.kind.name, t.artistId, t.artistName, t.albumId, t.albumTitle, t.title, t.durationMs,
                t.sizeBytes, t.mimeType, t.codec, t.year, t.addedAtMs, t.coverArt, t.coverArtMime, t.webDavNodeId,
            )
            exec("INSERT OR IGNORE INTO artists(id, name) VALUES (?, ?)", t.artistId, t.artistName)
            if (t.albumId != null && t.albumTitle != null) {
                exec("INSERT OR IGNORE INTO albums(id, title, artist_id, year) VALUES (?, ?, ?, ?)", t.albumId, t.albumTitle, t.artistId, t.year)
            }
        }
    }

    /** Replace the whole library (scan output) in one transaction. */
    fun replaceAll(scanned: List<ServerTrack>) = tx {
        val overrides = trackOverrides()
        val tracks = scanned.map { it.withOverride(overrides[it.id]) }
        exec("DELETE FROM tracks")
        exec("DELETE FROM artists")
        exec("DELETE FROM albums")
        for (t in tracks) {
            exec("INSERT OR IGNORE INTO artists(id, name) VALUES (?, ?)", t.artistId, t.artistName)
            if (t.albumId != null && t.albumTitle != null) {
                exec("INSERT OR IGNORE INTO albums(id, title, artist_id, year) VALUES (?, ?, ?, ?)", t.albumId, t.albumTitle, t.artistId, t.year)
            }
            exec(
                "INSERT INTO tracks(id, path, kind, artist_id, artist_name, album_id, album_title, title, duration_ms, size_bytes, " +
                    "mime_type, codec, year, added_at_ms, cover_art, cover_art_mime, web_dav_node_id) " +
                    "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                t.id, t.path, t.kind.name, t.artistId, t.artistName, t.albumId, t.albumTitle, t.title, t.durationMs, t.sizeBytes,
                t.mimeType, t.codec, t.year, t.addedAtMs, t.coverArt, t.coverArtMime, t.webDavNodeId,
            )
        }
    }

    // --- lyrics / thumbnails / metadata ------------------------------------------------------------------

    /** Track id → whether its stored lyrics are synced (absent = no lyrics). */
    fun lyricsStatus(): Map<String, Boolean> = query("SELECT track_id, synced FROM lyrics") {
        it.getString("track_id")!! to it.getString("synced").orEmpty().isNotBlank()
    }.toMap()

    /** Every track with its lyrics and artwork status, for the dashboard's library health view. */
    fun libraryStatus(): List<TrackStatus> = query(
        "SELECT t.id, t.title, t.artist_name, t.album_title, t.mime_type, t.codec, t.size_bytes, t.duration_ms, t.added_at_ms, " +
            "t.path, t.kind, l.track_id AS lyrics_id, COALESCE(l.synced, '') AS synced, " +
            "(t.cover_art IS NOT NULL OR th.track_id IS NOT NULL) AS has_art, length(th.blob) AS art_len " +
            "FROM tracks t LEFT JOIN lyrics l ON l.track_id = t.id LEFT JOIN thumbnails th ON th.track_id = t.id " +
            "ORDER BY t.artist_name COLLATE NOCASE, t.album_title COLLATE NOCASE, t.title COLLATE NOCASE",
    ) {
        TrackStatus(
            trackId = it.getString("id")!!,
            title = it.getString("title")!!,
            artistName = it.getString("artist_name")!!,
            albumTitle = it.getString("album_title"),
            mimeType = it.getString("mime_type"),
            codec = it.getString("codec"),
            sizeBytes = it.getLong("size_bytes"),
            durationMs = it.getLong("duration_ms"),
            addedAtMs = it.getLong("added_at_ms"),
            path = it.getString("path")!!,
            kind = runCatching { TrackKind.valueOf(it.getString("kind")!!) }.getOrDefault(TrackKind.LOCAL),
            hasLyrics = it.getString("lyrics_id") != null,
            hasSyncedLyrics = it.getString("synced").orEmpty().isNotBlank(),
            hasArtwork = it.getInt("has_art") != 0,
            artVersion = longOrNull(it, "art_len"),
        )
    }

    fun lyrics(trackId: String): LyricsRecord? =
        query("SELECT track_id, synced, plain FROM lyrics WHERE track_id = ?", trackId) {
            LyricsRecord(it.getString("track_id")!!, it.getString("synced")!!, it.getString("plain")!!)
        }.firstOrNull()

    fun setLyrics(record: LyricsRecord) = tx {
        exec("DELETE FROM lyrics WHERE track_id = ?", record.trackId)
        exec("INSERT INTO lyrics(track_id, synced, plain) VALUES (?, ?, ?)", record.trackId, record.synced, record.plain)
    }

    fun deleteLyrics(trackId: String) = tx {
        exec("DELETE FROM lyrics WHERE track_id = ?", trackId)
    }

    fun thumbnail(trackId: String): ThumbnailRecord? =
        query("SELECT track_id, blob, mime FROM thumbnails WHERE track_id = ?", trackId) {
            ThumbnailRecord(it.getString("track_id")!!, it.getBytes("blob")!!, it.getString("mime")!!)
        }.firstOrNull()

    fun setThumbnail(record: ThumbnailRecord) = tx {
        exec("DELETE FROM thumbnails WHERE track_id = ?", record.trackId)
        exec("INSERT INTO thumbnails(track_id, blob, mime) VALUES (?, ?, ?)", record.trackId, record.blob, record.mimeType)
    }

    fun metadata(trackId: String): MetadataRecord? =
        query("SELECT track_id, mb_recording_id, youtube_video_id, source FROM metadata_cache WHERE track_id = ?", trackId) {
            MetadataRecord(
                trackId = it.getString("track_id")!!,
                musicbrainzRecordingId = it.getString("mb_recording_id"),
                youtubeVideoId = it.getString("youtube_video_id"),
                source = it.getString("source") ?: "scan",
            )
        }.firstOrNull()

    fun setMetadata(record: MetadataRecord) = tx {
        exec("DELETE FROM metadata_cache WHERE track_id = ?", record.trackId)
        exec(
            "INSERT INTO metadata_cache(track_id, mb_recording_id, youtube_video_id, source) VALUES (?, ?, ?, ?)",
            record.trackId, record.musicbrainzRecordingId, record.youtubeVideoId, record.source,
        )
    }

    // --- users & sessions --------------------------------------------------------------------------------

    private fun rowToUser(rs: ResultSet): ServerUser = ServerUser(
        id = rs.getString("id")!!,
        username = rs.getString("username")!!,
        role = rs.getString("role")!!,
        createdAtMs = longOrNull(rs, "created_at_ms") ?: 0,
    )

    fun users(): List<ServerUser> = query("SELECT id, username, role, created_at_ms FROM users ORDER BY username", row = { rowToUser(it) })

    fun user(id: String): ServerUser? = query("SELECT id, username, role, created_at_ms FROM users WHERE id = ?", id, row = { rowToUser(it) }).firstOrNull()

    fun userByUsername(username: String): ServerUser? =
        query("SELECT id, username, role, created_at_ms FROM users WHERE username = ?", username, row = { rowToUser(it) }).firstOrNull()

    fun userWithPasswordHash(id: String): Pair<ServerUser, String>? =
        query("SELECT id, username, role, password_hash, created_at_ms FROM users WHERE id = ?", id) {
            rowToUser(it) to it.getString("password_hash")!!
        }.firstOrNull()

    fun createUser(user: ServerUser, passwordHash: String) {
        exec(
            "INSERT INTO users(id, username, password_hash, role, created_at_ms) VALUES (?, ?, ?, ?, ?)",
            user.id, user.username, passwordHash, user.role, user.createdAtMs,
        )
    }

    fun updateUserPassword(userId: String, passwordHash: String) {
        exec("UPDATE users SET password_hash = ? WHERE id = ?", passwordHash, userId)
    }

    fun updateUserRole(userId: String, role: String) {
        exec("UPDATE users SET role = ? WHERE id = ?", role, userId)
    }

    fun deleteUser(userId: String) = tx {
        exec("DELETE FROM play_events WHERE user_id = ?", userId)
        exec("DELETE FROM playback_state WHERE user_id = ?", userId)
        exec("DELETE FROM sessions WHERE user_id = ?", userId)
        exec("DELETE FROM users WHERE id = ?", userId)
    }

    fun session(tokenHash: String): ServerSession? =
        query("SELECT token_hash, user_id, expires_epoch_ms FROM sessions WHERE token_hash = ?", tokenHash) {
            ServerSession(it.getString("token_hash")!!, it.getString("user_id")!!, it.getLong("expires_epoch_ms"))
        }.firstOrNull()

    fun insertSession(session: ServerSession) {
        exec("INSERT INTO sessions(token_hash, user_id, expires_epoch_ms) VALUES (?, ?, ?)", session.tokenHash, session.userId, session.expiresEpochMs)
    }

    /** Inserts a session with the device details the dashboard shows. [userAgent] is trimmed to 200 chars. */
    fun insertSession(session: ServerSession, userAgent: String?, ip: String?, createdAtMs: Long) {
        exec(
            "INSERT INTO sessions(token_hash, user_id, expires_epoch_ms, created_at_ms, last_seen_ms, user_agent, ip) VALUES (?, ?, ?, ?, ?, ?, ?)",
            session.tokenHash, session.userId, session.expiresEpochMs, createdAtMs, createdAtMs, userAgent?.take(200), ip?.take(64),
        )
    }

    fun sessionCreatedAt(tokenHash: String): Long? =
        query("SELECT created_at_ms FROM sessions WHERE token_hash = ?", tokenHash) { longOrNull(it, "created_at_ms") }.firstOrNull()

    fun extendSession(tokenHash: String, expiresEpochMs: Long) {
        exec("UPDATE sessions SET expires_epoch_ms = ? WHERE token_hash = ?", expiresEpochMs, tokenHash)
    }

    fun touchSession(tokenHash: String, atMs: Long) {
        exec("UPDATE sessions SET last_seen_ms = ? WHERE token_hash = ?", atMs, tokenHash)
    }

    fun sessionDetails(): List<SessionDetail> = query(
        "SELECT s.token_hash, s.user_id, u.username, s.created_at_ms, s.last_seen_ms, s.expires_epoch_ms, s.user_agent, s.ip " +
            "FROM sessions s JOIN users u ON u.id = s.user_id ORDER BY COALESCE(s.last_seen_ms, s.created_at_ms, 0) DESC",
    ) {
        SessionDetail(
            tokenHash = it.getString("token_hash")!!,
            userId = it.getString("user_id")!!,
            username = it.getString("username")!!,
            createdAtMs = longOrNull(it, "created_at_ms"),
            lastSeenMs = longOrNull(it, "last_seen_ms"),
            expiresEpochMs = it.getLong("expires_epoch_ms"),
            userAgent = it.getString("user_agent"),
            ip = it.getString("ip"),
        )
    }

    fun deleteSession(tokenHash: String) {
        exec("DELETE FROM sessions WHERE token_hash = ?", tokenHash)
    }

    /** Invalidates every session for a user (used after a password reset). */
    fun deleteSessionsForUser(userId: String) {
        exec("DELETE FROM sessions WHERE user_id = ?", userId)
    }

    // --- server settings (changed from the dashboard) ---------------------------------------------

    fun setting(key: String): String? =
        query("SELECT value FROM settings WHERE key = ?", key) { it.getString(1) }.firstOrNull()

    fun setSetting(key: String, value: String?) {
        if (value == null) exec("DELETE FROM settings WHERE key = ?", key)
        else exec("INSERT INTO settings(key, value) VALUES(?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value", key, value)
    }

    // --- edited track details ----------------------------------------------------------------------

    fun trackOverrides(): Map<String, TrackOverride> =
        query("SELECT * FROM track_overrides") { rowToOverride(it) }.associateBy { it.trackId }

    fun trackOverride(trackId: String): TrackOverride? =
        query("SELECT * FROM track_overrides WHERE track_id = ?", trackId) { rowToOverride(it) }.firstOrNull()

    /**
     * Saves edited details and applies them to the library now. The first edit remembers the file's
     * own values, so [clearTrackOverride] can restore them without a rescan. Returns the updated track.
     */
    fun setTrackOverride(o: TrackOverride): ServerTrack? = tx {
        val current = track(o.trackId) ?: return@tx null
        val existing = trackOverride(o.trackId)
        exec(
            "INSERT INTO track_overrides(track_id, title, artist_name, album_title, year, updated_at_ms, " +
                "orig_title, orig_artist_name, orig_album_title, orig_year) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?) " +
                "ON CONFLICT(track_id) DO UPDATE SET title = excluded.title, artist_name = excluded.artist_name, " +
                "album_title = excluded.album_title, year = excluded.year, updated_at_ms = excluded.updated_at_ms",
            o.trackId, o.title, o.artistName, o.albumTitle, o.year, o.updatedAtMs,
            current.title, current.artistName, current.albumTitle, current.year,
        )
        val base = if (existing == null) current else originalTrack(current)
        writeTracks(listOf(base))
        pruneArtistsAndAlbums()
        track(o.trackId)
    }

    /** Removes edits and restores the file's own details. Returns the restored track. */
    fun clearTrackOverride(trackId: String): ServerTrack? = tx {
        val current = track(trackId) ?: return@tx null
        if (trackOverride(trackId) == null) return@tx current
        val original = originalTrack(current)
        exec("DELETE FROM track_overrides WHERE track_id = ?", trackId)
        writeTracks(listOf(original))
        pruneArtistsAndAlbums()
        track(trackId)
    }

    /** The track as its file describes it (before edits), from the values saved at the first edit. */
    private fun originalTrack(current: ServerTrack): ServerTrack {
        val row = query("SELECT orig_title, orig_artist_name, orig_album_title, orig_year FROM track_overrides WHERE track_id = ?", current.id) {
            listOf(it.getString("orig_title"), it.getString("orig_artist_name"), it.getString("orig_album_title"), intOrNull(it, "orig_year")?.toString())
        }.firstOrNull() ?: return current
        val artist = row[1] ?: current.artistName
        val album = row[2]
        return ServerTrack(
            id = current.id, path = current.path, kind = current.kind,
            artistId = app.resona.server.shared.artistIdOf(artist), artistName = artist,
            albumId = album?.let { app.resona.server.shared.albumIdOf(it, artist) }, albumTitle = album,
            title = row[0] ?: current.title, durationMs = current.durationMs, mimeType = current.mimeType,
            sizeBytes = current.sizeBytes, codec = current.codec, year = row[3]?.toInt(), addedAtMs = current.addedAtMs,
            coverArt = current.coverArt, coverArtMime = current.coverArtMime, webDavNodeId = current.webDavNodeId,
        )
    }

    private fun pruneArtistsAndAlbums() {
        exec("DELETE FROM artists WHERE id NOT IN (SELECT artist_id FROM tracks)")
        exec("DELETE FROM albums WHERE id NOT IN (SELECT album_id FROM tracks WHERE album_id IS NOT NULL)")
    }

    private fun rowToOverride(rs: ResultSet) = TrackOverride(
        trackId = rs.getString("track_id")!!,
        title = rs.getString("title"),
        artistName = rs.getString("artist_name"),
        albumTitle = rs.getString("album_title"),
        year = intOrNull(rs, "year"),
        updatedAtMs = rs.getLong("updated_at_ms"),
    )

    fun deleteThumbnail(trackId: String) = exec("DELETE FROM thumbnails WHERE track_id = ?", trackId)

    // --- play history ------------------------------------------------------------------------------

    /** Starts a play of [track] for [userId]; returns the new event id. */
    fun insertPlay(
        userId: String,
        track: ServerTrack,
        startedAtMs: Long,
        playedMs: Long,
        durationMs: Long,
        completed: Boolean,
        client: String?,
        deviceId: String? = null,
        deviceName: String? = null,
    ): Long = tx {
        exec(
            "INSERT INTO play_events(user_id, track_id, title, artist_name, album_title, is_video, started_at_ms, " +
                "played_ms, duration_ms, completed, client, device_id, device_name) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            userId, track.id, track.title, track.artistName, track.albumTitle,
            if (track.mimeType?.startsWith("video/") == true) 1 else 0,
            startedAtMs, playedMs, durationMs, if (completed) 1 else 0, client, deviceId, deviceName,
        )
        query("SELECT last_insert_rowid() AS id") { it.getLong("id") }.first()
    }

    /** Updates the listened time of the user's own play; false if it isn't theirs or doesn't exist. */
    fun updatePlay(id: Long, userId: String, playedMs: Long, durationMs: Long, completed: Boolean): Boolean =
        exec(
            "UPDATE play_events SET played_ms = MAX(played_ms, ?), duration_ms = CASE WHEN ? > 0 THEN ? ELSE duration_ms END, " +
                "completed = MAX(completed, ?) WHERE id = ? AND user_id = ?",
            playedMs, durationMs, durationMs, if (completed) 1 else 0, id, userId,
        ) > 0

    /** Newest first. [userId] null = everyone (admin log). [beforeMs] pages backwards. */
    fun playHistory(userId: String?, limit: Int, beforeMs: Long? = null, minPlayedMs: Long = 0, deviceId: String? = null): List<PlayEvent> {
        val where = mutableListOf("p.played_ms >= ?")
        val args = mutableListOf<Any?>(minPlayedMs)
        if (userId != null) { where += "p.user_id = ?"; args += userId }
        if (deviceId != null) { where += "COALESCE(p.device_id, '') = ?"; args += deviceId }
        if (beforeMs != null) { where += "p.started_at_ms < ?"; args += beforeMs }
        args += limit.coerceIn(1, 500)
        return query(
            "SELECT p.*, u.username FROM play_events p LEFT JOIN users u ON u.id = p.user_id " +
                "WHERE ${where.joinToString(" AND ")} ORDER BY p.started_at_ms DESC, p.id DESC LIMIT ?",
            *args.toTypedArray(),
        ) { rowToPlay(it) }
    }

    /**
     * The devices a user (or everyone, when [userId] is null) played on, most recent first. Plays
     * from before devices were recorded share the id "" ("Earlier plays").
     */
    fun playDevices(userId: String?): List<PlayDevice> = query(
        "SELECT p.user_id, u.username, COALESCE(p.device_id, '') AS did, MAX(p.device_name) AS dname, MAX(p.client) AS client, " +
            "COUNT(*) AS plays, SUM(p.played_ms) AS ms, MAX(p.started_at_ms) AS last_ms FROM play_events p " +
            "LEFT JOIN users u ON u.id = p.user_id" + (if (userId != null) " WHERE p.user_id = ?" else "") +
            " GROUP BY p.user_id, did ORDER BY last_ms DESC LIMIT 200",
        *listOfNotNull<Any>(userId).toTypedArray(),
    ) {
        PlayDevice(
            userId = it.getString("user_id")!!, username = it.getString("username"),
            deviceId = it.getString("did") ?: "", deviceName = it.getString("dname"), client = it.getString("client"),
            plays = it.getInt("plays"), playedMs = it.getLong("ms"), lastPlayedMs = it.getLong("last_ms"),
        )
    }

    // --- playback sync -----------------------------------------------------------------------------

    /** What [userId] last played, on which device (one row per user; the latest device wins). */
    fun playbackState(userId: String): PlaybackState? = query(
        "SELECT * FROM playback_state WHERE user_id = ?", userId,
    ) {
        PlaybackState(
            userId = it.getString("user_id")!!, deviceId = it.getString("device_id")!!, deviceName = it.getString("device_name"),
            trackId = it.getString("track_id"), positionMs = it.getLong("position_ms"), playing = it.getInt("playing") != 0,
            queue = it.getString("queue").orEmpty().split('\n').filter { id -> id.isNotEmpty() }, queueIndex = it.getInt("queue_index"),
            updatedAtMs = it.getLong("updated_at_ms"),
        )
    }.firstOrNull()

    fun savePlaybackState(state: PlaybackState) {
        exec(
            "INSERT INTO playback_state(user_id, device_id, device_name, track_id, position_ms, playing, queue, queue_index, updated_at_ms) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT(user_id) DO UPDATE SET device_id = excluded.device_id, " +
                "device_name = excluded.device_name, track_id = excluded.track_id, position_ms = excluded.position_ms, " +
                "playing = excluded.playing, queue = excluded.queue, queue_index = excluded.queue_index, updated_at_ms = excluded.updated_at_ms",
            state.userId, state.deviceId, state.deviceName, state.trackId, state.positionMs, if (state.playing) 1 else 0,
            state.queue.joinToString("\n"), state.queueIndex, state.updatedAtMs,
        )
    }

    /** Every play started at or after [sinceMs] (for analytics), oldest first. */
    fun playsSince(sinceMs: Long, userId: String? = null): List<PlayEvent> = query(
        "SELECT p.*, u.username FROM play_events p LEFT JOIN users u ON u.id = p.user_id WHERE p.started_at_ms >= ?" +
            (if (userId != null) " AND p.user_id = ?" else "") + " ORDER BY p.started_at_ms",
        *listOfNotNull<Any>(sinceMs, userId).toTypedArray(),
    ) { rowToPlay(it) }

    /** Removes one of the user's plays, or all of them when [id] is null. Returns rows removed. */
    fun deleteHistory(userId: String, id: Long? = null): Int =
        if (id == null) exec("DELETE FROM play_events WHERE user_id = ?", userId)
        else exec("DELETE FROM play_events WHERE user_id = ? AND id = ?", userId, id)

    private fun rowToPlay(rs: ResultSet) = PlayEvent(
        id = rs.getLong("id"),
        userId = rs.getString("user_id")!!,
        username = rs.getString("username"),
        trackId = rs.getString("track_id")!!,
        title = rs.getString("title")!!,
        artistName = rs.getString("artist_name")!!,
        albumTitle = rs.getString("album_title"),
        isVideo = rs.getInt("is_video") != 0,
        startedAtMs = rs.getLong("started_at_ms"),
        playedMs = rs.getLong("played_ms"),
        durationMs = rs.getLong("duration_ms"),
        completed = rs.getInt("completed") != 0,
        client = rs.getString("client"),
        deviceId = rs.getString("device_id"),
        deviceName = rs.getString("device_name"),
    )

    // --- media tokens (hashes only) ----------------------------------------------------------------

    fun saveMediaToken(tokenHash: String, userId: String, sessionHash: String, expiresAtMs: Long) {
        exec("INSERT OR REPLACE INTO media_tokens(token_hash, user_id, session_hash, expires_at_ms) VALUES (?, ?, ?, ?)", tokenHash, userId, sessionHash, expiresAtMs)
    }

    /** (user id, session hash, expiry) behind a media token's hash. */
    fun mediaToken(tokenHash: String): Triple<String, String, Long>? =
        query("SELECT user_id, session_hash, expires_at_ms FROM media_tokens WHERE token_hash = ?", tokenHash) {
            Triple(it.getString("user_id")!!, it.getString("session_hash")!!, it.getLong("expires_at_ms"))
        }.firstOrNull()

    fun deleteExpiredMediaTokens(nowMs: Long) {
        exec("DELETE FROM media_tokens WHERE expires_at_ms < ?", nowMs)
    }

    fun deleteExpiredSessions() {
        exec("DELETE FROM sessions WHERE expires_epoch_ms < ?", System.currentTimeMillis())
    }

    override fun close() = synchronized(dbLock) { conn.close() }

    private companion object {
        /** Every track column except the cover blob, which reads as NULL. */
        const val TRACK_SELECT = "SELECT id, path, kind, artist_id, artist_name, album_id, album_title, title, " +
            "duration_ms, size_bytes, mime_type, codec, year, added_at_ms, NULL AS cover_art, cover_art_mime, web_dav_node_id"
        /** Track columns without the cover blob (NULL in its place), plus the artwork's size as a version. */
        const val LISTING = "SELECT t.id, t.path, t.kind, t.artist_id, t.artist_name, t.album_id, t.album_title, t.title, " +
            "t.duration_ms, t.size_bytes, t.mime_type, t.codec, t.year, t.added_at_ms, NULL AS cover_art, t.cover_art_mime, " +
            "t.web_dav_node_id, length(th.blob) AS art_len FROM tracks t LEFT JOIN thumbnails th ON th.track_id = t.id"
        val SCHEMA = listOf(
            """
            CREATE TABLE IF NOT EXISTS tracks (
                id TEXT PRIMARY KEY, path TEXT NOT NULL UNIQUE, kind TEXT NOT NULL,
                artist_id TEXT NOT NULL, artist_name TEXT NOT NULL,
                album_id TEXT, album_title TEXT,
                title TEXT NOT NULL, duration_ms INTEGER NOT NULL, size_bytes INTEGER NOT NULL,
                mime_type TEXT, codec TEXT, year INTEGER, added_at_ms INTEGER NOT NULL,
                cover_art BLOB, cover_art_mime TEXT, web_dav_node_id TEXT
            )
            """,
            "CREATE TABLE IF NOT EXISTS artists (id TEXT PRIMARY KEY, name TEXT NOT NULL UNIQUE)",
            "CREATE TABLE IF NOT EXISTS albums (id TEXT PRIMARY KEY, title TEXT NOT NULL, artist_id TEXT NOT NULL, year INTEGER)",
            "CREATE TABLE IF NOT EXISTS lyrics (track_id TEXT PRIMARY KEY, synced TEXT NOT NULL, plain TEXT NOT NULL)",
            "CREATE TABLE IF NOT EXISTS thumbnails (track_id TEXT PRIMARY KEY, blob BLOB NOT NULL, mime TEXT NOT NULL)",
            "CREATE TABLE IF NOT EXISTS metadata_cache (track_id TEXT PRIMARY KEY, mb_recording_id TEXT, youtube_video_id TEXT, source TEXT)",
            """
            CREATE TABLE IF NOT EXISTS users (
                id TEXT PRIMARY KEY, username TEXT NOT NULL UNIQUE, password_hash TEXT NOT NULL,
                role TEXT NOT NULL, created_at_ms INTEGER NOT NULL
            )
            """,
            """
            CREATE TABLE IF NOT EXISTS sessions (
                token_hash TEXT PRIMARY KEY, user_id TEXT NOT NULL, expires_epoch_ms INTEGER NOT NULL
            )
            """,
            """
            CREATE TABLE IF NOT EXISTS play_events (
                id INTEGER PRIMARY KEY AUTOINCREMENT, user_id TEXT NOT NULL, track_id TEXT NOT NULL,
                title TEXT NOT NULL, artist_name TEXT NOT NULL, album_title TEXT, is_video INTEGER NOT NULL,
                started_at_ms INTEGER NOT NULL, played_ms INTEGER NOT NULL, duration_ms INTEGER NOT NULL,
                completed INTEGER NOT NULL, client TEXT
            )
            """,
            "CREATE INDEX IF NOT EXISTS play_events_user_time ON play_events(user_id, started_at_ms)",
            "CREATE INDEX IF NOT EXISTS play_events_time ON play_events(started_at_ms)",
            """
            CREATE TABLE IF NOT EXISTS playback_state (
                user_id TEXT PRIMARY KEY, device_id TEXT NOT NULL, device_name TEXT, track_id TEXT,
                position_ms INTEGER NOT NULL, playing INTEGER NOT NULL, queue TEXT, queue_index INTEGER NOT NULL,
                updated_at_ms INTEGER NOT NULL
            )
            """,
            """
            CREATE TABLE IF NOT EXISTS track_overrides (
                track_id TEXT PRIMARY KEY, title TEXT, artist_name TEXT, album_title TEXT, year INTEGER,
                updated_at_ms INTEGER NOT NULL,
                orig_title TEXT, orig_artist_name TEXT, orig_album_title TEXT, orig_year INTEGER
            )
            """,
            """
            CREATE TABLE IF NOT EXISTS media_tokens (
                token_hash TEXT PRIMARY KEY, user_id TEXT NOT NULL, session_hash TEXT NOT NULL,
                expires_at_ms INTEGER NOT NULL
            )
            """,
            "CREATE TABLE IF NOT EXISTS settings (key TEXT PRIMARY KEY, value TEXT NOT NULL)",
        )
    }
}

/** Surface sqlite integrity violations distinctly (unique username etc.). */
fun SQLException.isIntegrityConstraint() = message?.contains("UNIQUE") == true
