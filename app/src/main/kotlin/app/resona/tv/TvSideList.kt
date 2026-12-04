package app.resona.tv

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.resona.core.designsystem.ResonaIconTile
import app.resona.core.designsystem.ResonaTile

private val FocusText = Color(0xFF0D0F0E)
private val FocusMuted = Color(0xFF4A524E)

/**
 * One entry of a TV side list (Settings categories, Library sections): icon tile, label, optional
 * count and chevron. [selected] = the section shown on the right (mint); focus = white, so the two
 * states never look alike. [onFocused] lets a list switch its right pane as focus moves over it.
 */
@Composable
internal fun TvSideItem(
    icon: ImageVector,
    tile: ResonaTile,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    value: String? = null,
    selected: Boolean = false,
    destructive: Boolean = false,
    showChevron: Boolean = true,
    height: Dp = 56.dp,
    onFocused: (() -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) 1.03f else 1f, label = "side-lift")
    val shape = RoundedCornerShape(14.dp)
    val bg by animateColorAsState(
        when {
            focused -> Color.White
            selected -> MaterialTheme.colorScheme.primaryContainer
            else -> Color.Transparent
        },
        label = "side-bg",
    )
    val fg = when {
        focused -> FocusText
        selected -> MaterialTheme.colorScheme.primary
        destructive -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurface
    }
    val muted = when {
        focused -> FocusMuted
        selected -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(
        modifier
            .fillMaxWidth()
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .then(if (focused) Modifier.shadow(12.dp, shape) else Modifier)
            .clip(shape)
            .background(bg)
            .onFocusChanged { if (it.isFocused) onFocused?.invoke() }
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .height(height)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ResonaIconTile(icon, if (destructive) ResonaTile.Red else tile, size = if (height < 60.dp) 32.dp else 36.dp)
        Spacer(Modifier.width(14.dp))
        Text(
            label,
            Modifier.weight(1f),
            color = fg,
            fontSize = 19.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        value?.let { Text(it, color = muted, fontSize = 18.sp, maxLines = 1) }
        if (showChevron) {
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = muted,
                modifier = Modifier.padding(start = 6.dp).size(22.dp),
            )
        }
    }
}

/** Page title for a TV page, inset to line up with [TvSideItem] icon tiles. */
@Composable
internal fun TvPageTitle(title: String, modifier: Modifier = Modifier) {
    Text(
        title,
        modifier.padding(start = 16.dp),
        style = MaterialTheme.typography.headlineMedium,
        fontSize = 34.sp,
        fontWeight = FontWeight.ExtraBold,
        maxLines = 1,
    )
}
