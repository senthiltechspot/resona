package app.resona.playback

import app.resona.core.provider.PlaybackPushProvider
import app.resona.core.provider.PlaybackSaveOutcome
import app.resona.core.provider.PlaybackSyncProvider
import app.resona.core.provider.ProviderFailure
import app.resona.core.provider.ProviderResult
import app.resona.core.provider.RemotePlaybackAction
import app.resona.core.provider.SyncedPlayback
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What the sync bar above the mini player offers. */
sealed interface SyncBar {
    val state: SyncedPlayback

    /**
     * Another device is the player: "Playing on <device>" (or "Paused on" when [state] isn't
     * playing), with the song's live progress. [controllable] when that device is online on the
     * live stream, so play/pause, skip and seek can be sent to it.
     */
    data class PlayingElsewhere(override val state: SyncedPlayback, val controllable: Boolean = false) : SyncBar

    /** Another device stopped somewhere and is gone: "Continue from <device> · Continue". */
    data class ContinueFrom(override val state: SyncedPlayback) : SyncBar
}

/** How sending a remote command went. */
enum class RemoteCommandResult { Sent, Offline, Failed }

/**
 * Playback sync with the server, the app's side of the web player's `sync.js`:
 *  - starting playback here saves with takeover, so the other device pauses;
 *  - while playing, routine saves carry [lastSave]; a 409 means another device took over, so this
 *    one pauses and offers "Play here";
 *  - what the other devices do arrives pushed ([onState], [onDevices], from [PlaybackPushChannel]),
 *    or from [poll] when the live stream isn't available: another device playing shows
 *    "Playing on <device>" live, one that went away offers "Continue from <device>".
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

    /** The remote situation the user closed; a new song or play/pause there shows the bar again. */
    private var dismissed: String? = null

    /** The latest state another device saved (or this one's own). */
    private var latest: SyncedPlayback? = null

    /** Device ids with the live stream open; null when unknown (no stream, e.g. while polling). */
    private var online: Set<String>? = null

    /** Server clock minus this device's clock, from the stream's frames. */
    private var clockOffsetMs = 0L

    private var playingHere = false

    /**
     * Playback started here and the server hasn't accepted that yet (a slow or dropped connection).
     * Until it does, every save repeats the claim, and another device's routine saves don't stop
     * this one: the user pressed play here last.
     */
    private var claimPending = false

    private fun serverNow() = now() + clockOffsetMs

    /** Playback started on this device: claim it. */
    suspend fun onPlaybackStarted() {
        playingHere = true
        claimPending = true
        _bar.value = null
        save(takeover = true)
    }

    /** Routine save while playing, and once when this device pauses, seeks or changes song. */
    suspend fun save(takeover: Boolean = false) {
        // After stepping aside, only an explicit start here (takeover) may save again.
        if (!takeover && _bar.value is SyncBar.PlayingElsewhere) return
        val state = snapshot() ?: return
        playingHere = state.playing
        val claim = takeover || (claimPending && state.playing)
        when (val result = provider.savePlayback(state, since = lastSave, takeover = claim)) {
            is ProviderResult.Success -> when (val outcome = result.value) {
                is PlaybackSaveOutcome.Saved -> {
                    lastSave = maxOf(lastSave, outcome.updatedAtMs)
                    if (claim) claimPending = false
                }
                // Refused, but playback was started here while that save was on its way: the claim
                // that follows settles it.
                is PlaybackSaveOutcome.TakenOver -> if (claim || !claimPending) yieldTo(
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

    /** Reads where the user's other devices are (when the live stream isn't available). */
    suspend fun poll(playingHere: Boolean) {
        val remote = (provider.syncedPlayback() as? ProviderResult.Success)?.value ?: return
        this.playingHere = playingHere
        latest = remote
        evaluate()
    }

    /** Pushed: the user's saved playback changed (and, on every connect, what it is now). */
    fun onState(remote: SyncedPlayback?, serverTimeMs: Long, playingHere: Boolean) {
        onServerTime(serverTimeMs)
        this.playingHere = playingHere
        latest = remote
        evaluate()
    }

    /** Pushed: the devices with the stream open; null when the stream dropped. */
    fun onDevices(deviceIds: Set<String>?) {
        online = deviceIds
        evaluate()
    }

    fun onServerTime(serverTimeMs: Long) {
        if (serverTimeMs > 0) clockOffsetMs = serverTimeMs - now()
    }

    /** This device started or stopped playing; the bar follows. */
    fun onPlayingChanged(playing: Boolean) {
        playingHere = playing
        if (!playing) {
            claimPending = false
            evaluate()
        }
    }

    private fun evaluate() {
        val remote = latest
        if (remote == null || remote.trackId == null) {
            if (_bar.value !is SyncBar.PlayingElsewhere || !playingHere) _bar.value = null
            return
        }
        if (remote.deviceId == provider.playbackDevice.id) {
            lastSave = maxOf(lastSave, remote.updatedAtMs)
            _bar.value = null
            return
        }
        // On the live stream, or (an older client, or no stream here) saved lately while playing:
        // a player saves at least every 30 s; an older "playing" state means it was closed mid-song.
        val onStream = online?.contains(remote.deviceId) == true
        val active = onStream || (remote.playing && serverNow() - remote.updatedAtMs < LIVE_WINDOW_MS)
        if (playingHere) {
            // Someone else started after this device's last save: step aside.
            if (!claimPending && remote.playing && remote.updatedAtMs > lastSave && active) {
                pause()
                playingHere = false
                dismissed = null
                _bar.value = SyncBar.PlayingElsewhere(remote, controllable = onStream)
            }
            return
        }
        if (situation(remote) == dismissed) { _bar.value = null; return }
        _bar.value = if (active) SyncBar.PlayingElsewhere(remote, controllable = onStream) else SyncBar.ContinueFrom(remote)
    }

    fun dismiss() {
        dismissed = _bar.value?.state?.let(::situation) ?: dismissed
        _bar.value = null
    }

    /** Where the other device's song is now: its saved position plus the time it kept playing. */
    fun livePositionMs(state: SyncedPlayback): Long {
        val elapsed = if (state.playing) (serverNow() - state.updatedAtMs).coerceIn(0, MAX_EXTRAPOLATION_MS) else 0
        val pos = state.positionMs + elapsed
        return if (state.durationMs > 0) pos.coerceAtMost(state.durationMs) else pos
    }

    /** Where to start when continuing [state] here: its position, plus the time it kept playing. */
    fun resumePositionMs(state: SyncedPlayback, durationMs: Long): Long {
        val pos = livePositionMs(state.copy(durationMs = 0))
        // Within the last few seconds there's nothing left to continue: start the song over.
        return if (durationMs > 0 && pos >= durationMs - 3_000) 0 else pos
    }

    /**
     * Remote control of the device in the bar. Shown at once (the device's own save follows within
     * a moment and corrects anything).
     */
    suspend fun sendCommand(action: RemotePlaybackAction, positionMs: Long? = null): RemoteCommandResult {
        val push = provider as? PlaybackPushProvider ?: return RemoteCommandResult.Failed
        val target = (_bar.value as? SyncBar.PlayingElsewhere)?.state ?: return RemoteCommandResult.Failed
        val optimistic = when (action) {
            RemotePlaybackAction.Play, RemotePlaybackAction.Pause ->
                target.copy(positionMs = livePositionMs(target), playing = action == RemotePlaybackAction.Play, updatedAtMs = serverNow())
            RemotePlaybackAction.Seek -> target.copy(positionMs = positionMs ?: target.positionMs, updatedAtMs = serverNow())
            else -> null
        }
        if (optimistic != null && latest?.deviceId == target.deviceId) {
            latest = optimistic
            evaluate()
        }
        return when (val r = push.sendPlaybackCommand(target.deviceId, action, positionMs)) {
            is ProviderResult.Success -> RemoteCommandResult.Sent
            is ProviderResult.Failure -> if (r.reason == ProviderFailure.Unavailable) RemoteCommandResult.Offline else RemoteCommandResult.Failed
        }
    }

    private fun situation(s: SyncedPlayback) = "${s.deviceId}|${s.trackId}|${s.playing}"

    private companion object {
        const val LIVE_WINDOW_MS = 45_000L
        /** A playing device saves far more often than this; past it, don't guess further. */
        const val MAX_EXTRAPOLATION_MS = 10 * 60_000L
    }

    private suspend fun yieldTo(remote: SyncedPlayback, refresh: Boolean) {
        pause()
        playingHere = false
        claimPending = false
        // A 409 only names the device; read the full state so "Play here" knows the song.
        val full = if (refresh) (provider.syncedPlayback() as? ProviderResult.Success)?.value ?: remote else remote
        latest = full
        dismissed = null
        _bar.value = SyncBar.PlayingElsewhere(full, controllable = online?.contains(full.deviceId) == true)
    }
}
