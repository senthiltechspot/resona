package app.resona.server.sqlite

import app.resona.server.shared.LyricsRecord
import app.resona.server.shared.MetadataRecord
import app.resona.server.shared.ServerAlbum
import app.resona.server.shared.ServerArtist
import app.resona.server.shared.ServerSession
import app.resona.server.shared.ServerTrack
import app.resona.server.shared.ServerUser
import app.resona.server.shared.SessionDetail
import app.resona.server.shared.ThumbnailRecord
import app.resona.server.shared.TrackKind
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
 * `tracks`, `artists`, `albums`, `lyrics`, `thumbnails`, `metadata_cache`, `users`, `sessions`.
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

    fun tracks(): List<ServerTrack> = query("SELECT * FROM tracks ORDER BY title") { rowToTrack(it) }

    fun track(id: String): ServerTrack? = query("SELECT * FROM tracks WHERE id = ?", id) { rowToTrack(it) }.firstOrNull()

    fun tracksForAlbum(albumId: String): List<ServerTrack> =
        query("SELECT * FROM tracks WHERE album_id = ? ORDER BY title", albumId) { rowToTrack(it) }

    fun tracksForArtist(artistId: String): List<ServerTrack> =
        query("SELECT * FROM tracks WHERE artist_id = ? ORDER BY album_id, title", artistId) { rowToTrack(it) }

    /** Artwork for an album: the first track in it that carries a stored thumbnail. */
    fun albumThumbnail(albumId: String): ThumbnailRecord? = synchronized(dbLock) {
        for (t in tracksForAlbum(albumId)) {
            val thumb = thumbnail(t.id)
            if (thumb != null) return@synchronized thumb
        }
        null
    }

    fun search(term: String): List<ServerTrack> {
        val q = term.trim().lowercase().ifBlank { return emptyList() }
        val escaped = q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
        val like = "%$escaped%"
        return query(
            "SELECT * FROM tracks WHERE LOWER(title) LIKE ? ESCAPE '\\' " +
                "OR LOWER(artist_name) LIKE ? ESCAPE '\\' " +
                "OR LOWER(COALESCE(album_title, '')) LIKE ? ESCAPE '\\' " +
                "ORDER BY title",
            like, like, like,
        ) { rowToTrack(it) }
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
    fun upsertTracks(tracks: List<ServerTrack>) = tx {
        for (t in tracks) {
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
    fun replaceAll(tracks: List<ServerTrack>) = tx {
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
            "(t.cover_art IS NOT NULL OR th.track_id IS NOT NULL) AS has_art " +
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

    fun deleteExpiredSessions() {
        exec("DELETE FROM sessions WHERE expires_epoch_ms < ?", System.currentTimeMillis())
    }

    override fun close() = synchronized(dbLock) { conn.close() }

    private companion object {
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
        )
    }
}

/** Surface sqlite integrity violations distinctly (unique username etc.). */
fun SQLException.isIntegrityConstraint() = message?.contains("UNIQUE") == true
