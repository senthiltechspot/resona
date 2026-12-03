package app.resona.core.player.audio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EqualizerConfigTest {

    @Test fun `round-trips through encode and decode`() {
        val config = EqualizerConfig(
            enabled = true,
            preset = "Rock",
            bandLevelsMb = listOf(-300, 0, 450, 900, -150),
            bassBoost = 600,
            virtualizer = 250,
        )
        assertEquals(config, EqualizerConfig.decode(config.encode()))
    }

    @Test fun `decode of blank or garbage is the disabled default`() {
        assertEquals(EqualizerConfig.DISABLED, EqualizerConfig.decode(null))
        assertEquals(EqualizerConfig.DISABLED, EqualizerConfig.decode(""))
        assertEquals(EqualizerConfig.DISABLED, EqualizerConfig.decode("not a config"))
    }

    @Test fun `withBand clamps and switches the preset to Custom`() {
        val base = EqualizerConfig(enabled = true, preset = "Jazz", bandLevelsMb = listOf(0, 0, 0))
        val moved = base.withBand(1, valueMb = 5000, min = -1500, max = 1500)
        assertEquals(EqualizerConfig.CUSTOM, moved.preset)
        assertEquals(1500, moved.bandLevelsMb[1])
        assertTrue(moved.enabled)
    }

    @Test fun `withBand out of range is a no-op`() {
        val base = EqualizerConfig(bandLevelsMb = listOf(0, 0))
        assertEquals(base, base.withBand(9, 100, -1000, 1000))
    }

    @Test fun `bass and virtualizer strength stays within 0 to 1000`() {
        val decoded = EqualizerConfig.decode(
            EqualizerConfig(bassBoost = 9999, virtualizer = -20).encode(),
        )
        assertTrue(decoded.bassBoost in 0..1000)
        assertTrue(decoded.virtualizer in 0..1000)
    }

    @Test fun `disabled config reports not enabled`() {
        assertFalse(EqualizerConfig.DISABLED.enabled)
    }
}
