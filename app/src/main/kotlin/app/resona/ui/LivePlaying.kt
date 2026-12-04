package app.resona.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.resona.LocalRowPlayback
import app.resona.R

/**
 * What is playing, as album/artist identity, so cards (not just song rows) can show a live state.
 * Mirrors the web player's "Playing / Paused" badge on album, artist and video cards.
 */
data class LiveIdentity(
    val albumId: String? = null,
    val albumTitle: String? = null,
    val artistName: String? = null,
)

/** True when the current track belongs to this album (by id, or title + artist when ids differ). */
@Composable
fun isLiveAlbum(albumId: String, title: String, artistName: String?): Boolean {
    val pb = LocalRowPlayback.current
    if (pb.currentMediaId == null) return false
    val live = pb.live
    return (live.albumId != null && live.albumId == albumId) ||
        (live.albumTitle != null && live.albumTitle == title && (artistName == null || live.artistName == artistName))
}

/** True when the current track is by this artist. */
@Composable
fun isLiveArtist(name: String): Boolean {
    val pb = LocalRowPlayback.current
    return pb.currentMediaId != null && pb.live.artistName != null && pb.live.artistName == name
}

/** True when this exact track is current. */
@Composable
fun isLiveTrack(mediaId: String): Boolean = LocalRowPlayback.current.currentMediaId == mediaId

/** A small "▮▮▮ Playing" pill to lay over artwork; the bars move only while playing. */
@Composable
fun LiveBadge(modifier: Modifier = Modifier, compact: Boolean = false) {
    val playing = LocalRowPlayback.current.isPlaying
    val label = stringResource(if (playing) R.string.live_playing else R.string.live_paused)
    Row(
        modifier.background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(50))
            .padding(horizontal = if (compact) 6.dp else 9.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EqualizerBars(playing, MaterialTheme.colorScheme.primary)
        if (!compact) Text(label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun EqualizerBars(playing: Boolean, color: Color) {
    val transition = rememberInfiniteTransition(label = "eq")
    val phases = (0 until 3).map { i ->
        transition.animateFloat(
            initialValue = 0.25f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(450 + i * 120), RepeatMode.Reverse),
            label = "bar$i",
        )
    }
    val heights = phases.map { val v by it; if (playing) v else 0.3f }
    Canvas(Modifier.size(width = 13.dp, height = 10.dp)) {
        val barW = 3.dp.toPx()
        val gap = (size.width - barW * 3) / 2
        heights.forEachIndexed { i, h ->
            val barH = size.height * h
            drawRoundRect(
                color = color,
                topLeft = Offset(i * (barW + gap), size.height - barH),
                size = Size(barW, barH),
                cornerRadius = CornerRadius(1.dp.toPx()),
            )
        }
    }
}
