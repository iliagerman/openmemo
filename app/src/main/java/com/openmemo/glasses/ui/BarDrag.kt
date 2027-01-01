package com.openmemo.glasses.ui

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import com.openmemo.glasses.data.BarLayout

/**
 * An app being dragged between More and the bottom bar. Positions are in root coordinates, so the bar and
 * More (in different parts of the screen) agree on where the finger is.
 */
@Stable
class BarDrag {
    var app by mutableStateOf<BarApp?>(null)
        private set
    var fromBar by mutableStateOf(false)
        private set
    var finger by mutableStateOf(Offset.Zero)
        private set

    /** The strip at the bottom of the screen that holds the bar; a finger anywhere on it is over the bar. */
    var dropZone by mutableStateOf(Rect.Zero)

    /** The bar itself, whose width is split into slots. */
    var bar by mutableStateOf(Rect.Zero)

    val overBar: Boolean get() = app != null && finger.y >= dropZone.top

    fun start(app: BarApp, fromBar: Boolean, at: Offset) {
        this.app = app
        this.fromBar = fromBar
        finger = at
    }

    fun moveTo(at: Offset) {
        finger = at
    }

    fun cancel() {
        app = null
    }

    /** What the bar would be if the app were let go now. */
    fun preview(barApps: List<String>): List<String> {
        val held = app ?: return barApps
        if (!overBar || bar.width <= 0f) return barApps
        val fraction = ((finger.x - bar.left) / bar.width).coerceIn(0f, 1f)
        return BarLayout.drop(barApps, held.id, BarLayout.slotAt(barApps, held.id, fraction))
    }

    /** Lets go: the new bar, or null if nothing changes. Let go of a bar app off the bar, it goes to More. */
    fun finish(barApps: List<String>): List<String>? {
        val held = app ?: return null
        val result = when {
            overBar -> preview(barApps)
            fromBar -> BarLayout.remove(barApps, held.id)
            else -> barApps
        }
        app = null
        return result.takeIf { it != barApps }
    }
}

/**
 * Hold, then drag: starts dragging the app [pick] returns for the finger's spot (null = nothing there).
 * [onDrop] is called when the finger lifts.
 */
@Composable
fun Modifier.dragsToBar(drag: BarDrag, enabled: Boolean, fromBar: Boolean, pick: (Offset, LayoutCoordinates) -> BarApp?, onDrop: () -> Unit): Modifier {
    val haptics = LocalHapticFeedback.current
    val where = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val currentPick by rememberUpdatedState(pick)
    val currentDrop by rememberUpdatedState(onDrop)
    return onGloballyPositioned { where[0] = it }.pointerInput(drag, enabled, fromBar) {
        if (!enabled) return@pointerInput
        detectDragGesturesAfterLongPress(
            onDragStart = { at ->
                val coords = where[0] ?: return@detectDragGesturesAfterLongPress
                val app = currentPick(at, coords) ?: return@detectDragGesturesAfterLongPress
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                drag.start(app, fromBar, coords.localToRoot(at))
            },
            onDrag = { change, _ ->
                val coords = where[0]
                if (drag.app != null && coords != null) {
                    change.consume()
                    drag.moveTo(coords.localToRoot(change.position))
                }
            },
            onDragEnd = { if (drag.app != null) currentDrop() },
            onDragCancel = { drag.cancel() }
        )
    }
}

/** Keeps [BarDrag.dropZone] (or, with [inner], [BarDrag.bar]) on this layout's bounds. */
fun Modifier.barBounds(drag: BarDrag, inner: Boolean): Modifier = onGloballyPositioned {
    if (inner) drag.bar = it.boundsInRoot() else drag.dropZone = it.boundsInRoot()
}
