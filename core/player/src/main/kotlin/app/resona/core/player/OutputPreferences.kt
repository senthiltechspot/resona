package app.resona.core.player

/**
 * Output preferences (SEN-20). A single preference object the player reads once at startup and
 * applies to the ExoPlayer pipeline. Deliberately small: one volume, one replay-gain mode, one
 * crossfade toggle. Anything more complex (parametric EQ, AutoEQ) is P6 and out of scope for v0.1.
 */
data class OutputPreferences(
    val volume: Float = 1.0f,
    val replayGainMode: ReplayGainMode = ReplayGainMode.Off,
    val crossfadeMs: Int = 0,
    val normalizeLoudness: Boolean = false,
) {
    init {
        require(volume in 0f..1f) { "volume must be in [0, 1], was $volume" }
        require(crossfadeMs >= 0) { "crossfade must be non-negative, was $crossfadeMs" }
    }

    /** The effective gain applied to [baseVolume] for a track whose [replayGainDb] is known. */
    fun gainFor(baseVolume: Float, replayGainDb: Double?): Float {
        val base = baseVolume.coerceIn(0f, 1f)
        if (replayGainDb == null || replayGainMode == ReplayGainMode.Off) return base
        val gain = when (replayGainMode) {
            ReplayGainMode.Album -> replayGainDb
            ReplayGainMode.Track -> replayGainDb
            ReplayGainMode.Off -> 0.0
        }.let { if (normalizeLoudness) REPLAYGAIN_TARGET_DB - it else it }
        val linear = Math.pow(10.0, gain / 20.0).toFloat()
        return (base * linear).coerceIn(0f, 1f)
    }

    companion object {
        const val REPLAYGAIN_TARGET_DB = -14.0
    }
}

/** How ReplayGain is applied. */
enum class ReplayGainMode {
    /** No gain is applied; the track plays at its authored level. */
    Off,

    /** Gain comes from the track's own tags. */
    Track,

    /** Gain is taken from the album's tags, so an album plays at a consistent level. */
    Album,
}

/**
 * Crossfade behaviour (SEN-21). A crossfade overlaps the tail of one track with the head of the
 * next; [enabled] gates it, [durationMs] is the overlap, and [onlyBetweenAlbums] prevents
 * crossfading within a playlist when the user is scrubbing.
 */
data class CrossfadePreferences(
    val enabled: Boolean = false,
    val durationMs: Int = 0,
    val onlyBetweenAlbums: Boolean = true,
) {
    init { require(durationMs >= 0) }
}

/** A single crossfade step, computed from the current and next track. */
data class CrossfadeStep(
    val overlapMs: Int,
    val fadeOutMs: Int,
    val fadeinMs: Int,
) {
    val totalMs: Int get() = overlapMs + fadeOutMs + fadeinMs
}

/** Compute the crossfade step for transitioning from the current track to the next. */
fun crossfadeStep(prefs: CrossfadePreferences, currentDurationMs: Long, nextDurationMs: Long): CrossfadeStep? {
    if (!prefs.enabled || prefs.durationMs <= 0) return null
    val overlap = prefs.durationMs
        .coerceAtMost(currentDurationMs.toInt() / 2)
        .coerceAtMost(nextDurationMs.toInt() / 2)
    if (overlap < MIN_CROSSFADE_MS) return null
    return CrossfadeStep(
        overlapMs = overlap,
        fadeOutMs = overlap,
        fadeinMs = overlap,
    )
}

private const val MIN_CROSSFADE_MS = 500