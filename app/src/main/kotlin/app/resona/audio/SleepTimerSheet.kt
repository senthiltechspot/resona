package app.resona.audio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import android.os.SystemClock
import app.resona.R
import app.resona.core.player.ResonaPlaybackService
import app.resona.core.player.audio.SleepTimerState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow

private val QUICK_MINUTES = listOf(15, 30, 45, 60)

/** Sleep timer: quick presets, an "end of track" option, and a live countdown once armed. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SleepTimerSheet(onDismiss: () -> Unit) {
    val timer = ResonaPlaybackService.sleepTimer
    val state by (timer?.state ?: remember { MutableStateFlow<SleepTimerState>(SleepTimerState.Idle) })
        .collectAsState()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 32.dp)) {
            Text(
                stringResource(R.string.sleep_timer_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(16.dp))

            when (val current = state) {
                is SleepTimerState.Running -> RunningBody(
                    endRealtimeMs = current.endRealtimeMs,
                    onExtend = { timer?.extend(it) },
                    onStop = { timer?.cancel() },
                )

                SleepTimerState.EndOfTrack -> Column {
                    Text(
                        stringResource(R.string.sleep_timer_end_of_track_armed),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(onClick = { timer?.cancel() }) {
                        Text(stringResource(R.string.sleep_timer_stop))
                    }
                }

                SleepTimerState.Idle -> IdleBody(
                    enabled = timer != null,
                    onPick = { timer?.start(it) },
                    onEndOfTrack = { timer?.startEndOfTrack() },
                )
            }

            if (timer == null) {
                Spacer(Modifier.height(12.dp))
                Text(
                    stringResource(R.string.sleep_timer_needs_playback),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun IdleBody(enabled: Boolean, onPick: (Int) -> Unit, onEndOfTrack: () -> Unit) {
    Column {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QUICK_MINUTES.forEach { minutes ->
                FilterChip(
                    selected = false,
                    enabled = enabled,
                    onClick = { onPick(minutes) },
                    label = { Text(stringResource(R.string.sleep_timer_minutes, minutes)) },
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        FilterChip(
            selected = false,
            enabled = enabled,
            onClick = onEndOfTrack,
            label = { Text(stringResource(R.string.sleep_timer_end_of_track)) },
        )
    }
}

@Composable
private fun RunningBody(endRealtimeMs: Long, onExtend: (Int) -> Unit, onStop: () -> Unit) {
    var remaining by remember { mutableLongStateOf((endRealtimeMs - SystemClock.elapsedRealtime()).coerceAtLeast(0)) }
    LaunchedEffect(endRealtimeMs) {
        while (true) {
            remaining = (endRealtimeMs - SystemClock.elapsedRealtime()).coerceAtLeast(0)
            if (remaining <= 0) break
            delay(1000)
        }
    }
    val minutes = remaining / 60000
    val seconds = (remaining / 1000) % 60

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        StepButton(Icons.Default.Remove, stringResource(R.string.sleep_timer_less)) { onExtend(-5) }
        Text(
            "%d:%02d".format(minutes, seconds),
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.Bold,
        )
        StepButton(Icons.Default.Add, stringResource(R.string.sleep_timer_more)) { onExtend(5) }
    }
    Spacer(Modifier.height(16.dp))
    TextButton(onClick = onStop) { Text(stringResource(R.string.sleep_timer_stop)) }
}

@Composable
private fun StepButton(icon: androidx.compose.ui.graphics.vector.ImageVector, cd: String, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp),
        contentAlignment = Alignment.Center,
    ) {
        IconButton(onClick = onClick) { Icon(icon, contentDescription = cd) }
    }
}
