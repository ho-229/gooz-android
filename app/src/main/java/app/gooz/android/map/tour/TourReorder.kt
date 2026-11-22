package app.gooz.android.map.tour

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/** The handle owns the drag; scrolling elsewhere in the card still scrolls the list. */
internal class TourReorder(private val list: LazyListState, private val order: () -> List<String>,
    private val move: (String, Int) -> Unit, private val onStart: () -> Unit = {}, private val onEnd: () -> Unit = {}) {
    var dragged by mutableStateOf<String?>(null)
        private set
    private var center by mutableFloatStateOf(0f)
    private var pointer by mutableFloatStateOf(0f)
    private var direction = 0f
    private var awaitingOrder: List<String>? = null
    private var indexOffset = 0
    private val handles = mutableMapOf<String, Rect>()
    var listOrigin = Offset.Zero
    fun register(id: String, rect: Rect) { handles[id] = rect }
    fun handleAt(point: Offset) = list.layoutInfo.visibleItemsInfo.firstOrNull { item -> handles[item.key]?.contains(point + listOrigin) == true }?.key as? String
    fun start(id: String, position: Offset) {
        val item = list.layoutInfo.visibleItemsInfo.find { it.key == id } ?: return
        onStart()
        indexOffset = item.index - order().indexOf(id)
        dragged = id; center = item.offset + item.size / 2f
        pointer = position.y + list.layoutInfo.viewportStartOffset; direction = 0f
    }
    fun end() { val active = dragged != null; dragged = null; awaitingOrder = null; if (active) onEnd() }
    fun drag(delta: Float) { center += delta; pointer += delta; direction = delta; reorder() }
    fun translation(id: String): Float {
        if (id != dragged) return 0f
        val item = list.layoutInfo.visibleItemsInfo.find { it.key == id } ?: return 0f
        return center - item.offset - item.size / 2f
    }
    fun scrollSpeed(edge: Float): Float {
        if (dragged == null) return 0f
        val layout = list.layoutInfo
        return when {
            pointer < layout.viewportStartOffset + edge -> -((layout.viewportStartOffset + edge - pointer) / edge).coerceIn(0f, 1f)
            pointer > layout.viewportEndOffset - edge -> ((pointer - layout.viewportEndOffset + edge) / edge).coerceIn(0f, 1f)
            else -> 0f
        }
    }
    fun scrolled(delta: Float) { if (abs(delta) > .1f) { direction = delta; reorder() } }
    private fun reorder() {
        val id = dragged ?: return
        val ids = order()
        val visible = list.layoutInfo.visibleItemsInfo.filter { it.key in ids }
        // Wait for the previous move to reach LazyColumn before considering another swap.
        awaitingOrder?.let { expected ->
            if (ids != expected || visible.any { it.index != expected.indexOf(it.key) + indexOffset }) return
            awaitingOrder = null
        }
        val from = ids.indexOf(id)
        if (from < 0) { end(); return }
        val target = if (direction > 0) visible.lastOrNull { ids.indexOf(it.key) > from && center > it.offset + it.size / 2f }
            else visible.firstOrNull { ids.indexOf(it.key) < from && center < it.offset + it.size / 2f }
        if (target != null) {
            val to = ids.indexOf(target.key)
            awaitingOrder = ids.toMutableList().apply { add(to, removeAt(from)) }
            // Keep viewport slots stable. Key anchoring would otherwise scroll with the moved
            // first visible item, dispose its handle and cancel an upward edge drag.
            list.requestScrollToItem(minOf(list.firstVisibleItemIndex, to + indexOffset),
                if (to + indexOffset < list.firstVisibleItemIndex) 0 else list.firstVisibleItemScrollOffset)
            move(id, to - from)
        }
    }
}

@Composable
internal fun rememberTourReorder(list: LazyListState, ids: List<String>, onStart: () -> Unit = {}, onEnd: () -> Unit = {}, move: (String, Int) -> Unit): TourReorder {
    val currentIds by rememberUpdatedState(ids)
    val currentMove by rememberUpdatedState(move)
    val start by rememberUpdatedState(onStart)
    val end by rememberUpdatedState(onEnd)
    val state = remember(list) { TourReorder(list, { currentIds }, { id, offset -> currentMove(id, offset) }, { start() }, { end() }) }
    val edge = with(LocalDensity.current) { 64.dp.toPx() }
    val edgeSpeed = state.scrollSpeed(edge)
    LaunchedEffect(state.dragged, edgeSpeed) {
        if (edgeSpeed == 0f) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (state.dragged != null) {
            val now = withFrameNanos { it }
            val elapsed = ((now - last) / 1_000_000_000f).coerceAtMost(.05f); last = now
            val delta = list.scrollBy(edgeSpeed * edge * 8 * elapsed)
            state.scrolled(delta)
        }
    }
    return state
}

internal fun Modifier.tourDragHandle(id: String, state: TourReorder) = onGloballyPositioned { state.register(id, it.boundsInWindow()) }

// Own the pointer at the list level: a recycled offscreen item cannot cancel the gesture.
internal fun Modifier.tourReorderGestures(enabled: Boolean, state: TourReorder) =
    onGloballyPositioned { state.listOrigin = it.positionInWindow() }.pointerInput(state, enabled) {
        if (enabled) awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val id = state.handleAt(down.position) ?: return@awaitEachGesture
            down.consume(); state.start(id, down.position)
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.find { it.id == down.id } ?: break
                    if (!change.pressed || event.changes.count { it.pressed } > 1) { change.consume(); break }
                    state.drag(change.positionChange().y); change.consume()
                }
            }
            finally { state.end() }
        }
    }
