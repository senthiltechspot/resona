package app.resona

import android.view.KeyEvent
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController

/**
 * Makes a text field usable with a TV remote; elsewhere it changes nothing. On a TV the field stays
 * read-only until OK is pressed on it: an editable field opens the on-screen keyboard as soon as it
 * is focused, and that keyboard takes the D-pad, so moving through a form trapped the remote in the
 * first field and the next OK typed the keyboard's first key ("q").
 *
 * Use as `readOnly = remote.readOnly, modifier = Modifier.remoteFriendly(remote)`.
 */
@Stable
class RemoteTextField internal constructor(internal val television: Boolean) {
    internal var editing by mutableStateOf(false)

    /** For the text field's `readOnly`. */
    val readOnly: Boolean get() = television && !editing
}

@Composable
fun rememberRemoteTextField(): RemoteTextField {
    val tv = rememberIsTelevision()
    return remember(tv) { RemoteTextField(tv) }
}

/**
 * On a TV:
 *  - Up / Down leave the field for the control above or below, also while typing.
 *  - OK starts editing and opens the keyboard (on release, so the release can't type a key).
 *  - Closing the keyboard or leaving the field ends editing. Left / Right move the cursor while
 *    editing, and otherwise move to the control beside the field.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Modifier.remoteFriendly(remote: RemoteTextField): Modifier {
    if (!remote.television) return this
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val imeVisible = WindowInsets.isImeVisible
    LaunchedEffect(imeVisible) { if (!imeVisible) remote.editing = false }
    return onFocusChanged { if (!it.isFocused) remote.editing = false }
        .onPreviewKeyEvent { event ->
            when (event.nativeKeyEvent.keyCode) {
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (event.type == KeyEventType.KeyDown) {
                        keyboard?.hide()
                        val up = event.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_UP
                        focus.moveFocus(if (up) FocusDirection.Up else FocusDirection.Down)
                    }
                    true
                }
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (remote.editing) return@onPreviewKeyEvent false
                    if (event.type == KeyEventType.KeyDown) {
                        val left = event.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_LEFT
                        focus.moveFocus(if (left) FocusDirection.Left else FocusDirection.Right)
                    }
                    true
                }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                    if (event.type == KeyEventType.KeyUp) {
                        remote.editing = true
                        keyboard?.show()
                    }
                    true
                }
                else -> false
            }
        }
}
