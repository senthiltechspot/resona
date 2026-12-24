package app.resona.playback

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.media3.common.Player
import app.resona.R
import app.resona.core.provider.PlaybackEvent
import app.resona.core.provider.PlaybackPushProvider
import app.resona.core.provider.RemotePlaybackAction
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Routine save while playing; others extrapolate in between, and every play/pause/seek/song change saves at once. */
private const val SAVE_EVERY_MS = 30_000L

/**
 * Runs playback sync for [session]: saves where this device is, and keeps the live stream open
 * while the app is in the foreground or playing (no connection, and no wake-ups, otherwise).
 * Commands from the user's other devices drive [player].
 */
@Composable
fun LivePlaybackSync(session: PlaybackSyncSession?, provider: Any?, player: Player?, isPlaying: Boolean) {
    if (session == null || player == null) return
    val scope = rememberCoroutineScope()
    // Still playing while it waits for data: on a slow connection the buffering pauses must not
    // look like stopping and starting again, or two devices keep taking over from each other.
    val isPlaying = rememberWantsToPlay(player, isPlaying)
    val playing by rememberUpdatedState(isPlaying)

    // Saving: claim on start, routine saves while playing, one save when this device stops.
    var wasPlaying by remember(session) { mutableStateOf(false) }
    LaunchedEffect(session, isPlaying) {
        session.onPlayingChanged(isPlaying)
        if (isPlaying) {
            wasPlaying = true
            session.onPlaybackStarted()
            while (true) {
                delay(SAVE_EVERY_MS)
                session.save()
            }
        } else if (wasPlaying) {
            wasPlaying = false
            session.save()
        }
    }
    // A new song or a seek here is saved at once, so other devices stay in step.
    DisposableEffect(session, player) {
        val listener = object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                if (player.isPlaying) scope.launch { session.save() }
            }
            override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK) scope.launch { session.save() }
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    // The live stream: only while the app is visible or playing.
    val push = provider as? PlaybackPushProvider
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val active = lifecycle.isAtLeast(Lifecycle.State.STARTED) || isPlaying
    val channel = remember(session, push, player) {
        push?.let {
            PlaybackPushChannel(
                provider = it,
                session = session,
                playingHere = { playing },
                onCommand = { command -> apply(command, player) },
            )
        }
    }
    LaunchedEffect(channel, session, active) {
        if (!active) return@LaunchedEffect
        if (channel != null) {
            channel.run()
        } else {
            // A sync provider without a live stream: read the state now and then.
            delay(1_500)
            while (true) {
                runCatching { session.poll(playing) }
                delay(if (playing) 8_000 else 20_000)
            }
        }
    }
}

/** Playing, or about to go on as soon as enough has loaded. */
fun Player.wantsToPlay(): Boolean = playWhenReady && playbackState != Player.STATE_ENDED && playbackState != Player.STATE_IDLE &&
    playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE

@Composable
private fun rememberWantsToPlay(player: Player, isPlaying: Boolean): Boolean {
    var wants by remember(player) { mutableStateOf(isPlaying) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onEvents(p: Player, events: Player.Events) {
                // Buffering before the first note isn't playing yet; buffering after it still is.
                wants = p.isPlaying || (wants && p.wantsToPlay())
            }
        }
        wants = player.isPlaying
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    return wants
}

private fun apply(command: PlaybackEvent.Command, player: Player) {
    if (player.mediaItemCount == 0) return
    when (command.action) {
        RemotePlaybackAction.Play -> player.play()
        RemotePlaybackAction.Pause -> player.pause()
        RemotePlaybackAction.Next -> player.seekToNext()
        RemotePlaybackAction.Previous -> player.seekToPrevious()
        RemotePlaybackAction.Seek -> command.positionMs?.let { player.seekTo(it) }
    }
}

/**
 * Above the mini player: "Playing on <device>" (or "Paused on") with the song, its live progress
 * and remote controls when that device is online; "Continue from <device>" when it went away.
 */
