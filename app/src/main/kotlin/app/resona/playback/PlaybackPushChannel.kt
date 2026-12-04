package app.resona.playback

import app.resona.core.provider.PlaybackEvent
import app.resona.core.provider.PlaybackPushProvider
import app.resona.core.provider.PlaybackPushUnsupportedException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.min

/**
 * Keeps the live playback stream open while [run] runs (the caller runs it only while the app is
 * in the foreground or playing) and feeds it to [session]:
 *  - the first frame after every (re)connect is the current state, so nothing depends on frames
 *    missed while disconnected;
 *  - a dropped connection reconnects with exponential backoff (1 s … 30 s, with jitter), reset once
 *    a connection has stayed up for 30 s;
 *  - while it can't connect, and for good when the server has no stream (older version), the
 *    state is read now and then instead ([PlaybackSyncSession.poll]).
 *
 * Commands from other devices go to [onCommand] (on the collector's thread: the main thread).
 */
class PlaybackPushChannel(
    private val provider: PlaybackPushProvider,
    private val session: PlaybackSyncSession,
    private val playingHere: () -> Boolean,
    private val onCommand: (PlaybackEvent.Command) -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
    private val random: () -> Double = Math::random,
    private val sleep: suspend (Long) -> Unit = { delay(it) },
) {
    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    /** Connects, reconnects and falls back until cancelled. */
    suspend fun run() {
        var failures = 0
        var supported = true
        try {
            while (true) {
                if (!supported) {
                    runCatching { session.poll(playingHere()) }
                    sleep(if (playingHere()) POLL_PLAYING_MS else POLL_IDLE_MS)
                    continue
                }
                var openedAt = 0L
                try {
                    provider.playbackEvents().collect { event ->
                        if (openedAt == 0L) {
                            openedAt = now()
                            _connected.value = true
                        }
                        handle(event)
                    }
                } catch (c: CancellationException) {
                    throw c
                } catch (_: PlaybackPushUnsupportedException) {
                    supported = false
                } catch (_: Throwable) {
                    // Dropped, refused or unreachable: retry below.
                }
                if (_connected.value) {
                    _connected.value = false
                    session.onDevices(null)
                }
                if (!supported) continue
                if (openedAt != 0L && now() - openedAt >= STABLE_MS) failures = 0
                failures++
                // Keep "Playing on …" current while the stream is down.
                if (failures >= 2) runCatching { session.poll(playingHere()) }
                sleep(backoffMs(failures))
            }
        } finally {
            _connected.value = false
        }
    }

    internal fun backoffMs(failures: Int): Long {
        val base = min(MAX_BACKOFF_MS, 1_000L shl (failures - 1).coerceIn(0, 15))
        return (base * (0.75 + random() * 0.5)).toLong()
    }

    private fun handle(event: PlaybackEvent) {
        when (event) {
            is PlaybackEvent.State -> session.onState(event.state, event.serverTimeMs, playingHere())
            is PlaybackEvent.Devices -> {
                session.onServerTime(event.serverTimeMs)
                session.onDevices(event.deviceIds)
            }
            is PlaybackEvent.Command -> onCommand(event)
            is PlaybackEvent.Ping -> session.onServerTime(event.serverTimeMs)
        }
    }

    internal companion object {
        const val MAX_BACKOFF_MS = 30_000L
        const val STABLE_MS = 30_000L
        const val POLL_PLAYING_MS = 8_000L
        const val POLL_IDLE_MS = 20_000L
    }
}
