package app.resona.core.player

import androidx.media3.common.PlaybackException
import app.resona.core.player.PlaybackRecovery.Action
import kotlin.test.Test
import kotlin.test.assertEquals

class PlaybackRecoveryTest {
    private fun decide(code: Int, status: Int? = null, retries: Int = 0, skips: Int = 0, hasNext: Boolean = true) =
        PlaybackRecovery.decide(code, status, retries, skips, hasNext)

    @Test fun `a dropped connection is tried again, not skipped`() {
        assertEquals(Action.Retry, decide(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED))
        assertEquals(Action.Retry, decide(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT))
        assertEquals(Action.Retry, decide(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, status = 503))
        assertEquals(Action.Retry, decide(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, status = 401))
        assertEquals(Action.GiveUp, decide(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, retries = PlaybackRecovery.MAX_RETRIES))
    }

    @Test fun `a song that can't play is skipped, a few times at most`() {
        assertEquals(Action.Skip, decide(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, status = 404))
        assertEquals(Action.Skip, decide(PlaybackException.ERROR_CODE_DECODING_FAILED))
        assertEquals(Action.GiveUp, decide(PlaybackException.ERROR_CODE_DECODING_FAILED, hasNext = false))
        assertEquals(Action.GiveUp, decide(PlaybackException.ERROR_CODE_DECODING_FAILED, skips = PlaybackRecovery.MAX_SKIPS))
    }

    @Test fun `waits grow up to half a minute`() {
        assertEquals(listOf(0L, 1_000L, 2_000L, 4_000L, 8_000L, 16_000L, 30_000L, 30_000L), (0..7).map(PlaybackRecovery::delayMs))
    }
}
