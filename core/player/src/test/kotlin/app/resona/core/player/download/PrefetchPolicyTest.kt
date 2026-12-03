package app.resona.core.player.download

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PrefetchPolicyTest {

    private fun mode(
        enabled: Boolean = true,
        offline: Boolean = false,
        wifiOnly: Boolean = false,
        validated: Boolean = true,
        unmetered: Boolean = false,
    ) = PrefetchPolicy.mode(enabled, offline, wifiOnly, validated, unmetered)

    @Test fun `off when the setting is disabled`() {
        assertEquals(PrefetchMode.Off, mode(enabled = false))
    }

    @Test fun `off in offline mode`() {
        assertEquals(PrefetchMode.Off, mode(offline = true, unmetered = true))
    }

    @Test fun `off without validated internet`() {
        assertEquals(PrefetchMode.Off, mode(validated = false, unmetered = true))
    }

    @Test fun `full on an unmetered connection`() {
        assertEquals(PrefetchMode.Full, mode(unmetered = true))
        // Unmetered wins even if wifi-only is set.
        assertEquals(PrefetchMode.Full, mode(unmetered = true, wifiOnly = true))
    }

    @Test fun `head-only on a validated metered connection`() {
        val m = mode(unmetered = false)
        assertTrue(m is PrefetchMode.HeadOnly)
        assertEquals(PrefetchPolicy.HEAD_BYTES, (m as PrefetchMode.HeadOnly).bytes)
    }

    @Test fun `off on metered when the user restricted transfers to wifi`() {
        assertEquals(PrefetchMode.Off, mode(unmetered = false, wifiOnly = true))
    }

    @Test fun `isActive reflects the mode`() {
        assertTrue(PrefetchMode.Full.isActive)
        assertTrue(PrefetchMode.HeadOnly(1).isActive)
        assertTrue(!PrefetchMode.Off.isActive)
    }
}
