package app.resona.core.player

/**
 * Codec support and transcoding fallback matrix (SEN-49).
 *
 * A track is playable when its codec is in [supportedCodecs] and the server can either serve it
 * natively or transcode it. When the server cannot, the client must refuse rather than play a
 * broken stream — that is the safety property this matrix enforces.
 *
 * The matrix is provider-agnostic: it is a capability negotiation table, not a branch on a
 * provider class (architectural rule 2).
 */
object CodecMatrix {
    /** Codecs the client can decode on any device this build targets (minSdk 23, Android 14+). */
    val supportedCodecs: Set<String> = setOf(
        "mp3", "aac", "ogg", "opus", "flac", "wav", "m4a", "alac",
    )

    /** Codecs the server is known to transcode to when asked (Subsonic `f` parameter). */
    val transcodeTargets: Map<String, Set<String>> = mapOf(
        "mp3" to setOf("mp3", "aac"),
        "aac" to setOf("mp3", "aac"),
        "ogg" to setOf("mp3", "aac"),
        "opus" to setOf("mp3", "aac"),
        "flac" to setOf("mp3", "aac"),
        "wav" to setOf("mp3", "aac"),
        "m4a" to setOf("mp3", "aac"),
        "alac" to setOf("mp3", "aac"),
        "ac3" to setOf("mp3", "aac"),
        "dts" to setOf("mp3", "aac"),
    )

    /**
     * Resolution result for a single track.
     *
     * - [supported] — the client can decode it.
     * - [transcoded] — the server will transcode it to a client-supported format.
     * - [reason] — human-readable explanation when not playable.
     */
    data class Resolution(
        val codec: String,
        val supported: Boolean,
        val transcoded: Boolean,
        val targetFormat: String?,
        val reason: String?,
    ) {
        val playable: Boolean get() = supported || transcoded
    }

    /** Resolve a track's codec against the matrix. */
    fun resolve(codec: String, serverTranscodes: Boolean): Resolution {
        val normalized = codec.lowercase().removePrefix("audio/")
        if (normalized in supportedCodecs) {
            return Resolution(normalized, supported = true, transcoded = false, targetFormat = null, reason = null)
        }
        val targets = transcodeTargets[normalized].orEmpty()
        val target = targets.firstOrNull { it in supportedCodecs }
        if (serverTranscodes && target != null) {
            return Resolution(normalized, supported = false, transcoded = true, targetFormat = target,
                reason = "server transcodes $normalized to $target")
        }
        return Resolution(normalized, supported = false, transcoded = false, targetFormat = null,
            reason = "codec $normalized is neither natively supported nor transcodable")
    }

    /** The set of formats the client can actually render. */
    fun renderableFormats(): Set<String> = supportedCodecs
}