package app.resona.ui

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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.resona.R
import app.resona.core.designsystem.ResonaArtwork
import app.resona.core.designsystem.ResonaPillButton
import app.resona.core.designsystem.ResonaRoundButton

/**
 * Phone Home's first card: the song to pick up again, with Resume (and Shuffle / Open album as
 * round buttons beside it so the row never wraps on a narrow screen). Same idea as the TV hero.
 */
@Composable
fun PhoneContinueCard(
    title: String,
    subtitle: String,
    artworkUrl: String?,
    onResume: () -> Unit,
    onShuffle: (() -> Unit)?,
    onOpenAlbum: (() -> Unit)?,
    modifier: Modifier = Modifier,
    live: Boolean = false,
    onDismiss: (() -> Unit)? = null,
) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.surfaceContainer),
                ),
            )
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(84.dp).clip(RoundedCornerShape(12.dp))) {
                ResonaArtwork(seed = title, modifier = Modifier.size(84.dp), url = artworkUrl)
                if (live) LiveBadge(Modifier.align(Alignment.BottomStart).padding(4.dp), compact = true)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.home_continue).uppercase(),
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.2.sp,
                )
                Spacer(Modifier.height(4.dp))
                Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle.isNotBlank()) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            ResonaPillButton(stringResource(R.string.home_resume), Icons.Filled.PlayArrow, onResume, Modifier.weight(1f), primary = true)
            onShuffle?.let { ResonaRoundButton(Icons.Filled.Shuffle, stringResource(R.string.home_shuffle_all), it, size = 36.dp) }
            onDismiss?.let { ResonaRoundButton(Icons.Filled.Close, stringResource(R.string.sync_dismiss), it, size = 36.dp) }
            onOpenAlbum?.let { ResonaRoundButton(Icons.Outlined.Album, stringResource(R.string.home_open_album), it, size = 36.dp) }
        }
    }
}
