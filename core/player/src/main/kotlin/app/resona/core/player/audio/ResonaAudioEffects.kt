package app.resona.core.player.audio

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Virtualizer

/**
 * Owns the platform audio-effect objects for one ExoPlayer audio session.
 *
 * Every constructor is guarded: many emulator images and some OEM ROMs ship no usable Equalizer, in
 * which case [supported] is false and every method is a silent no-op. Effect objects are cheap to
 * hold but must be released when the session goes away.
 */
class ResonaAudioEffects {
    private var sessionId = 0
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var loudness: LoudnessEnhancer? = null

    val supported: Boolean get() = equalizer != null

    data class Band(val centerFreqHz: Int, val minMb: Int, val maxMb: Int)

    fun bands(): List<Band> {
        val eq = equalizer ?: return emptyList()
        return runCatching {
            val range = eq.bandLevelRange
            (0 until eq.numberOfBands).map { b ->
                Band(eq.getCenterFreq(b.toShort()) / 1000, range[0].toInt(), range[1].toInt())
            }
        }.getOrDefault(emptyList())
    }

    fun presetNames(): List<String> {
        val eq = equalizer ?: return emptyList()
        return runCatching {
            (0 until eq.numberOfPresets).map { eq.getPresetName(it.toShort()) }
        }.getOrDefault(emptyList())
    }

    /** Levels the named preset would set, without leaving it applied. Null if unknown. */
    fun presetBandLevels(presetName: String): List<Int>? {
        val eq = equalizer ?: return null
        return runCatching {
            val idx = (0 until eq.numberOfPresets)
                .firstOrNull { eq.getPresetName(it.toShort()) == presetName } ?: return null
            eq.usePreset(idx.toShort())
            (0 until eq.numberOfBands).map { eq.getBandLevel(it.toShort()).toInt() }
        }.getOrNull()
    }

    /** (Re)bind to [newSessionId]; driven by Player.Listener.onAudioSessionIdChanged. */
    fun attach(newSessionId: Int) {
        if (newSessionId == 0) return
        if (newSessionId == sessionId && equalizer != null) return
        release()
        sessionId = newSessionId
        equalizer = runCatching { Equalizer(EFFECT_PRIORITY, newSessionId) }.getOrNull()
        bassBoost = runCatching { BassBoost(EFFECT_PRIORITY, newSessionId) }.getOrNull()
        virtualizer = runCatching { Virtualizer(EFFECT_PRIORITY, newSessionId) }.getOrNull()
        loudness = runCatching { LoudnessEnhancer(newSessionId) }.getOrNull()
    }

    fun apply(config: EqualizerConfig) {
        val on = config.enabled
        equalizer?.let { eq ->
            runCatching {
                eq.enabled = on
                if (on && config.bandLevelsMb.isNotEmpty()) {
                    val range = eq.bandLevelRange
                    config.bandLevelsMb.forEachIndexed { i, mb ->
                        if (i < eq.numberOfBands) {
                            eq.setBandLevel(
                                i.toShort(),
                                mb.coerceIn(range[0].toInt(), range[1].toInt()).toShort(),
                            )
                        }
                    }
                }
            }
        }
        bassBoost?.let { bb ->
            runCatching {
                bb.enabled = on && config.bassBoost > 0
                if (bb.enabled) bb.setStrength(config.bassBoost.coerceIn(1, 1000).toShort())
            }
        }
        virtualizer?.let { v ->
            runCatching {
                v.enabled = on && config.virtualizer > 0
                if (v.enabled) v.setStrength(config.virtualizer.coerceIn(1, 1000).toShort())
            }
        }
    }

    /** ReplayGain / normalisation target in millibels; 0 turns the enhancer off. */
    fun setLoudnessGainMb(mb: Int) {
        loudness?.let { le ->
            runCatching {
                le.setTargetGain(mb)
                le.enabled = mb != 0
            }
        }
    }

    fun release() {
        equalizer?.let { runCatching { it.release() } }; equalizer = null
        bassBoost?.let { runCatching { it.release() } }; bassBoost = null
        virtualizer?.let { runCatching { it.release() } }; virtualizer = null
        loudness?.let { runCatching { it.release() } }; loudness = null
        sessionId = 0
    }

    private companion object {
        const val EFFECT_PRIORITY = 0
    }
}
