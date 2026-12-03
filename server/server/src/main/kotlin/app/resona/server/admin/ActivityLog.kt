package app.resona.server.admin

/**
 * In-memory record of recent admin-relevant events (sign-ins, user changes, scans, uploads, lyric
 * edits, jobs) for the dashboard's activity feed. Kept in memory only and capped, so it never
 * grows without bound and holds nothing across restarts.
 *
 * Messages must never contain passwords, tokens or URLs that carry credentials.
 */
class ActivityLog(private val capacity: Int = 300) {

    data class Entry(
        val id: Long,
        val atMs: Long,
        /** `info`, `warn` or `error`. */
        val level: String,
        /** Short machine-readable category, e.g. `auth`, `users`, `library`, `lyrics`, `jobs`. */
        val kind: String,
        val actor: String?,
        val message: String,
    )

    private val entries = ArrayDeque<Entry>()
    private var nextId = 1L

    @Synchronized
    fun record(kind: String, message: String, actor: String? = null, level: String = "info") {
        entries.addFirst(Entry(nextId++, System.currentTimeMillis(), level, kind, actor, message))
        while (entries.size > capacity) entries.removeLast()
    }

    /** Newest first. */
    @Synchronized
    fun recent(limit: Int = 50): List<Entry> = entries.take(limit.coerceIn(1, capacity))
}
