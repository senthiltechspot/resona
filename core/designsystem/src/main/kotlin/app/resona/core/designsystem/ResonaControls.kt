package app.resona.core.designsystem

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * Shared controls for the redesigned screens (phone and TV). One look on both: grouped inset lists
 * with coloured icon tiles, pill buttons, a segmented switcher. On a TV ([LocalResonaTv]) the same
 * controls grow to sofa size and show focus the way the remote needs it: the focused control turns
 * white with dark text and lifts slightly, so focus never looks like selection (which is mint).
 */

/** True on Android TV / Google TV. The app provides it once at the root. */
val LocalResonaTv = staticCompositionLocalOf { false }

/** Icon-tile colours: one per kind of setting or library section, like a system settings app. */
enum class ResonaTile(val color: Color) {
    Green(Color(0xFF24A35E)),
    Blue(Color(0xFF3D6FD9)),
    Orange(Color(0xFFD9822B)),
    Pink(Color(0xFFD44A6E)),
    Purple(Color(0xFF7C5CE0)),
    Gray(Color(0xFF5F6B66)),
    Teal(Color(0xFF14958F)),
    Red(Color(0xFFD9473B)),
}

/** White glyph on a rounded coloured square. */
@Composable
fun ResonaIconTile(icon: ImageVector, tile: ResonaTile, modifier: Modifier = Modifier, size: Dp = 30.dp) {
    Box(
        modifier.size(size).clip(RoundedCornerShape(size * 0.26f)).background(tile.color),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(size * 0.6f))
    }
}

/** TV focus treatment: white fill, slight lift. Returns whether the control is focused. */
@Composable
fun rememberFocusState(interaction: MutableInteractionSource): Boolean {
    val focused by interaction.collectIsFocusedAsState()
    return focused && LocalResonaTv.current
}

private fun Modifier.tvLift(focused: Boolean, scale: Float, shape: androidx.compose.ui.graphics.Shape): Modifier =
    graphicsLayer { scaleX = scale; scaleY = scale }
        .then(if (focused) Modifier.shadow(14.dp, shape) else Modifier)

