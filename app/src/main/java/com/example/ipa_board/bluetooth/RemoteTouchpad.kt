package com.example.ipa_board.bluetooth

import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.inputmethod.EditorInfo
import com.example.ipa_board.ime.ImeChromeView
import kotlin.math.abs

/** One instance per Remote editor. Split decides whether the first DOWN belongs to the gap. */
internal class RemoteTouchpad private constructor(
    private val view: View,
    private val marker: String
) : ImeChromeView.SplitGesture {
    // WAITING, SECOND and HELD share one uninterrupted left-button press.
    private enum class Mode { IDLE, ONE, WAITING, SECOND, HELD, TWO, LIFTING }
    private val timer = Handler(Looper.getMainLooper())
    private val hold = Runnable { beginHold() }
    private val release = Runnable { cancelPendingTap() }
    private var tapUpTime = 0L
    private val doubleTapSlop = ViewConfiguration.get(view.context).scaledDoubleTapSlop.toFloat()
    private val leftDown get() = mode == Mode.WAITING || mode == Mode.SECOND || mode == Mode.HELD
    private var mode = Mode.IDLE
    private var target: BluetoothKeyboardSession.MouseTarget? = null
    private val slop = ViewConfiguration.get(view.context).scaledTouchSlop.toFloat()
    private var pointerScale = 1f
    private var wheelStep = 1f
    private var startTime = 0L
    private var canClick = false
    private var moving = false
    private var firstId = 0
    private var secondId = 0
    private var originX = 0f
    private var originY = 0f
    private var secondX = 0f
    private var secondY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var pendingX = 0f
    private var pendingY = 0f
    private var pendingWheel = 0f
    private var queued = false
    private val frame = Runnable {
        RouteTiming.frame()
        queued = false
        flush()
    }

    private fun beginHold() {
        if (mode != Mode.ONE || moving) return
        val sink = target ?: return
        if (sink !== BluetoothKeyboardRuntime.mouseTarget(marker) || !sink.send(HidMouseReport.input(HidMouseReport.LEFT))) {
            RouteTiming.exit("unavailable")
            return reset()
        }
        mode = Mode.HELD
        canClick = false
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }

    override fun cancelPendingTap() {
        if (mode == Mode.WAITING) reset()
    }

    private fun followsTap(event: MotionEvent): Boolean {
        if (mode != Mode.WAITING || target !== BluetoothKeyboardRuntime.mouseTarget(marker) ||
            event.eventTime - tapUpTime !in 0..JOIN_MS) return false
        val dx = event.x - originX
        val dy = event.y - originY
        return dx * dx + dy * dy <= doubleTapSlop * doubleTapSlop
    }

    override fun invoke(event: MotionEvent) {
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            val secondTap = followsTap(event)
            if (secondTap) timer.removeCallbacks(release) else reset()
            RouteTiming.stage("pad")
            target = BluetoothKeyboardRuntime.mouseTarget(marker) ?: return RouteTiming.exit("noTarget")
            // Keep sensitivity stable until all fingers leave, even if the settings change.
            val settings = BluetoothMouseSettings.load(view.context)
            pointerScale = settings.speedPercent / 100f
            wheelStep = settings.wheelStepDp * view.resources.displayMetrics.density *
                (if (settings.reverseScroll) -1f else 1f)
            mode = if (secondTap) Mode.SECOND else Mode.ONE
            firstId = event.getPointerId(0)
            startTime = event.eventTime
            canClick = true
            originX = event.x
            originY = event.y
            lastX = originX
            lastY = originY
            if (!secondTap) timer.postAtTime(hold, startTime + HOLD_MS)
            return
        }
        if (mode == Mode.IDLE) return
        if (action == MotionEvent.ACTION_CANCEL || target !== BluetoothKeyboardRuntime.mouseTarget(marker) ||
            event.pointerCount > 2) {
            RouteTiming.exit(if (action == MotionEvent.ACTION_CANCEL) "cancel" else if (event.pointerCount > 2) "extraPointer" else "changedTarget")
            return reset()
        }
        if (action == MotionEvent.ACTION_POINTER_DOWN) {
            timer.removeCallbacks(hold)
            if (mode == Mode.HELD) return reset()
            if (mode == Mode.SECOND) {
                // A second finger turns the new contact into a separate two-finger gesture.
                if (target?.send(HidMouseReport.input()) != true) return reset()
                mode = Mode.ONE
            }
        }
        if (action == MotionEvent.ACTION_MOVE) {
            RouteTiming.move()
        }
        for (h in 0 until event.historySize) sample(event, h)
        sample(event, -1)
        when (action) {
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (mode != Mode.ONE || event.pointerCount != 2) return reset()
                val first = event.findPointerIndex(firstId)
                val second = event.actionIndex
                if (first < 0 || first == second) return reset()
                // Never convert a partial one-finger drag into a click.
                flush()
                if (mode == Mode.IDLE) return
                mode = Mode.TWO
                moving = false
                secondId = event.getPointerId(second)
                originX = event.getX(first)
                originY = event.getY(first)
                secondX = event.getX(second)
                secondY = event.getY(second)
                lastY = (originY + secondY) / 2
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (mode != Mode.TWO) return reset()
                mode = Mode.LIFTING
                // The remaining finger may disqualify the tap, but may never move the pointer.
                flush()
            }
            MotionEvent.ACTION_UP -> finish(event.eventTime)
        }
    }

    private fun finish(time: Long) {
        flush()
        timer.removeCallbacks(hold)
        val sink = target ?: return reset()
        if (!canClick || time - startTime !in 0..TAP_MS) return reset()
        when (mode) {
            Mode.ONE -> {
                // Defer only the release so dragging never opens an item first.
                if (!sink.send(HidMouseReport.input(HidMouseReport.LEFT))) return reset()
                mode = Mode.WAITING
                tapUpTime = time
                timer.postAtTime(release, time + JOIN_MS)
            }
            Mode.SECOND, Mode.LIFTING -> {
                val secondTap = mode == Mode.SECOND
                // Finish the first click before emitting the second one.
                reset()
                val button = if (secondTap) HidMouseReport.LEFT else HidMouseReport.RIGHT
                if (sink.send(HidMouseReport.input(button))) sink.send(HidMouseReport.input())
            }
            else -> reset()
        }
    }

    private fun sample(event: MotionEvent, history: Int) {
        if (mode == Mode.IDLE) return
        fun x(i: Int) = if (history < 0) event.getX(i) else event.getHistoricalX(i, history)
        fun y(i: Int) = if (history < 0) event.getY(i) else event.getHistoricalY(i, history)
        fun moved(i: Int, fromX: Float, fromY: Float): Boolean {
            val dx = x(i) - fromX
            val dy = y(i) - fromY
            return dx * dx + dy * dy > slop * slop
        }
        val first = event.findPointerIndex(firstId)
        val second = if (mode == Mode.TWO || mode == Mode.LIFTING) event.findPointerIndex(secondId) else -1
        if (mode == Mode.LIFTING) {
            if (first >= 0 && moved(first, originX, originY) ||
                second >= 0 && moved(second, secondX, secondY)) canClick = false
            return
        }
        if (first < 0 || (mode == Mode.TWO && second < 0)) return reset()
        if (!moving && !moved(first, originX, originY) && (second < 0 || !moved(second, secondX, secondY))) return
        if (!moving) timer.removeCallbacks(hold)
        RouteTiming.drag()
        moving = true
        canClick = false
        if (mode != Mode.TWO) {
            if (mode == Mode.SECOND) mode = Mode.HELD
            pendingX += (x(first) - lastX) * pointerScale
            pendingY += (y(first) - lastY) * pointerScale
            lastX = x(first)
            lastY = y(first)
        } else {
            val center = (y(first) + y(second)) / 2
            pendingWheel += (lastY - center) / wheelStep
            lastY = center
        }
        // Batch samples at display cadence without starting a new 16 ms delay after each batch.
        if (!queued) {
            queued = true
            view.postOnAnimation(frame)
        }
    }

    /** Coalesce motion, retain fractions, and split long deltas into signed HID bytes. */
    private fun flush() {
        val sink = target ?: return
        if (queued) view.removeCallbacks(frame)
        queued = false
        val x = pendingX.toInt()
        val y = pendingY.toInt()
        val wheel = pendingWheel.toInt()
        pendingX -= x
        pendingY -= y
        pendingWheel -= wheel
        val largest = maxOf(abs(x), abs(y), abs(wheel))
        if (largest == 0) return
        val steps = (largest - 1) / HidMouseReport.LIMIT + 1
        val buttons = if (leftDown) HidMouseReport.LEFT else 0
        for (i in 1..steps) {
            fun delta(v: Int) = v * i / steps - v * (i - 1) / steps
            if (!sink.send(HidMouseReport.input(buttons, delta(x), delta(y), delta(wheel)))) {
                RouteTiming.exit("unavailable")
                return reset()
            }
        }
    }

    private fun reset() {
        timer.removeCallbacks(hold)
        timer.removeCallbacks(release)
        val pressedTarget = if (leftDown) target else null
        if (queued) view.removeCallbacks(frame)
        queued = false
        target = null
        mode = Mode.IDLE
        moving = false
        canClick = false
        pendingX = 0f
        pendingY = 0f
        pendingWheel = 0f
        pressedTarget?.send(HidMouseReport.input())
    }

    companion object {
        private const val TAP_MS = 250L
        private const val JOIN_MS = 180L
        private const val HOLD_MS = 400L

        fun forEditor(view: View, info: EditorInfo?): RemoteTouchpad? {
            if (info == null || info.packageName != view.context.packageName) return null
            val options = info.privateImeOptions ?: return null
            val prefix = BluetoothKeyboardActivity.REMOTE_IME_MARKER
            if (!options.startsWith(prefix)) return null
            val marker = options.removePrefix(prefix).substringBefore(',')
            return if (marker.isBlank()) null else RemoteTouchpad(view, marker)
        }
    }
}