@Composable
fun RemotePlaybackBar(
    bar: SyncBar,
    session: PlaybackSyncSession,
    onPlayHere: () -> Unit,
    isTv: Boolean,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state = bar.state
    val device = state.deviceName?.takeIf { it.isNotBlank() } ?: stringResource(R.string.sync_other_device)
    val live = bar is SyncBar.PlayingElsewhere
    val controllable = (bar as? SyncBar.PlayingElsewhere)?.controllable == true
    val offline = stringResource(R.string.sync_device_offline, device)
    val failed = stringResource(R.string.sync_remote_failed, device)
    fun send(action: RemotePlaybackAction, positionMs: Long? = null) = scope.launch {
        when (session.sendCommand(action, positionMs)) {
            RemoteCommandResult.Sent -> Unit
            RemoteCommandResult.Offline -> Toast.makeText(context, offline, Toast.LENGTH_SHORT).show()
            RemoteCommandResult.Failed -> Toast.makeText(context, failed, Toast.LENGTH_SHORT).show()
        }
    }

    // The position moves on its own while the other device plays.
    var tick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(state, live) {
        while (live && state.playing) {
            delay(500)
            tick++
        }
    }
    val position = remember(tick, state) { session.livePositionMs(state) }
    val duration = state.durationMs
    val song = listOfNotNull(state.title, state.artist).joinToString(" · ")
    val time = formatClock(position) + if (duration > 0) " / " + formatClock(duration) else ""

    Column(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp).clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Devices, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
            Column(Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 6.dp)) {
                Text(
                    stringResource(
                        when {
                            !live -> R.string.sync_continue_from
                            state.playing -> R.string.sync_playing_on
                            else -> R.string.sync_paused_on
                        },
                        device,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (song.isEmpty()) time else "$song · $time",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (controllable) {
                IconButton(onClick = { send(RemotePlaybackAction.Previous) }) {
                    Icon(Icons.Default.SkipPrevious, contentDescription = stringResource(R.string.action_previous), modifier = Modifier.size(20.dp))
                }
                IconButton(onClick = { send(if (state.playing) RemotePlaybackAction.Pause else RemotePlaybackAction.Play) }) {
                    Icon(
                        if (state.playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = stringResource(if (state.playing) R.string.action_pause else R.string.action_play),
                    )
                }
                IconButton(onClick = { send(RemotePlaybackAction.Next) }) {
                    Icon(Icons.Default.SkipNext, contentDescription = stringResource(R.string.action_next), modifier = Modifier.size(20.dp))
                }
            }
            TextButton(onClick = onPlayHere) {
                Text(stringResource(if (live) R.string.sync_play_here else R.string.sync_continue), fontWeight = FontWeight.Bold)
            }
            IconButton(onClick = { session.dismiss() }) {
                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.sync_dismiss), modifier = Modifier.size(18.dp))
            }
        }
        if (live && duration > 0) {
            val fraction = (position.toFloat() / duration).coerceIn(0f, 1f)
            val seekLabel = stringResource(R.string.sync_seek_on, device)
            // Tap to seek on touch screens; on TV the remote's buttons above are enough.
            val seekable = controllable && !isTv
            Box(
                Modifier.fillMaxWidth().height(if (seekable) 14.dp else 3.dp)
                    .then(
                        if (seekable) {
                            Modifier.semantics { contentDescription = seekLabel }.pointerInput(state.deviceId, duration) {
                                detectTapGestures { offset ->
                                    send(RemotePlaybackAction.Seek, (offset.x / size.width * duration).toLong().coerceIn(0, duration))
                                }
                            }
                        } else {
                            Modifier
                        },
                    ),
                contentAlignment = Alignment.BottomCenter,
            ) {
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier.fillMaxWidth().height(3.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.15f),
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                )
            }
        }
    }
}

internal fun formatClock(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
