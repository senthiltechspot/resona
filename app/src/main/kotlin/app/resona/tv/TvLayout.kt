package app.resona.tv

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.shadow
import app.resona.core.designsystem.ResonaArtwork

/*
 * TV layout system (Android TV / Google TV).
 *
 * A TV is a fixed 16:9 landscape canvas (960x540dp at 1080p) seen from a sofa and driven by a
 * D-pad, so the phone's one tall scrolling column does not translate. The rules every TV screen
 * follows:
 *  - Overscan-safe margins ([TvSafeArea]); nothing interactive in the outer 5%.
 *  - Width is plentiful and height is scarce: split screens into a fixed left pane (what this is,
 *    the primary actions) and a right pane that holds the one thing that scrolls ([TvTwoPane]).
 *  - Browsing is horizontal shelves of large artwork ([TvShelf] + [TvCard]), not dense rows.
 *  - Focus is the cursor: the focused card scales up and gets a bright frame, and every screen
 *    puts initial focus on its primary action.
 */

/** Overscan-safe margin recommended for TV layouts (5% of a 960x540dp screen). */
internal val TvSafeArea = PaddingValues(horizontal = 56.dp, vertical = 32.dp)

/** Fixed left pane (identity + actions) beside a right pane that owns all scrolling. */
@Composable
internal fun TvTwoPane(
    modifier: Modifier = Modifier,
    leftWidth: Dp = 300.dp,
    left: @Composable ColumnScope.() -> Unit,
    right: @Composable BoxScope.() -> Unit,
) {
    Row(modifier.fillMaxSize()) {
        Column(
            // A small start inset leaves room for a focused button's lift, which the page would clip.
            Modifier.width(leftWidth).fillMaxHeight().padding(start = 10.dp, top = 8.dp, end = 30.dp),
            // Top-aligned: pages read from the top like the rest of the TV, and the pane does not
            // jump around as its content (filters, selection actions) changes height.
            verticalArrangement = Arrangement.Top,
            content = left,
        )
        Box(Modifier.weight(1f).fillMaxHeight(), content = right)
    }
}

/** A titled horizontal shelf of cards. */
@Composable
internal fun TvShelf(
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                title,
                Modifier.weight(1f),
                style = MaterialTheme.typography.titleLarge,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
            )
            trailing?.invoke()
        }
        Spacer(Modifier.height(10.dp))
        // Vertical padding leaves room for the focused card to scale without being clipped.
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
            content = content,
        )
    }
}

/** Scale + bright frame on focus: the D-pad cursor for artwork. */
@Composable
internal fun Modifier.tvFocusFrame(focused: Boolean, shape: androidx.compose.ui.graphics.Shape): Modifier {
    val scale by animateFloatAsState(if (focused) 1.08f else 1f, label = "tv-focus-scale")
    return this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .then(if (focused) Modifier.shadow(16.dp, shape) else Modifier)
        .border(4.dp, if (focused) Color.White else Color.Transparent, shape)
}

/** Artwork card for shelves and grids: square (or round, for artists) cover over 1–2 text lines. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TvCard(
    title: String,
    subtitle: String?,
    artworkUrl: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = 148.dp,
    circle: Boolean = false,
    current: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    overlay: (@Composable BoxScope.() -> Unit)? = null,
    /** This card's album/artist/track is what's playing: badge on the art, accent title. */
    live: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = if (circle) CircleShape else RoundedCornerShape(10.dp)
    Column(
        modifier
            .width(width)
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
                onLongClick = onLongClick,
            ),
        horizontalAlignment = if (circle) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        Box(Modifier.size(width).tvFocusFrame(focused, shape).clip(shape)) {
            ResonaArtwork(seed = title, modifier = Modifier.fillMaxSize(), url = artworkUrl)
            overlay?.invoke(this)
            if (live) app.resona.ui.LiveBadge(
                Modifier.align(if (circle) Alignment.BottomCenter else Alignment.TopStart).padding(8.dp),
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            title,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.SemiBold,
            color = when {
                current || live -> MaterialTheme.colorScheme.primary
                focused -> MaterialTheme.colorScheme.onSurface
                else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        subtitle?.takeIf { it.isNotBlank() }?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Large page title used at the top of a TV pane. */
@Composable
internal fun TvTitle(title: String, subtitle: String? = null) {
    Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
    subtitle?.takeIf { it.isNotBlank() }?.let {
        Spacer(Modifier.height(4.dp))
        Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * Where Down from the TV tab bar lands on the current page. A page marks its natural first control
 * with [tvPageEntry] (Home: Resume); pages that don't fall back to the page's focus restorer.
 */
@androidx.compose.runtime.Stable
internal class TvPageEntry {
    val requester = androidx.compose.ui.focus.FocusRequester()
    var attached by androidx.compose.runtime.mutableIntStateOf(0)
}

internal val LocalTvPageEntry = androidx.compose.runtime.staticCompositionLocalOf<TvPageEntry?> { null }

/** Marks this control as the page's entry point for Down from the tab bar (TV only; no-op elsewhere). */
@Composable
internal fun Modifier.tvPageEntry(): Modifier {
    val entry = LocalTvPageEntry.current ?: return this
    androidx.compose.runtime.DisposableEffect(entry) {
        entry.attached++
        onDispose { entry.attached-- }
    }
    return this.focusRequester(entry.requester)
}
