package app.resona.playback

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.resona.R
import app.resona.core.designsystem.ResonaArtwork
import app.resona.core.provider.RemotePlaybackAction
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The phone's bottom player while another device is the one playing. It takes the mini player's
 * place, looks the same and says where the music is: pause it there, or bring it here. A tap opens
 * the rest (skip, seek, hide).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemoteMiniPlayer(bar: SyncBar.PlayingElsewhere, session: PlaybackSyncSession, artworkUrl: String?, onPlayHere: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state = bar.state
    val device = state.deviceName?.takeIf { it.isNotBlank() } ?: stringResource(R.string.sync_other_device)
    val where = stringResource(if (state.playing) R.string.sync_playing_on else R.string.sync_paused_on, device)
    val title = state.title?.takeIf { it.isNotBlank() } ?: where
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
    LaunchedEffect(state) {
        while (state.playing) {
            delay(500)
            tick++
        }
    }
    val position = remember(tick, state) { session.livePositionMs(state) }
    val fraction = if (state.durationMs > 0) (position.toFloat() / state.durationMs).coerceIn(0f, 1f) else 0f
    var expanded by rememberSaveable { mutableStateOf(false) }

    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
            .shadow(12.dp, shape, ambientColor = Color.Black, spotColor = Color.Black)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClickLabel = stringResource(R.string.sync_controls)) { expanded = true },
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            ResonaArtwork(seed = title, modifier = Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)), url = artworkUrl)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyLarge)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Devices, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(where, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
            }
            if (bar.controllable) IconButton(onClick = { send(if (state.playing) RemotePlaybackAction.Pause else RemotePlaybackAction.Play) }) {
                Icon(
                    if (state.playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = stringResource(if (state.playing) R.string.action_pause else R.string.action_play),
                    modifier = Modifier.size(30.dp),
                )
            }
            FilledTonalButton(onClick = onPlayHere, contentPadding = ButtonDefaults.TextButtonContentPadding) {
                Text(stringResource(R.string.sync_play_here), maxLines = 1, fontWeight = FontWeight.SemiBold)
            }
        }
        Box(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 6.dp).height(3.dp)
                .clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.12f)),
        ) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(MaterialTheme.colorScheme.primary))
        }
    }

    if (expanded) ModalBottomSheet(onDismissRequest = { expanded = false }) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 24.dp, end = 24.dp, bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                ResonaArtwork(seed = title, modifier = Modifier.size(72.dp).clip(RoundedCornerShape(12.dp)), url = artworkUrl)
                Column(Modifier.weight(1f).padding(start = 16.dp)) {
                    Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    state.artist?.let {
                        Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(where, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
            }
            if (state.durationMs > 0) {
                var dragging by remember { mutableStateOf<Float?>(null) }
                val seekLabel = stringResource(R.string.sync_seek_on, device)
                Spacer(Modifier.height(16.dp))
                Slider(
                    value = dragging ?: fraction,
                    onValueChange = { dragging = it },
                    onValueChangeFinished = {
                        dragging?.let { send(RemotePlaybackAction.Seek, (it * state.durationMs).toLong()) }
                        dragging = null
                    },
                    enabled = bar.controllable,
                    modifier = Modifier.semantics { contentDescription = seekLabel },
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    listOf(dragging?.let { (it * state.durationMs).toLong() } ?: position, state.durationMs).forEach {
                        Text(formatClock(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (bar.controllable) {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { send(RemotePlaybackAction.Previous) }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Default.SkipPrevious, contentDescription = stringResource(R.string.action_previous), modifier = Modifier.size(32.dp))
                    }
                    FilledIconButton(
                        onClick = { send(if (state.playing) RemotePlaybackAction.Pause else RemotePlaybackAction.Play) },
                        modifier = Modifier.size(64.dp),
                    ) {
                        Icon(
                            if (state.playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = stringResource(if (state.playing) R.string.action_pause else R.string.action_play),
                            modifier = Modifier.size(36.dp),
                        )
                    }
                    IconButton(onClick = { send(RemotePlaybackAction.Next) }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Default.SkipNext, contentDescription = stringResource(R.string.action_next), modifier = Modifier.size(32.dp))
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            Button(onClick = { expanded = false; onPlayHere() }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                Icon(Icons.Default.Smartphone, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.sync_play_here), fontWeight = FontWeight.SemiBold)
            }
            TextButton(onClick = { expanded = false; session.dismiss() }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.sync_hide))
            }
        }
    }
}
