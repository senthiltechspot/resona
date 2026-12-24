package app.resona.core.player

import androidx.media3.common.PlaybackException

/**
 * What to do when playback fails: a dropped connection is tried again (the player keeps its place),
 * a song that can't be played at all is skipped, and a queue of nothing but broken songs stops
 * rather than being raced through. Pure, so it can be unit-tested.
 */
object PlaybackRecovery {
    enum class Action { Retry, Skip, GiveUp }

    const val MAX_RETRIES = 10
    const val MAX_SKIPS = 3

    fun decide(errorCode: Int, httpStatus: Int?, retries: Int, skips: Int, hasNext: Boolean): Action = when {
        isTemporary(errorCode, httpStatus) -> if (retries < MAX_RETRIES) Action.Retry else Action.GiveUp
        hasNext && skips < MAX_SKIPS -> Action.Skip
        else -> Action.GiveUp
    }

    /** The connection or the server, rather than this song. */
    fun isTemporary(errorCode: Int, httpStatus: Int?): Boolean = when (errorCode) {
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> httpStatus !in GONE
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
        PlaybackException.ERROR_CODE_TIMEOUT,
        -> true
        else -> false
    }

    /** At once, then 1, 2, 4 … 30 seconds. */
    fun delayMs(retries: Int): Long =
        if (retries <= 0) 0 else (1_000L shl (retries - 1).coerceAtMost(5)).coerceAtMost(30_000)

    /** Answers that won't change by asking again. */
    val GONE = setOf(404, 410)
}
