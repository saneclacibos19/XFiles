package app.local1st.files.ui.browser

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastAny
import androidx.compose.ui.util.fastForEach
import kotlin.math.abs
import kotlin.math.exp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Height of the auto-scroll activation band at each end of the list viewport. */
internal val SelectDragEdge = 64.dp
internal val SelectDragMinSpeed = 110.dp // per second at the band's inner boundary
internal val SelectDragMaxSpeed = 2800.dp // per second cap
private const val RAMP_SECONDS = 0.9f
private const val RAMP_BOOST = 1.2f
private const val ACCEL_SECONDS = 0.09f
private const val RELEASE_SECONDS = 0.07f
private const val BASE_CAP_FRACTION = 0.5f

/** One visible list item's vertical span, in list viewport pixels. */
internal data class RowSpan(val index: Int, val top: Float, val bottom: Float)

/**
 * List indices of the rows the finger crossed moving from [fromY] to [toY]. A stationary pointer
 * hits the half-open row band it sits in; a moving pointer hits every band its segment touches.
 */
internal fun rowsCrossed(fromY: Float, toY: Float, spans: List<RowSpan>): List<Int> {
    val moving = fromY != toY
    val lo = minOf(fromY, toY)
    val hi = maxOf(fromY, toY)
    val out = ArrayList<Int>(4)
    for (span in spans) {
        val hit = if (moving) {
            span.top <= hi && span.bottom >= lo
        } else {
            span.top <= toY && toY < span.bottom
        }
        if (hit) out.add(span.index)
    }
    return out
}

/** Whether [x] is inside a row's trailing selection-toggle strip. */
internal fun selectionCircleHitX(
    x: Float,
    viewportWidth: Float,
    rowInset: Float,
    toggleWidth: Float,
    rtl: Boolean,
): Boolean {
    val start: Float
    val end: Float
    if (rtl) {
        start = rowInset
        end = rowInset + toggleWidth
    } else {
        start = viewportWidth - rowInset - toggleWidth
        end = viewportWidth - rowInset
    }
    return x >= start && x < end
}

/**
 * Signed auto-scroll velocity (px/s) for a pointer at [pointerY] in the usable viewport
 * [viewportTop]..[viewportBottom]. Zero away from both edges; grows as the pointer nears an edge
 * and as [zoneSeconds] grows, capped at [maxSpeed].
 */
internal fun targetAutoScrollSpeed(
    pointerY: Float,
    viewportTop: Float,
    viewportBottom: Float,
    edge: Float,
    minSpeed: Float,
    maxSpeed: Float,
    zoneSeconds: Float,
): Float {
    if (edge <= 0f || maxSpeed <= minSpeed || viewportBottom <= viewportTop) return 0f
    val zone = minOf(edge, (viewportBottom - viewportTop) / 2f)
    val signed: Float
    val depth: Float
    when {
        pointerY < viewportTop + zone -> {
            signed = -1f
            depth = ((viewportTop + zone - pointerY) / zone).coerceIn(0f, 1f)
        }
        pointerY > viewportBottom - zone -> {
            signed = 1f
            depth = ((pointerY - (viewportBottom - zone)) / zone).coerceIn(0f, 1f)
        }
        else -> return 0f
    }
    val baseCap = maxSpeed * BASE_CAP_FRACTION
    val base = minSpeed + (baseCap - minSpeed) * depth * depth
    val ramp = 1f + RAMP_BOOST * (zoneSeconds / RAMP_SECONDS).coerceIn(0f, 1f)
    return signed * minOf(maxSpeed, base * ramp)
}

/** Exponentially approaches [target]; with a zero target it settles to zero below [stopBelow]. */
internal fun approachAutoScrollSpeed(
    current: Float,
    target: Float,
    dtSeconds: Float,
    smoothingSeconds: Float,
    stopBelow: Float,
): Float {
    if (dtSeconds <= 0f || smoothingSeconds <= 0f) return current
    val next = current + (target - current) * (1f - exp(-dtSeconds / smoothingSeconds))
    return if (target == 0f && abs(next) <= stopBelow) 0f else next
}

