package app.resona.audio

import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp

/*
 * D-pad support for the soft-UI controls, which are drawn on a Canvas and otherwise answer only to
 * touch. Used on TV remotes and keyboards; touch behaviour is unchanged.
 */

private fun Key.isSelect() = this == Key.DirectionCenter || this == Key.Enter || this == Key.NumPadEnter

/** A focusable button: a ring while focused, OK/Enter activates. */
@Composable
internal fun Modifier.dpadButton(shape: Shape, enabled: Boolean = true, onSelect: () -> Unit): Modifier {
    var focused by remember { mutableStateOf(false) }
    val select = rememberUpdatedState(onSelect)
    return this
        .onFocusChanged { focused = it.isFocused }
        .border(2.dp, if (focused) Neu.TextBright.copy(alpha = 0.8f) else Color.Transparent, shape)
        .onPreviewKeyEvent { event ->
            if (!enabled || event.type != KeyEventType.KeyDown || !event.key.isSelect()) return@onPreviewKeyEvent false
            select.value()
            true
        }
        .focusable()
}

/**
 * A focusable value control (slider, dial). OK enters adjust mode — the ring turns accent — and
 * Up/Right raise, Down/Left lower, one [onStep] per press; OK or Back leaves it. Outside adjust mode
 * the arrows move focus as usual, so the control never traps the remote.
 */
@Composable
internal fun Modifier.dpadAdjustable(shape: Shape, enabled: Boolean, onStep: (Int) -> Unit): Modifier {
    var focused by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    val step = rememberUpdatedState(onStep)
    return this
        .onFocusChanged {
            focused = it.isFocused
            if (!it.isFocused) editing = false
        }
        .border(
            if (editing) 3.dp else 2.dp,
            when {
                editing -> Neu.Accent
                focused -> Neu.TextBright.copy(alpha = 0.8f)
                else -> Color.Transparent
            },
            shape,
        )
        .onPreviewKeyEvent { event ->
            if (!enabled || event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when {
                event.key.isSelect() -> { editing = !editing; true }
                !editing -> false
                event.key == Key.Back || event.key == Key.Escape -> { editing = false; true }
                event.key == Key.DirectionUp || event.key == Key.DirectionRight -> { step.value(1); true }
                event.key == Key.DirectionDown || event.key == Key.DirectionLeft -> { step.value(-1); true }
                else -> false
            }
        }
        .focusable(enabled)
}
