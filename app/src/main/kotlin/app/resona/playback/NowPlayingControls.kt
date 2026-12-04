package app.resona.playback

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.outlined.OndemandVideo
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import app.resona.R
import app.resona.core.designsystem.LocalResonaTv
import app.resona.core.designsystem.ResonaRoundButton
import app.resona.core.designsystem.ResonaSegmentedControl

/** The three ways to look at what's playing. */
enum class NowPlayingView { Song, Video, Lyrics }

/**
 * Song · Video · Lyrics. Video is dimmed (and skipped by the D-pad) when the item has no picture,
 * so the control keeps the same shape for every track.
 */
@Composable
fun NowPlayingViewSwitch(
    view: NowPlayingView,
    hasVideo: Boolean,
    onSelect: (NowPlayingView) -> Unit,
    modifier: Modifier = Modifier,
    fillWidth: Boolean = true,
) {
    ResonaSegmentedControl(
        options = listOf(
            Icons.Filled.MusicNote to stringResource(R.string.np_view_song),
            Icons.Outlined.OndemandVideo to stringResource(R.string.np_view_video),
            Icons.Outlined.Subtitles to stringResource(R.string.np_view_lyrics),
        ),
        selected = view.ordinal,
        onSelect = { onSelect(NowPlayingView.entries[it]) },
        enabled = { it != NowPlayingView.Video.ordinal || hasVideo },
        fillWidth = fillWidth,
        modifier = modifier,
    )
}

/**
 * Shuffle · previous · play/pause · next · repeat, spread across the full width under the timeline.
 * Play/pause is the big button (it takes focus on open on TV).
 */
@Composable
fun NowPlayingTransport(
    controller: MediaController,
    isPlaying: Boolean,
    buffering: Boolean,
    modifier: Modifier = Modifier,
    playFocus: FocusRequester? = null,
    compact: Boolean = false,
) {
    val tv = LocalResonaTv.current
    val side: Dp = when {
        compact -> 44.dp
        tv -> 56.dp
        else -> 52.dp
    }
    val play: Dp = when {
        compact -> 60.dp
        tv -> 76.dp
        else -> 72.dp
    }
    var shuffleOn by remember(controller) { mutableStateOf(controller.shuffleModeEnabled) }
    var repeatMode by remember(controller) { mutableStateOf(controller.repeatMode) }
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ResonaRoundButton(
            Icons.Filled.Shuffle,
            stringResource(if (shuffleOn) R.string.action_shuffle_on else R.string.action_shuffle_off),
            onClick = {
                shuffleOn = !shuffleOn
                controller.shuffleModeEnabled = shuffleOn
            },
            size = side,
            active = shuffleOn,
        )
        ResonaRoundButton(
            Icons.Filled.SkipPrevious,
            stringResource(R.string.action_previous),
            onClick = { controller.seekToPreviousMediaItem() },
            size = side,
        )
        Box(contentAlignment = Alignment.Center) {
            ResonaRoundButton(
                if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                stringResource(if (isPlaying) R.string.action_pause else R.string.action_play),
                onClick = { if (controller.isPlaying) controller.pause() else controller.play() },
                modifier = playFocus?.let { Modifier.focusRequester(it) } ?: Modifier,
                size = play,
                emphasis = true,
            )
            // Buffering shows as a ring around the button, never as a pause icon.
            if (buffering && !isPlaying) {
                CircularProgressIndicator(
                    Modifier.size(play + 8.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        ResonaRoundButton(
            Icons.Filled.SkipNext,
            stringResource(R.string.action_next),
            onClick = { controller.seekToNextMediaItem() },
            size = side,
        )
        ResonaRoundButton(
            if (repeatMode == Player.REPEAT_MODE_ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
            stringResource(
                when (repeatMode) {
                    Player.REPEAT_MODE_OFF -> R.string.action_repeat_off
                    Player.REPEAT_MODE_ALL -> R.string.action_repeat_all
                    else -> R.string.action_repeat_one
                },
            ),
            onClick = {
                // Off -> All -> One -> Off, the order listeners expect from one repeat control.
                repeatMode = when (repeatMode) {
                    Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                    Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                    else -> Player.REPEAT_MODE_OFF
                }
                controller.repeatMode = repeatMode
            },
            size = side,
            active = repeatMode != Player.REPEAT_MODE_OFF,
        )
    }
}

/** One labelled action under the transport (Liked, Add to list, Up next, Sleep…). */
@Composable
fun NowPlayingAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    showLabel: Boolean = true,
    size: Dp = if (LocalResonaTv.current) 52.dp else 44.dp,
) {
    ResonaRoundButton(
        icon,
        contentDescription = label,
        onClick = onClick,
        modifier = modifier,
        size = size,
        active = active,
        label = if (showLabel) label else null,
    )
}

/** Up next icon, shared so phone and TV use the same glyph. */
val UpNextIcon = Icons.AutoMirrored.Filled.QueueMusic
