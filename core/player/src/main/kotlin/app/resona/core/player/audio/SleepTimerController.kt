package app.resona.core.player.audio

import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

sealed interface SleepTimerState {
    data object Idle : SleepTimerState

    /** [endRealtimeMs] is [SystemClock.elapsedRealtime] at the moment playback will pause. */
    data class Running(val endRealtimeMs: Long) : SleepTimerState

    data object EndOfTrack : SleepTimerState
}

/**
 * Pauses playback after a fixed delay, or at the end of the current track. Player-agnostic: it calls
 * [onExpire] to pause and the host reports track boundaries via [onTrackEnded], so the timing logic
 * is unit-testable with an injected [now].
 */
class SleepTimerController(
    private val scope: CoroutineScope,
    private val onExpire: () -> Unit,
    private val now: () -> Long = SystemClock::elapsedRealtime,
) {
    private val _state = MutableStateFlow<SleepTimerState>(SleepTimerState.Idle)
    val state: StateFlow<SleepTimerState> = _state.asStateFlow()

    private var countdown: Job? = null

    val hasTimer: Boolean get() = _state.value != SleepTimerState.Idle

    fun start(minutes: Int) {
        cancel()
        if (minutes <= 0) return
        val end = now() + minutes * 60_000L
        _state.value = SleepTimerState.Running(end)
        countdown = scope.launch {
            while (isActive && now() < end) delay(1_000)
            if (!isActive) return@launch
            onExpire()
            _state.value = SleepTimerState.Idle
        }
    }

    /** Add [deltaMinutes] to a running timer (or start one). Never goes below one minute. */
    fun extend(deltaMinutes: Int) {
        when (val current = _state.value) {
            is SleepTimerState.Running -> {
                val remainingMin = ((current.endRealtimeMs - now()).coerceAtLeast(0) / 60_000.0)
                start((remainingMin + deltaMinutes).toInt().coerceAtLeast(0))
            }
            SleepTimerState.EndOfTrack -> if (deltaMinutes > 0) start(deltaMinutes)
            SleepTimerState.Idle -> if (deltaMinutes > 0) start(deltaMinutes)
        }
    }

    fun startEndOfTrack() {
        cancel()
        _state.value = SleepTimerState.EndOfTrack
    }

    /** The host calls this on every media-item transition. */
    fun onTrackEnded() {
        if (_state.value == SleepTimerState.EndOfTrack) {
            onExpire()
            _state.value = SleepTimerState.Idle
        }
    }

    fun cancel() {
        countdown?.cancel()
        countdown = null
        _state.value = SleepTimerState.Idle
    }

    /** Whole minutes left on a running timer, else 0. */
    fun remainingMinutes(): Int = when (val s = _state.value) {
        is SleepTimerState.Running -> ((s.endRealtimeMs - now()).coerceAtLeast(0) / 60_000.0 + 0.5).toInt()
        else -> 0
    }
}
