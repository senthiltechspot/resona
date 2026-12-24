package app.resona.update

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.resona.R

/** What an [UpdateState] says to the user, in one line. */
@Composable
fun updateStatusText(state: UpdateState): String? = when (state) {
    UpdateState.Idle -> null
    UpdateState.Checking -> stringResource(R.string.update_checking)
    UpdateState.UpToDate -> stringResource(R.string.update_none)
    is UpdateState.Available -> stringResource(R.string.update_available, state.release.version)
    is UpdateState.Downloading -> stringResource(R.string.update_downloading, state.release.version, (state.fraction * 100).toInt())
    is UpdateState.Ready -> stringResource(R.string.update_ready_version, state.release.version)
    is UpdateState.Installing -> stringResource(R.string.update_installing, state.release.version)
    is UpdateState.Failed -> stringResource(
        when (state.problem) {
            UpdateProblem.NoConnection -> R.string.update_failed_connection
            UpdateProblem.BadFile -> R.string.update_failed_file
            UpdateProblem.OtherSignature -> R.string.update_failed_signature
            UpdateProblem.InstallFailed -> R.string.update_failed_install
        },
    )
}

/** "Version … is available · Update", at the top so it never covers the player or the tabs. */
@Composable
fun UpdateBanner(updater: AppUpdater, dismissedVersion: String?, modifier: Modifier = Modifier) {
    val state by updater.state.collectAsState()
    var hidden by remember { mutableStateOf(dismissedVersion) }
    val release = when (val s = state) {
        is UpdateState.Available -> s.release
        is UpdateState.Downloading -> s.release
        is UpdateState.Ready -> s.release
        else -> null
    }
    AnimatedVisibility(
        visible = release != null && release.version != hidden,
        modifier = modifier,
        enter = slideInVertically { -it },
        exit = slideOutVertically { -it },
    ) {
        Surface(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurface,
            tonalElevation = 6.dp,
            shadowElevation = 6.dp,
        ) {
            Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Default.SystemUpdate, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
                    Text(updateStatusText(state).orEmpty(), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                }
                when (val s = state) {
                    is UpdateState.Downloading ->
                        LinearProgressIndicator(progress = { s.fraction }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp, end = 8.dp, bottom = 8.dp))
                    is UpdateState.Available, is UpdateState.Ready ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { release?.let { hidden = it.version; updater.dismiss(it) } }) { Text(stringResource(R.string.update_later)) }
                            Button(onClick = {
                                release?.let { if (s is UpdateState.Ready) updater.install(it) else updater.update(it) }
                            }) { Text(stringResource(if (s is UpdateState.Ready) R.string.update_install else R.string.update_now)) }
                        }
                    else -> Unit
                }
            }
        }
    }
}
