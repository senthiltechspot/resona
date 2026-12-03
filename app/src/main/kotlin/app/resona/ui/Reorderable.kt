package app.resona.ui

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.zIndex

/**
 * Drag-to-reorder for a [androidx.compose.foundation.lazy.LazyColumn].
 *
 * The dragged row is tracked by its **key**, not its index: the whole point of a reorder is that
 * indices shift underneath it, so an index captured at composition is stale the moment the first
 * swap happens — which shows up as rows drawing on top of each other.
 *
 * Dragging starts from an explicit handle rather than a long-press, so a plain tap still plays the
 * row and nothing reorders by accident.
 */
class ReorderState internal constructor(
    internal val listState: LazyListState,
    private val onMove: (from: Int, to: Int) -> Unit,
    private val onCommit: () -> Unit,
) {
    /** Key of the row being dragged, or null when idle. */
    var draggingKey by mutableStateOf<Any?>(null)
        private set

    private var dragOffset by mutableFloatStateOf(0f)
    private var moved = false

    /**
     * Index the row should land on after the swap we just asked for. `layoutInfo` still describes
     * the old order until the next layout pass, so without this a fast drag reads stale offsets and
     * fires a second swap against them — the row then jitters or jumps several places at once.
     */
    private var awaitingIndex: Int? = null

    /** Pixel offset for the row with this key, so it follows the finger. */
    fun offsetFor(key: Any): Float = if (key == draggingKey) dragOffset else 0f

    fun isDragging(key: Any): Boolean = key == draggingKey

    internal fun start(key: Any) {
        draggingKey = key
        dragOffset = 0f
        moved = false
        awaitingIndex = null
    }

    internal fun stop() {
        draggingKey = null
        dragOffset = 0f
        awaitingIndex = null
        // Persist once, on release. Committing per swap would queue a write for every neighbour the
        // row passes during a single drag.
        if (moved) {
            moved = false
            onCommit()
        }
    }

    internal fun drag(deltaY: Float) {
        val key = draggingKey ?: return
        dragOffset += deltaY

        val visible = listState.layoutInfo.visibleItemsInfo
        val dragged = visible.firstOrNull { it.key == key } ?: return

        // Hold off until the layout reflects the swap we already requested.
        awaitingIndex?.let { pending ->
            if (dragged.index != pending) return
            awaitingIndex = null
        }

        val draggedCentre = dragged.offset + dragged.size / 2f + dragOffset

        // The first neighbour whose bounds now contain the dragged row's centre becomes the target.
        val target = visible.firstOrNull { candidate ->
            candidate.key != key &&
                draggedCentre.toInt() in candidate.offset..(candidate.offset + candidate.size)
        } ?: return

        onMove(dragged.index, target.index)
        moved = true
        awaitingIndex = target.index
        // Keep the row visually under the finger across the swap.
        dragOffset += (dragged.offset - target.offset)
    }
}

/**
 * @param onMove applied live as the row passes a neighbour — update local state only.
 * @param onCommit called once when the finger lifts, if anything actually moved. Persist here.
 */
@Composable
fun rememberReorderState(
    listState: LazyListState,
    onCommit: () -> Unit = {},
    onMove: (from: Int, to: Int) -> Unit,
): ReorderState {
    val currentOnMove by rememberUpdatedState(onMove)
    val currentOnCommit by rememberUpdatedState(onCommit)
    return remember(listState) {
        ReorderState(
            listState = listState,
            onMove = { from, to -> currentOnMove(from, to) },
            onCommit = { currentOnCommit() },
        )
    }
}

/** Lifts the dragged row above its neighbours and moves it with the finger. */
fun Modifier.reorderableItem(state: ReorderState, key: Any): Modifier {
    val dragging = state.isDragging(key)
    return this
        .zIndex(if (dragging) 1f else 0f)
        .graphicsLayer { translationY = state.offsetFor(key) }
}

/** Attach to the drag handle — the only place a reorder drag can begin. */
@androidx.compose.runtime.Composable
fun Modifier.reorderHandle(state: ReorderState, key: Any): Modifier {
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    return this.pointerInput(key) {
        detectDragGestures(
            onDragStart = {
                haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                state.start(key)
            },
            onDrag = { change, amount ->
                change.consume()
                state.drag(amount.y)
            },
            onDragEnd = {
                haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                state.stop()
            },
            onDragCancel = { state.stop() },
        )
    }
}