/** Section header + one rounded card of rows separated by hairlines. */
@Composable
fun ResonaListGroup(
    modifier: Modifier = Modifier,
    header: String? = null,
    footer: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val tv = LocalResonaTv.current
    Column(modifier.fillMaxWidth()) {
        header?.let {
            Text(
                it.uppercase(),
                Modifier.padding(start = if (tv) 18.dp else 16.dp, bottom = if (tv) 10.dp else 8.dp),
                style = MaterialTheme.typography.labelMedium,
                fontSize = if (tv) 15.sp else 13.sp,
                letterSpacing = if (tv) 1.2.sp else 0.4.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // Rows are opaque; the 1dp gaps between them let the hairline colour show through. On a TV
        // the card must not clip, or the focused row's lift would be cut off.
        Column(
            Modifier.fillMaxWidth()
                .then(if (tv) Modifier else Modifier.clip(RoundedCornerShape(14.dp)))
                .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.55f), RoundedCornerShape(if (tv) 18.dp else 14.dp)),
            verticalArrangement = Arrangement.spacedBy(1.dp),
            content = content,
        )
        footer?.let {
            Text(
                it,
                Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * One list row: icon tile, title, optional subtitle, then a value and chevron, a switch, or any
 * trailing content. Works by touch and by D-pad; on TV the focused row turns white.
 */
@Composable
fun ResonaListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    tile: ResonaTile = ResonaTile.Gray,
    value: String? = null,
    onClick: (() -> Unit)? = null,
    destructive: Boolean = false,
    showChevron: Boolean = onClick != null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val tv = LocalResonaTv.current
    val interaction = remember { MutableInteractionSource() }
    val focused = rememberFocusState(interaction)
    val scale by animateFloatAsState(if (focused) 1.025f else 1f, label = "row-lift")
    val shape = RoundedCornerShape(if (tv) 18.dp else 0.dp)
    val bg by animateColorAsState(if (focused) Color.White else MaterialTheme.colorScheme.surfaceContainer, label = "row-bg")
    val titleColor = when {
        focused -> Color(0xFF0D0F0E)
        destructive -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurface
    }
    val mutedColor = if (focused) Color(0xFF4A524E) else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier
            .fillMaxWidth()
            .tvLift(focused, scale, shape)
            .clip(shape)
            .background(bg)
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = interaction,
                        indication = if (tv) null else ripple(),
                        role = Role.Button,
                        onClick = onClick,
                    )
                } else Modifier,
            )
            .heightIn(min = if (tv) 72.dp else 52.dp)
            .padding(horizontal = if (tv) 18.dp else 12.dp, vertical = if (tv) 10.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon?.let {
            ResonaIconTile(it, if (destructive) ResonaTile.Red else tile, size = if (tv) 40.dp else 30.dp)
            Spacer(Modifier.width(if (tv) 18.dp else 12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                title,
                color = titleColor,
                fontSize = if (tv) 21.sp else 16.sp,
                fontWeight = if (tv) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            subtitle?.takeIf { it.isNotBlank() }?.let {
                Text(
                    it,
                    color = mutedColor,
                    fontSize = if (tv) 16.sp else 13.sp,
                    lineHeight = if (tv) 20.sp else 17.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        CompositionLocalProvider(LocalContentColor provides mutedColor) {
            value?.let {
                Text(it, Modifier.padding(start = 10.dp), color = mutedColor, fontSize = if (tv) 19.sp else 15.sp, maxLines = 1)
            }
            trailing?.let {
                Spacer(Modifier.width(10.dp))
                it()
            }
            if (showChevron && trailing == null) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = mutedColor.copy(alpha = if (focused) 1f else 0.7f),
                    modifier = Modifier.padding(start = 4.dp).size(if (tv) 26.dp else 20.dp),
                )
            }
        }
    }
}

/** Segmented switcher (e.g. Song · Video · Lyrics). Equal-width segments; disabled ones dim. */
@Composable
fun ResonaSegmentedControl(
    options: List<Pair<ImageVector?, String>>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: (Int) -> Boolean = { true },
    fillWidth: Boolean = true,
) {
    val tv = LocalResonaTv.current
    val outer = if (tv) 30.dp else 10.dp
    Row(
        modifier
            .clip(RoundedCornerShape(outer))
            .background(Color.White.copy(alpha = if (tv) 0.08f else 0.10f))
            .padding(if (tv) 5.dp else 2.dp),
        horizontalArrangement = Arrangement.spacedBy(if (tv) 4.dp else 2.dp),
    ) {
        options.forEachIndexed { index, (icon, label) ->
            val interaction = remember { MutableInteractionSource() }
            val focused = rememberFocusState(interaction)
            val isSelected = index == selected
            val on = enabled(index)
            val bg = when {
                focused -> Color.White
                isSelected -> Color.White.copy(alpha = if (tv) 0.18f else 0.22f)
                else -> Color.Transparent
            }
            val fg = when {
                focused -> Color(0xFF0D0F0E)
                !on -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
                isSelected -> MaterialTheme.colorScheme.onSurface
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            Row(
                Modifier
                    .then(if (fillWidth) Modifier.weight(1f) else Modifier)
                    .clip(RoundedCornerShape(if (tv) 24.dp else 8.dp))
                    .background(bg)
                    .clickable(
                        interactionSource = interaction,
                        indication = if (tv) null else ripple(),
                        enabled = on,
                        role = Role.Tab,
                    ) { onSelect(index) }
                    .height(if (tv) 48.dp else 32.dp)
                    .padding(horizontal = if (tv) 22.dp else 10.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                icon?.let {
                    Icon(it, contentDescription = null, tint = fg, modifier = Modifier.size(if (tv) 20.dp else 16.dp))
                    Spacer(Modifier.width(if (tv) 8.dp else 6.dp))
                }
                Text(
                    label,
                    color = fg,
                    fontSize = if (tv) 19.sp else 14.sp,
                    fontWeight = if (isSelected || focused) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                )
            }
        }
    }
}

/** Pill button with a leading icon. Primary = mint fill; TV focus = white. */
@Composable
fun ResonaPillButton(
    label: String,
    icon: ImageVector?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    selected: Boolean = false,
    enabled: Boolean = true,
) {
    val tv = LocalResonaTv.current
    val interaction = remember { MutableInteractionSource() }
    val focused = rememberFocusState(interaction)
    val scale by animateFloatAsState(if (focused) 1.06f else 1f, label = "pill-lift")
    val shape = CircleShape
    val bg = when {
        focused -> Color.White
        primary -> MaterialTheme.colorScheme.primary
        selected -> MaterialTheme.colorScheme.primaryContainer
        else -> Color.White.copy(alpha = 0.10f)
    }
    val fg = when {
        focused -> Color(0xFF0D0F0E)
        primary -> MaterialTheme.colorScheme.onPrimary
        selected -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurface
    }
    Row(
        modifier
            .tvLift(focused, scale, shape)
            .clip(shape)
            .background(if (enabled) bg else bg.copy(alpha = 0.4f))
            .clickable(interactionSource = interaction, indication = if (tv) null else ripple(), enabled = enabled, role = Role.Button, onClick = onClick)
            .height(if (tv) 56.dp else 36.dp)
            .padding(horizontal = if (tv) 26.dp else 14.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon?.let {
            Icon(it, contentDescription = null, tint = fg, modifier = Modifier.size(if (tv) 22.dp else 16.dp))
            Spacer(Modifier.width(if (tv) 10.dp else 6.dp))
        }
        Text(label, color = fg, fontSize = if (tv) 20.sp else 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/**
 * Round transport/action button. [emphasis]: the big white play button. [active]: mint tint (shuffle
 * on, liked). TV focus turns any of them white and lifts it.
 */
@Composable
fun ResonaRoundButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    emphasis: Boolean = false,
    active: Boolean = false,
    enabled: Boolean = true,
    label: String? = null,
) {
    val tv = LocalResonaTv.current
    val interaction = remember { MutableInteractionSource() }
    val focused = rememberFocusState(interaction)
    val scale by animateFloatAsState(if (focused) 1.1f else 1f, label = "round-lift")
    // TV: white means focus, so the emphasised (play) button rests in mint and only turns white
    // when the cursor is on it. Phone: it is simply white.
    val bg = when {
        focused -> Color.White
        emphasis && tv -> MaterialTheme.colorScheme.primary
        emphasis -> Color.White
        active -> MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
        tv -> Color.White.copy(alpha = 0.10f)
        else -> Color.Transparent
    }
    val fg = when {
        focused || emphasis -> Color(0xFF0D0F0E)
        active -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurface
    }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .tvLift(focused, scale, CircleShape)
                .size(size)
                .clip(CircleShape)
                .background(if (enabled) bg else bg.copy(alpha = 0.4f))
                .clickable(interactionSource = interaction, indication = if (tv) null else ripple(bounded = false), enabled = enabled, role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = contentDescription, tint = if (enabled) fg else fg.copy(alpha = 0.4f), modifier = Modifier.size(size * 0.46f))
        }
        label?.let {
            Spacer(Modifier.height(if (tv) 8.dp else 4.dp))
            Text(
                it,
                fontSize = if (tv) 15.sp else 11.sp,
                fontWeight = FontWeight.Medium,
                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

/** Row helper: lays out [content] spread evenly across the full width (actions under a progress bar). */
@Composable
fun ResonaEvenRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically, content = content)
}
