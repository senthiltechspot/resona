package app.resona.core.player.audio

/**
 * Persistable equalizer + effect settings. Band levels are millibels (mB) — the unit the platform
 * [android.media.audiofx.Equalizer] speaks. Deliberately free of any Android type so it can be unit
 * tested and stored as one opaque string in prefs.
 */
data class EqualizerConfig(
    val enabled: Boolean = false,
    /** A platform preset name, or [CUSTOM] once the user has moved a band by hand. */
    val preset: String = CUSTOM,
    /** One level per band, millibels. Empty until the device has reported its band count. */
    val bandLevelsMb: List<Int> = emptyList(),
    /** 0..1000 per-mille strength for BassBoost. */
    val bassBoost: Int = 0,
    /** 0..1000 per-mille strength for Virtualizer ("surround sound"). */
    val virtualizer: Int = 0,
) {
    fun encode(): String = listOf(
        if (enabled) "1" else "0",
        preset.filter { it != FIELD },
        bandLevelsMb.joinToString(","),
        bassBoost.toString(),
        virtualizer.toString(),
    ).joinToString(FIELD.toString())

    fun withBand(index: Int, valueMb: Int, min: Int, max: Int): EqualizerConfig {
        if (index !in bandLevelsMb.indices) return this
        val next = bandLevelsMb.toMutableList()
        next[index] = valueMb.coerceIn(min, max)
        return copy(preset = CUSTOM, bandLevelsMb = next)
    }

    companion object {
        const val CUSTOM = "Custom"
        private const val FIELD = ''
        val DISABLED = EqualizerConfig()

        fun decode(raw: String?): EqualizerConfig {
            if (raw.isNullOrBlank()) return DISABLED
            val parts = raw.split(FIELD)
            return runCatching {
                EqualizerConfig(
                    enabled = parts.getOrNull(0) == "1",
                    preset = parts.getOrNull(1)?.trim()?.ifBlank { CUSTOM } ?: CUSTOM,
                    bandLevelsMb = parts.getOrNull(2).orEmpty()
                        .split(",").mapNotNull { it.trim().toIntOrNull() },
                    bassBoost = parts.getOrNull(3)?.trim()?.toIntOrNull()?.coerceIn(0, 1000) ?: 0,
                    virtualizer = parts.getOrNull(4)?.trim()?.toIntOrNull()?.coerceIn(0, 1000) ?: 0,
                )
            }.getOrDefault(DISABLED)
        }
    }
}