/**
 * The pane-level long-press drag-select gesture. It lives on the stable list container, not on a
 * row, so scrolling rows out of composition during auto-scroll cannot cancel it. A short/tapped
 * press is left to the circle's own clickable; only a hold that outlasts the platform long-press
 * timeout starts drag-select and thereafter consumes every pointer change so the list cannot
 * scroll under the finger.
 */
internal suspend fun PointerInputScope.selectDragGestures(
    drag: SelectionDrag,
    enabled: () -> Boolean,
) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (!enabled() || currentEvent.buttons.isSecondaryPressed ||
            !drag.circleHit(down.position.x, down.position.y)
        ) {
            return@awaitEachGesture
        }
        // The row's own long press also fires at this timeout. Block its menu while this
        // press is a drag-select candidate, even before the timeout has decided.
        drag.pressCircle()
        var pointerY = down.position.y
        // 0 = still held, 1 = released/cancelled before the timeout (the circle clickable owns it),
        // 2 = cancelled by another handler (the list started scrolling).
        var outcome = 0
        try {
            withTimeout(viewConfiguration.longPressTimeoutMillis) {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Final)
                    val change = event.changes.firstOrNull { it.id == down.id }
                    if (change == null) {
                        outcome = 2
                        break
                    }
                    if (change.changedToUpIgnoreConsumed()) {
                        outcome = 1
                        break
                    }
                    if (event.changes.fastAny { it.isConsumed }) {
                        outcome = 2
                        break
                    }
                    pointerY = change.position.y
                }
            }
        } catch (_: PointerEventTimeoutCancellationException) {
            // Held long enough: fall through to drag-select.
        }
        if (outcome != 0) {
            drag.releaseCircle()
            return@awaitEachGesture
        }

        drag.start(pointerY)
        try {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id }
                // Consumed before the list's scrollable sees it: no list scrolling during the drag.
                event.changes.fastForEach { it.consume() }
                if (change == null || change.changedToUpIgnoreConsumed()) break
                drag.move(change.position.y)
            }
        } finally {
            drag.end()
        }
    }
}

/**
 * Owns the active drag-selection: maps the pointer to rows in the current list layout, adds newly
 * hit rows through [PaneController.addSelection], and runs the frame-clocked auto-scroll loop.
 */
