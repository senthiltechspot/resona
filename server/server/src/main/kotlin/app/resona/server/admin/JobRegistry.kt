package app.resona.server.admin

import java.util.UUID

/**
 * Background jobs the dashboard can start and watch (bulk lyric and artwork lookups). Only one
 * job of each kind runs at a time; the last [keep] jobs stay listed after they finish.
 */
class JobRegistry(private val keep: Int = 20) {

    class Job(
        val id: String,
        val kind: String,
        val title: String,
        val total: Int,
        val startedAtMs: Long,
    ) {
        @Volatile var processed: Int = 0
        @Volatile var succeeded: Int = 0
        @Volatile var failed: Int = 0
        /** `running`, `done`, `failed` or `cancelled`. */
        @Volatile var state: String = STATE_RUNNING
        @Volatile var finishedAtMs: Long? = null
        @Volatile var message: String? = null
        @Volatile var cancelRequested: Boolean = false

        fun finish(state: String, message: String? = null) {
            this.state = state
            this.message = message
            finishedAtMs = System.currentTimeMillis()
        }
    }

    private val jobs = ArrayDeque<Job>()

    /** Starts a job, or returns null when one of the same [kind] is still running. */
    @Synchronized
    fun start(kind: String, title: String, total: Int): Job? {
        if (jobs.any { it.kind == kind && it.state == STATE_RUNNING }) return null
        val job = Job("job-" + UUID.randomUUID().toString().take(8), kind, title, total, System.currentTimeMillis())
        jobs.addFirst(job)
        while (jobs.size > keep) {
            val oldestFinished = jobs.lastOrNull { it.state != STATE_RUNNING } ?: break
            jobs.remove(oldestFinished)
        }
        return job
    }

    @Synchronized
    fun list(): List<Job> = jobs.toList()

    @Synchronized
    fun get(id: String): Job? = jobs.firstOrNull { it.id == id }

    companion object {
        const val STATE_RUNNING = "running"
        const val STATE_DONE = "done"
        const val STATE_FAILED = "failed"
        const val STATE_CANCELLED = "cancelled"
    }
}
