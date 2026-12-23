package com.example.ipa_board.ime

import android.view.MotionEvent
import android.view.ViewGroup
import androidx.core.view.isVisible

/**
 * Android can assign a new pointer with no child hit to the last pressed key. That key
 * treats a second pointer as cancellation. Keep fingers that started in a Split gap
 * out of the key stream, even if they move over a key. The outer Pointer Location
 * observer still sees the original event. Blank-first gestures bypass this filter.
 */
internal class SplitKeyTouches(private val host: ViewGroup) {
    private var ignored = 0
    private var properties = emptyArray<MotionEvent.PointerProperties>()
    private var coordinates = emptyArray<MotionEvent.PointerCoords>()

    private fun hitsKey(x: Float, y: Float): Boolean {
        // Use the actual clipped and reflowed rows, including unassigned key cells.
        for (r in 0 until host.childCount) {
            val row = host.getChildAt(r) as? ViewGroup ?: continue
            if (!row.isVisible || y < row.top || y >= row.bottom) continue
            for (k in 0 until row.childCount) {
                val key = row.getChildAt(k)
                if (key.isVisible && x >= row.left + key.left && x < row.left + key.right &&
                    y >= row.top + key.top && y < row.top + key.bottom) return true
            }
        }
        return false
    }

    fun dispatch(event: MotionEvent, deliver: (MotionEvent) -> Boolean): Boolean {
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_CANCEL) {
            ignored = 0
            return deliver(event)
        }
        val index = event.actionIndex
        val bit = 1 shl event.getPointerId(index)
        if (action == MotionEvent.ACTION_POINTER_DOWN && !hitsKey(event.getX(index), event.getY(index))) {
            ignored = ignored or bit
        }
        if (ignored == 0) return deliver(event)

        val excluded = ignored
        if (action == MotionEvent.ACTION_UP) ignored = 0
        if (action == MotionEvent.ACTION_POINTER_UP) ignored = ignored and bit.inv()
        if (action != MotionEvent.ACTION_MOVE && excluded and bit != 0) return true

        // Keep reusable storage for the uncommon case of simultaneous key and gap touches.
        if (properties.size < event.pointerCount) {
            properties = Array(event.pointerCount) { MotionEvent.PointerProperties() }
            coordinates = Array(event.pointerCount) { MotionEvent.PointerCoords() }
        }
        // Recreate the window offset so long presses and swipe previews retain raw coordinates.
        val dx = event.rawX - event.x
        val dy = event.rawY - event.y
        var count = 0
        var mappedIndex = 0
        for (i in 0 until event.pointerCount) {
            if (excluded and (1 shl event.getPointerId(i)) != 0) continue
            if (i == index) mappedIndex = count
            event.getPointerProperties(i, properties[count])
            event.getPointerCoords(i, coordinates[count])
            coordinates[count].x += dx
            coordinates[count].y += dy
            count++
        }
        if (count == 0) return true
        // A key finger can lift first. Finish that press immediately, even if a gap
        // finger is still down, and preserve separate presses on other keys.
        val mapped = when (action) {
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP -> when {
                count > 1 -> action or (mappedIndex shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
                action == MotionEvent.ACTION_POINTER_DOWN -> MotionEvent.ACTION_DOWN
                else -> MotionEvent.ACTION_UP
            }
            else -> action
        }
        val filtered = MotionEvent.obtain(event.downTime, event.eventTime, mapped, count, properties, coordinates,
            event.metaState, event.buttonState, event.xPrecision, event.yPrecision, event.deviceId,
            event.edgeFlags, event.source, event.flags)
        filtered.offsetLocation(-dx, -dy)
        return try { deliver(filtered) } finally { filtered.recycle() }
    }
}