internal class SelectionDrag(
    private val scope: CoroutineScope,
    private val listState: LazyListState,
    private val controller: PaneController,
    private val rows: () -> List<TreeNode>,
    private val density: Density,
    private val layoutDirection: LayoutDirection,
    private val onStart: () -> Unit,
) {
    private val edgePx = with(density) { SelectDragEdge.toPx() }
    private val minSpeedPx = with(density) { SelectDragMinSpeed.toPx() }
    private val maxSpeedPx = with(density) { SelectDragMaxSpeed.toPx() }
    private val stopBelowPx = minSpeedPx * 0.05f
    private val rowInsetPx = with(density) { RowInset.toPx() }
    private val toggleWidthPx = with(density) { SelectionToggleWidth.toPx() }

    private var job: Job? = null
    private var active = false
    private var pressingCircle = false
    private var pointerY = 0f
    private val hitKeys = HashSet<String>()

    /** True from a press on a selection circle until that press is released or ends. */
    fun isPressingCircle(): Boolean = pressingCircle
    fun pressCircle() { pressingCircle = true }
    fun releaseCircle() { pressingCircle = false }

    /** True when (x, y) in list viewport coordinates is over a selectable row's toggle strip. */
    fun circleHit(x: Float, y: Float): Boolean {
        val info = listState.layoutInfo
        val contentY = y - info.beforeContentPadding
        val item = info.visibleItemsInfo.firstOrNull {
            contentY >= it.offset && contentY < it.offset + it.size
        }
            ?: return false
        val node = nodeFor(item.index, item.key) ?: return false
        if (!node.entry.isSelectableRow()) return false
        return selectionCircleHitX(
            x = x,
            viewportWidth = info.viewportSize.width.toFloat(),
            rowInset = rowInsetPx,
            toggleWidth = toggleWidthPx,
            rtl = layoutDirection == LayoutDirection.Rtl,
        )
    }

    fun start(y: Float) {
        if (active) end()
        active = true
        pointerY = y
        hitKeys.clear()
        onStart()
        hit(y, y)
        job = scope.launch { autoScroll() }
    }

    fun move(y: Float) {
        if (!active) return
        val previous = pointerY
        pointerY = y
        hit(previous, y)
    }

    fun end() {
        pressingCircle = false
        if (!active) return
        active = false
        job?.cancel()
        job = null
    }

    private fun nodeFor(index: Int, key: Any?): TreeNode? {
        val list = rows()
        val byIndex = list.getOrNull(index)
        if (byIndex != null && byIndex.key == key) return byIndex
        return list.firstOrNull { it.key == key }
    }

    private fun hit(fromY: Float, toY: Float) {
        if (!active) return
        val info = listState.layoutInfo
        val items = info.visibleItemsInfo
        if (items.isEmpty()) return
        val spans = ArrayList<RowSpan>(items.size)
        for (item in items) {
            spans.add(RowSpan(item.index, item.offset.toFloat(), (item.offset + item.size).toFloat()))
        }
        val list = rows()
        for (index in rowsCrossed(fromY - info.beforeContentPadding, toY - info.beforeContentPadding, spans)) {
            val item = items.firstOrNull { it.index == index } ?: continue
            val node = list.getOrNull(index)?.takeIf { it.key == item.key }
                ?: list.firstOrNull { it.key == item.key }
                ?: continue
            if (!node.entry.isSelectableRow()) continue
            if (hitKeys.add(node.key)) controller.addSelection(node.entry)
        }
    }

    private suspend fun autoScroll() {
        var velocity = 0f
        var zoneSeconds = 0f
        var lastZone = 0
        var lastFrame = 0L
        while (active) {
            val now = withFrameNanos { it }
            val dt = if (lastFrame == 0L) 0f
            else ((now - lastFrame) / 1_000_000_000f).coerceIn(0f, 0.05f)
            lastFrame = now
            val info = listState.layoutInfo
            // Exclude the header and bottom-toolbar content padding from the scroll edges.
            val top = info.beforeContentPadding.toFloat()
            val bottom = (info.viewportSize.height - info.afterContentPadding).toFloat()
            val probe = targetAutoScrollSpeed(
                pointerY, top, bottom, edgePx, minSpeedPx, maxSpeedPx, zoneSeconds,
            )
            val zone = when {
                probe < 0f -> -1
                probe > 0f -> 1
                else -> 0
            }
            if (zone == 0) {
                zoneSeconds = 0f
            } else {
                zoneSeconds = if (zone == lastZone) zoneSeconds + dt else dt
            }
            lastZone = zone
            val desired = if (zone == 0) 0f else targetAutoScrollSpeed(
                pointerY, top, bottom, edgePx, minSpeedPx, maxSpeedPx, zoneSeconds,
            )
            velocity = approachAutoScrollSpeed(
                current = velocity,
                target = desired,
                dtSeconds = dt,
                smoothingSeconds = if (desired == 0f) RELEASE_SECONDS else ACCEL_SECONDS,
                stopBelow = stopBelowPx,
            )
            if (velocity != 0f) {
                val consumed = listState.scrollBy(velocity * dt)
                if (consumed == 0f) {
                    velocity = 0f
                } else {
                    // Rows the list moved past the stationary finger are the segment between the
                    // old and new content positions, so a fast scroll does not skip any.
                    hit(pointerY - consumed, pointerY)
                }
            }
        }
    }
}
