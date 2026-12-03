package app.resona.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage

/**
 * Album art, or a deterministic gradient when there is none, under a soft coloured glow. The glow is
 * what keeps a dark screen from looking flat; it is derived from [seed] so the same album always
 * looks the same, online or off.
 */
@Composable
fun ResonaArtwork(
    seed: String,
    modifier: Modifier = Modifier,
    url: String? = null,
    radius: Int = ResonaTokens.ARTWORK_RADIUS_DP,
    glow: Boolean = false,
) {
    val shape = RoundedCornerShape(radius.dp)
    val colors = gradientFor(seed)
    Box(
        modifier
            .then(if (glow) Modifier.shadow(24.dp, shape, ambientColor = colors[0], spotColor = colors[0]) else Modifier)
            .clip(shape)
            .background(Brush.linearGradient(colors)),
    ) {
        if (!url.isNullOrBlank()) {
            AsyncImage(
                model = url,
                // Decorative: the title next to it already names the item for screen readers.
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
    }
}

/** Stable per-title gradient, so artwork-less items stay recognisable between sessions. */
fun gradientFor(seed: String): List<Color> {
    // Same palette and index rule as the web player's fallback artwork (web/js/library.js).
    val palettes = ResonaTokens.ArtworkGradients
    val index = (seed.hashCode().toLong() and 0xFFFFFFFFL).mod(palettes.size.toLong()).toInt()
    return palettes[index]
}

/**
 * Screen title in the design's two-tone style: the name in full contrast, a trailing count or
 * qualifier dimmed. One Text, so it reads as a single phrase to a screen reader.
 */
@Composable
fun ResonaScreenTitle(title: String, trailing: String? = null, modifier: Modifier = Modifier) {
    Text(
        buildAnnotatedString {
            append(title)
            if (trailing != null) {
                withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant)) {
                    append(" $trailing")
                }
            }
        },
        modifier = modifier,
        style = MaterialTheme.typography.headlineLarge,
    )
}

/**
 * One track. Rows sit on the background with no card behind them; the row that is playing becomes a
 * raised pill with its own play affordance, which is how the design shows "current" without relying
 * on colour alone (a second cue — the filled play button — is present for colour-blind users).
 */
@Composable
fun ResonaTrackRow(
    title: String,
    subtitle: String?,
    modifier: Modifier = Modifier,
    artworkUrl: String? = null,
    active: Boolean = false,
    onClick: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
) {
    val shape = RoundedCornerShape(ResonaTokens.PILL_RADIUS_DP.dp)
    Row(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (active) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ResonaArtwork(seed = title, url = artworkUrl, modifier = Modifier.size(ResonaTokens.ROW_ARTWORK_DP.dp))
        Column(
            Modifier
                .weight(1f)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
        if (active) {
            Box(
                Modifier
                    .size(44.dp)
                    .shadow(16.dp, CircleShape, spotColor = ResonaTokens.Rose)
                    .clip(CircleShape)
                    .background(ResonaTokens.Rose.copy(alpha = 0.85f))
                    .clearAndSetSemantics { },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color.White)
            }
        }
        trailing?.invoke()
    }
}

/**
 * Switch colours with a visible OFF state. Material 3's default unchecked thumb is the `outline`
 * colour on a same-toned track, which on Resona's dark ground reads as an anonymous grey pill. This
 * gives the OFF state a light thumb and a clear border so it still looks like a toggle.
 */
@Composable
fun resonaSwitchColors(): SwitchColors = SwitchDefaults.colors(
    checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
    checkedTrackColor = MaterialTheme.colorScheme.primary,
    checkedBorderColor = MaterialTheme.colorScheme.primary,
    uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
    uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
    uncheckedBorderColor = MaterialTheme.colorScheme.onSurfaceVariant,
)

/** A [Switch] that stays legible when off. Use instead of the raw Material 3 switch. */
@Composable
fun ResonaSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        enabled = enabled,
        colors = resonaSwitchColors(),
    )
}

/** Circular control used across the player; [primary] is the large filled play/pause. */
@Composable
fun ResonaCircleButton(
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    content: @Composable () -> Unit,
) {
    val size = if (primary) 76.dp else 48.dp
    IconButton(
        onClick = onClick,
        modifier = modifier
            .size(size)
            .then(
                if (primary) {
                    Modifier
                        .shadow(28.dp, CircleShape, spotColor = ResonaTokens.Rose)
                        .clip(CircleShape)
                        .background(ResonaTokens.Rose.copy(alpha = 0.85f))
                } else {
                    Modifier
                },
            )
            // Named once, on the button itself, so the icon inside stays decorative.
            .semantics { this.contentDescription = contentDescription },
    ) {
        content()
    }
}
