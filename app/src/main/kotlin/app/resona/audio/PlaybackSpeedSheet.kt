package app.resona.audio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.resona.R
import kotlin.math.roundToInt

private val PRESETS = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

/**
 * Playback speed control. Pitch is left natural — only the tempo changes (ExoPlayer's Sonic
 * time-stretch). Applies live via [onSpeedChange] and the caller persists it.
 */
@Composable
fun PlaybackSpeedSheet(
    initialSpeed: Float,
    onSpeedChange: (Float) -> Unit,
    onDismiss: () -> Unit,
) {
    var speed by remember { mutableFloatStateOf(initialSpeed.coerceIn(0.5f, 3f)) }

    fun set(value: Float) {
        val snapped = (value * 20).roundToInt() / 20f
        speed = snapped.coerceIn(0.5f, 3f)
        onSpeedChange(speed)
    }

    val tv = app.resona.core.designsystem.LocalResonaTv.current
    app.resona.ui.AdaptiveSheet(onDismiss) {
        Column(Modifier.fillMaxWidth()) {
            Text(
                stringResource(R.string.speed_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.speed_pitch_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(20.dp))
            Text(
                "%.2f×".format(speed),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
            )
            // A slider is fiddly with a remote: on TV the presets are the control.
            if (!tv) {
                Slider(
                    value = speed,
                    onValueChange = ::set,
                    valueRange = 0.5f..3f,
                    steps = 49,
                )
            }
            Spacer(Modifier.height(12.dp))
            androidx.compose.foundation.layout.FlowRow(
                Modifier.fillMaxWidth().padding(vertical = 6.dp, horizontal = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PRESETS.forEach { preset ->
                    app.resona.core.designsystem.ResonaPillButton(
                        if (preset == 1f) stringResource(R.string.speed_normal) else "%.2f×".format(preset),
                        null,
                        { set(preset) },
                        selected = kotlin.math.abs(speed - preset) < 0.001f,
                    )
                }
            }
        }
    }
}
