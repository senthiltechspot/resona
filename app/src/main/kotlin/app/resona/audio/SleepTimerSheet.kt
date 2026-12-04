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
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
@Composable
fun SleepTimerSheet(onDismiss: () -> Unit) {
    val timer = ResonaPlaybackService.sleepTimer
    val state by (timer?.state ?: remember { MutableStateFlow<SleepTimerState>(SleepTimerState.Idle) })
        .collectAsState()

    app.resona.ui.AdaptiveSheet(onDismiss) {
        Column(Modifier.fillMaxWidth()) {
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
                    app.resona.core.designsystem.ResonaPillButton(stringResource(R.string.sleep_timer_stop), Icons.Default.Close, { timer?.cancel() })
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
        // Wraps rather than running off the panel's edge on a narrow screen or a TV panel.
        androidx.compose.foundation.layout.FlowRow(
            Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            QUICK_MINUTES.forEach { minutes ->
                app.resona.core.designsystem.ResonaPillButton(stringResource(R.string.sleep_timer_minutes, minutes), null, { onPick(minutes) }, enabled = enabled)
            }
        }
        Spacer(Modifier.height(12.dp))
        app.resona.core.designsystem.ResonaPillButton(
            stringResource(R.string.sleep_timer_end_of_track), Icons.Default.Bedtime, onEndOfTrack,
            modifier = Modifier.padding(start = 4.dp), enabled = enabled,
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
    app.resona.core.designsystem.ResonaPillButton(stringResource(R.string.sleep_timer_stop), Icons.Default.Close, onStop)
}

@Composable
private fun StepButton(icon: androidx.compose.ui.graphics.vector.ImageVector, cd: String, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp),
        contentAlignment = Alignment.Center,
    ) {
        app.resona.core.designsystem.ResonaRoundButton(icon, cd, onClick, size = 44.dp)
    }
}
