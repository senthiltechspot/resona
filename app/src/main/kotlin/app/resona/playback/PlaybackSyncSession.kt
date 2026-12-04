package app.resona.playback

import app.resona.core.provider.PlaybackSaveOutcome
import app.resona.core.provider.PlaybackSyncProvider
import app.resona.core.provider.ProviderResult
import app.resona.core.provider.SyncedPlayback
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What the sync bar above the mini player offers. */
sealed interface SyncBar {
    val state: SyncedPlayback

    /** Another device is playing: "Playing on <device> · Play here". */
    data class PlayingElsewhere(override val state: SyncedPlayback) : SyncBar

    /** Another device stopped somewhere: "Continue from <device> · Continue". */
    data class ContinueFrom(override val state: SyncedPlayback) : SyncBar
}

/**
 * Playback sync with the server, the app's side of the web player's `sync.js`:
 *  - starting playback here saves with takeover, so the other device pauses;
 *  - while playing, routine saves carry [lastSave]; a 409 means another device took over, so this
 *    one pauses and offers "Play here";
 *  - while idle, polling offers "Continue from <device>" for what another device last played.
 *
 * [snapshot] reads the local player (on the main thread) as provider track ids, or null when
 * nothing syncable is playing (e.g. a local-folder song).
 */
class PlaybackSyncSession(
    private val provider: PlaybackSyncProvider,
    private val snapshot: () -> SyncedPlayback?,
    private val pause: () -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val _bar = MutableStateFlow<SyncBar?>(null)
    val bar: StateFlow<SyncBar?> = _bar.asStateFlow()

    /** Server time of this device's last accepted save; 0 until it has played something. */
    var lastSave = 0L
        private set
    private var dismissedAt = 0L

    /** Playback started on this device: claim it. */
    suspend fun onPlaybackStarted() {
        _bar.value = null
        save(takeover = true)
    }

    /** Routine save while playing, and once when this device pauses. */
    suspend fun save(takeover: Boolean = false) {
        // After stepping aside, only an explicit start here (takeover) may save again.
        if (!takeover && _bar.value is SyncBar.PlayingElsewhere) return
        val state = snapshot() ?: return
        when (val result = provider.savePlayback(state, since = lastSave, takeover = takeover)) {
            is ProviderResult.Success -> when (val outcome = result.value) {
                is PlaybackSaveOutcome.Saved -> lastSave = outcome.updatedAtMs
                is PlaybackSaveOutcome.TakenOver -> yieldTo(
                    SyncedPlayback(
                        deviceId = "", deviceName = outcome.deviceName, trackId = null, positionMs = 0,
                        playing = true, queue = emptyList(), queueIndex = 0, updatedAtMs = outcome.updatedAtMs,
                    ),
                    refresh = true,
                )
            }
            is ProviderResult.Failure -> Unit // offline or server down: try again on the next tick
        }
    }

    /** Checks where the user's other devices are. */
    suspend fun poll(playingHere: Boolean) {
        val remote = (provider.syncedPlayback() as? ProviderResult.Success)?.value ?: return
        if (remote.deviceId == provider.playbackDevice.id || remote.trackId == null) {
            if (remote.deviceId == provider.playbackDevice.id) _bar.value = null
            return
        }
        // A player saves every 10 s while it plays; an older "playing" state means it was closed
        // mid-song, so it is offered as "Continue from" rather than "Playing on".
        val live = remote.playing && now() - remote.updatedAtMs < LIVE_WINDOW_MS
        if (playingHere) {
            // Someone else started after this device's last save: step aside.
            if (live && remote.updatedAtMs > lastSave) yieldTo(remote, refresh = false)
            return
        }
        if (remote.updatedAtMs <= dismissedAt) return
        _bar.value = if (live) SyncBar.PlayingElsewhere(remote) else SyncBar.ContinueFrom(remote)
    }

    fun dismiss() {
        dismissedAt = _bar.value?.state?.updatedAtMs ?: dismissedAt
        _bar.value = null
    }

    /** Where to start when continuing [state] here: its position, plus the time it kept playing. */
    fun resumePositionMs(state: SyncedPlayback, durationMs: Long): Long {
        val elapsed = if (state.playing) (now() - state.updatedAtMs).coerceIn(0, LIVE_WINDOW_MS) else 0
        val pos = state.positionMs + elapsed
        // Within the last few seconds there's nothing left to continue: start the song over.
        return if (durationMs > 0 && pos >= durationMs - 3_000) 0 else pos
    }

    private companion object {
        const val LIVE_WINDOW_MS = 45_000L
    }

    private suspend fun yieldTo(remote: SyncedPlayback, refresh: Boolean) {
        pause()
        // A 409 only names the device; read the full state so "Play here" knows the song.
        val full = if (refresh) (provider.syncedPlayback() as? ProviderResult.Success)?.value ?: remote else remote
        _bar.value = SyncBar.PlayingElsewhere(full)
    }
}
