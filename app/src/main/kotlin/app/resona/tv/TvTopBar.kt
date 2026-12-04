package app.resona.tv

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PowerSettingsNew
import app.resona.core.designsystem.ResonaPillButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.resona.R

/** One top-level destination shown in the TV tab bar. */
internal class TvTab(val label: String, val icon: ImageVector)

/**
 * TV navigation: brand on the left, the tabs centred in one pill, and [trailing] (the Now Playing
 * pill) on the right. Replaces the old left rail, whose items sat level with page content so Left
 * landed on whatever was beside the focused card (and Exit was one press from Settings).
 *
 * Remote rules: entering the tab group from below always lands on the current tab; Down from any
 * tab goes into the page ([contentFocus]); a tab opens on OK, so moving along the bar never reloads
 * pages underneath.
 */
@Composable
internal fun TvTopBar(
    tabs: List<TvTab>,
    selected: Int,
    onSelect: (Int) -> Unit,
    tabFocus: List<FocusRequester>,
    contentFocus: FocusRequester,
    modifier: Modifier = Modifier,
    trailing: @Composable () -> Unit = {},
) {
    Row(modifier.fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
        // A 960dp-wide TV has no room for brand text, centred tabs and the Now Playing pill at once,
        // so the mark stands alone and the tabs start beside it (as on the Google TV home screen).
        Icon(
            painterResource(R.drawable.ic_resona_mark),
            contentDescription = stringResource(R.string.app_name),
            tint = Color.Unspecified,
            modifier = Modifier.size(34.dp),
        )
        Spacer(Modifier.width(20.dp))
        val groupHadFocus = remember { mutableStateOf(false) }
        Row(
            Modifier
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.06f))
                .padding(5.dp)
                // Arriving from the page always lands on the current tab, whichever tab sits above
                // the item that had focus. (focusProperties.onEnter is skipped when 2D search
                // flattens the group, so redirect on the first focus inside it instead.)
                .onFocusChanged { state ->
                    if (state.hasFocus && !groupHadFocus.value) {
                        groupHadFocus.value = true
                        runCatching { tabFocus[selected].requestFocus() }
                    } else if (!state.hasFocus) {
                        groupHadFocus.value = false
                    }
                }
                .focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            tabs.forEachIndexed { index, tab ->
                TvTabItem(
                    tab = tab,
                    selected = index == selected,
                    onClick = { onSelect(index) },
                    modifier = Modifier.focusRequester(tabFocus[index]).focusProperties { down = contentFocus },
                )
            }
        }
        Spacer(Modifier.weight(1f))
        Box(Modifier.focusProperties { down = contentFocus }) { trailing() }
    }
}

@Composable
private fun TvTabItem(tab: TvTab, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) 1.06f else 1f, label = "tab-lift")
    val bg by animateColorAsState(
        when {
            focused -> Color.White
            selected -> MaterialTheme.colorScheme.primaryContainer
            else -> Color.Transparent
        },
        label = "tab-bg",
    )
    val fg = when {
        focused -> Color(0xFF0D0F0E)
        selected -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(
        modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .then(if (focused) Modifier.shadow(10.dp, CircleShape) else Modifier)
            .clip(CircleShape)
            .background(bg)
            .semantics { this.selected = selected }
            .clickable(interactionSource = interaction, indication = null, role = Role.Tab, onClick = onClick)
            .height(50.dp)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(tab.icon, contentDescription = null, tint = fg, modifier = Modifier.size(21.dp))
        Spacer(Modifier.width(9.dp))
        Text(tab.label, color = fg, fontSize = 19.sp, fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium)
    }
}

/** "Exit Resona?" — shown for Back on the Home tab and for Settings › Exit. Cancel has focus. */
@Composable
internal fun TvExitDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val cancelFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { cancelFocus.requestFocus() } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.tv_exit_title), fontSize = 28.sp, fontWeight = FontWeight.Bold) },
        text = { Text(stringResource(R.string.tv_exit_body), fontSize = 19.sp) },
        // Sofa-sized pills (white when focused) instead of small text buttons.
        confirmButton = {
            ResonaPillButton(stringResource(R.string.action_exit), Icons.Filled.PowerSettingsNew, onConfirm)
        },
        dismissButton = {
            ResonaPillButton(
                stringResource(R.string.action_cancel),
                null,
                onDismiss,
                modifier = Modifier.padding(end = 6.dp).focusRequester(cancelFocus),
            )
        },
    )
}

/** What's playing, as a pill at the right of the tab bar. OK opens Now Playing. */
@Composable
internal fun TvNowPlayingPill(
    title: String,
    subtitle: String,
    playing: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    artwork: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) 1.05f else 1f, label = "np-lift")
    val fg = if (focused) Color(0xFF0D0F0E) else MaterialTheme.colorScheme.onSurface
    val muted = if (focused) Color(0xFF4A524E) else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .then(if (focused) Modifier.shadow(10.dp, CircleShape) else Modifier)
            .clip(CircleShape)
            .background(if (focused) Color.White else Color.White.copy(alpha = 0.08f))
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .height(56.dp)
            .padding(start = 8.dp, end = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp).clip(CircleShape)) { artwork() }
        Spacer(Modifier.width(12.dp))
        androidx.compose.foundation.layout.Column(Modifier.widthIn(max = 150.dp)) {
            Text(title, color = fg, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Text(
                subtitle,
                color = muted,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
        }
        if (playing) {
            Spacer(Modifier.width(10.dp))
            app.resona.ui.LiveBadge(compact = true)
        }
    }
}
