package app.resona.core.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.assertFailsWith

/**
 * SEN-20/21 acceptance: output preferences apply gain and crossfade correctly, and refuse
 * out-of-range values rather than silently clamping them.
 */
class OutputPreferencesTest {

    @Test fun `default preferences are sane`() {
        val prefs = OutputPreferences()
        assertEquals(1.0f, prefs.volume)
        assertEquals(ReplayGainMode.Off, prefs.replayGainMode)
        assertEquals(0, prefs.crossfadeMs)
    }

    @Test fun `out-of-range volume is refused`() {
        assertFailsWith<IllegalArgumentException> { OutputPreferences(volume = -0.1f) }
        assertFailsWith<IllegalArgumentException> { OutputPreferences(volume = 1.1f) }
    }

    @Test fun `replay gain is off by default so no gain is applied`() {
        val prefs = OutputPreferences()
        assertEquals(1.0f, prefs.gainFor(1.0f, replayGainDb = -6.0))
    }

    @Test fun `track replay gain applies the authored gain`() {
        val prefs = OutputPreferences(replayGainMode = ReplayGainMode.Track, normalizeLoudness = true)
        val gain = prefs.gainFor(1.0f, replayGainDb = -6.0)
        // -6 dB relative to -14 dB target = -8 dB total → linear ≈ 0.4
        assertTrue(gain < 1.0f, "negative gain should reduce volume")
        assertTrue(gain > 0.3f, "gain should not collapse the track")
    }

    @Test fun `album replay gain is consistent across tracks`() {
        val prefs = OutputPreferences(replayGainMode = ReplayGainMode.Album, normalizeLoudness = true)
        val a = prefs.gainFor(1.0f, replayGainDb = -8.0)
        val b = prefs.gainFor(1.0f, replayGainDb = -8.0)
        assertEquals(a, b)
    }

    @Test fun `crossfade is disabled by default`() {
        val step = crossfadeStep(CrossfadePreferences(), 60_000, 60_000)
        assertNull(step)
    }

    @Test fun `crossfade step overlaps the two tracks`() {
        val prefs = CrossfadePreferences(enabled = true, durationMs = 8_000)
        val step = crossfadeStep(prefs, 60_000, 60_000)!!
        assertEquals(8_000, step.overlapMs)
        assertEquals(8_000, step.fadeOutMs)
        assertEquals(8_000, step.fadeinMs)
    }

    @Test fun `crossfade never exceeds half of either track`() {
        val prefs = CrossfadePreferences(enabled = true, durationMs = 60_000)
        val step = crossfadeStep(prefs, 20_000, 20_000)!!
        assertTrue(step.overlapMs <= 10_000)
    }

    @Test fun `crossfade between very short tracks is skipped`() {
        val prefs = CrossfadePreferences(enabled = true, durationMs = 10_000)
        // 10s overlap needs 20s of track; with 200ms tracks there is nothing to overlap.
        assertNull(crossfadeStep(prefs, 200, 200))
    }

    @Test fun `crossfade only between albums is the default`() {
        assertTrue(CrossfadePreferences().onlyBetweenAlbums)
    }
}