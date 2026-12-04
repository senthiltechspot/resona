package app.resona.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.resona.R
import app.resona.core.designsystem.ResonaArtwork
import app.resona.core.designsystem.ResonaPillButton

/**
 * The top of TV Home: the song to pick up again, large, with Resume / Shuffle / Open album. Resume
 * is the first focusable on the page, so OK on arrival plays straight away.
 */
@Composable
internal fun TvContinueHero(
    title: String,
    subtitle: String,
    artworkUrl: String?,
    onResume: () -> Unit,
    onShuffle: (() -> Unit)?,
    onOpenAlbum: (() -> Unit)?,
    modifier: Modifier = Modifier,
    live: Boolean = false,
    resumeFocus: FocusRequester? = null,
) {
    val shape = RoundedCornerShape(24.dp)
    Row(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                Brush.horizontalGradient(
                    listOf(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.surfaceContainer),
                ),
            )
            .padding(24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(172.dp).clip(RoundedCornerShape(16.dp))) {
            ResonaArtwork(seed = title, modifier = Modifier.size(172.dp), url = artworkUrl)
            if (live) app.resona.ui.LiveBadge(Modifier.align(Alignment.TopStart).padding(10.dp))
        }
        Spacer(Modifier.width(32.dp))
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.home_continue).uppercase(),
                color = MaterialTheme.colorScheme.primary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.4.sp,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                title,
                fontSize = 38.sp,
                lineHeight = 44.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    subtitle,
                    fontSize = 20.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                ResonaPillButton(
                    stringResource(R.string.home_resume),
                    Icons.Filled.PlayArrow,
                    onResume,
                    modifier = (resumeFocus?.let { Modifier.focusRequester(it) } ?: Modifier).tvPageEntry(),
                    primary = true,
                )
                onShuffle?.let { ResonaPillButton(stringResource(R.string.home_shuffle_all), Icons.Filled.Shuffle, it) }
                onOpenAlbum?.let { ResonaPillButton(stringResource(R.string.home_open_album), Icons.Outlined.Album, it) }
            }
        }
    }
}

/** Whether TV Home has already put focus on Resume in this process (only on the first arrival). */
internal object TvStartFocus {
    var done = false
}
