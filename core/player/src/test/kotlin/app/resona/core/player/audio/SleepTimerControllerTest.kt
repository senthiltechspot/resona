package app.resona.core.player.audio

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SleepTimerControllerTest {

    private var clock = 0L
    private var expired = 0
    private val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
    private val timer = SleepTimerController(scope, onExpire = { expired++ }, now = { clock })

    @AfterTest fun tearDown() = scope.cancel()

    @Test fun `start puts it into Running with the right deadline`() {
        clock = 10_000
        timer.start(minutes = 30)
        val state = timer.state.value
        assertTrue(state is SleepTimerState.Running)
        assertEquals(10_000 + 30 * 60_000L, (state as SleepTimerState.Running).endRealtimeMs)
        assertTrue(timer.hasTimer)
    }

    @Test fun `start with a non-positive duration stays Idle`() {
        timer.start(0)
        assertEquals(SleepTimerState.Idle, timer.state.value)
    }

    @Test fun `cancel returns to Idle`() {
        timer.start(15)
        timer.cancel()
        assertEquals(SleepTimerState.Idle, timer.state.value)
        assertFalse(timer.hasTimer)
    }

    @Test fun `end of track fires onExpire only on a boundary`() {
        timer.startEndOfTrack()
        assertEquals(SleepTimerState.EndOfTrack, timer.state.value)
        assertEquals(0, expired)
        timer.onTrackEnded()
        assertEquals(1, expired)
        assertEquals(SleepTimerState.Idle, timer.state.value)
    }

    @Test fun `onTrackEnded does nothing without an end-of-track timer`() {
        timer.start(20)
        timer.onTrackEnded()
        assertEquals(0, expired)
        assertTrue(timer.state.value is SleepTimerState.Running)
    }

    @Test fun `extend adds minutes to a running timer`() {
        clock = 0
        timer.start(10)
        clock = 2 * 60_000 // 2 minutes elapsed, 8 remaining
        timer.extend(5)
        val state = timer.state.value as SleepTimerState.Running
        assertEquals(clock + 13 * 60_000L, state.endRealtimeMs)
    }

    @Test fun `remainingMinutes rounds to the nearest whole minute`() {
        clock = 0
        timer.start(45)
        clock = 44 * 60_000 + 20_000 // 40s left -> rounds to 1
        assertEquals(1, timer.remainingMinutes())
        clock = 44 * 60_000 + 45_000 // 15s left -> rounds to 0
        assertEquals(0, timer.remainingMinutes())
    }
}
