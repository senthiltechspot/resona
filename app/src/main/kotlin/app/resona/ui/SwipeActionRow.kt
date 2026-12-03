package app.resona.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * A list row with swipe shortcuts: swipe left to remove, swipe right to add to a playlist.
 *
 * Both directions are opt-in — a row that cannot be removed simply will not swipe that way — and
 * neither action dismisses the row itself, so the caller stays in charge of the list contents and
 * can offer undo.
 */
@Composable
fun SwipeActionRow(
    modifier: Modifier = Modifier,
    onRemove: (() -> Unit)? = null,
    onAdd: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val remove = rememberUpdatedState(onRemove)
    val add = rememberUpdatedState(onAdd)
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val state = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            when (value) {
                SwipeToDismissBoxValue.EndToStart -> remove.value?.invoke()
                SwipeToDismissBoxValue.StartToEnd -> add.value?.invoke()
                SwipeToDismissBoxValue.Settled -> Unit
            }
            if (value != SwipeToDismissBoxValue.Settled) {
                haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
            }
            // Never settle into a dismissed state: the caller re-renders the list instead, which
            // keeps an undo affordance meaningful and lets a row spring back.
            false
        },
    )

    SwipeToDismissBox(
        state = state,
        modifier = modifier,
        enableDismissFromStartToEnd = onAdd != null,
        enableDismissFromEndToStart = onRemove != null,
        backgroundContent = {
            val direction = state.dismissDirection
            val colour = when (direction) {
                SwipeToDismissBoxValue.EndToStart -> MaterialTheme.colorScheme.errorContainer
                SwipeToDismissBoxValue.StartToEnd -> MaterialTheme.colorScheme.primaryContainer
                SwipeToDismissBoxValue.Settled -> MaterialTheme.colorScheme.surface
            }
            Row(
                Modifier.fillMaxSize().background(colour).padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = when (direction) {
                    SwipeToDismissBoxValue.StartToEnd -> Arrangement.Start
                    else -> Arrangement.End
                },
            ) {
                when (direction) {
                    SwipeToDismissBoxValue.StartToEnd -> Icon(
                        Icons.Default.Add,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    SwipeToDismissBoxValue.EndToStart -> Icon(
                        Icons.Default.Delete,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    SwipeToDismissBoxValue.Settled -> Box(Modifier.fillMaxWidth())
                }
            }
        },
        content = { content() },
    )
}
