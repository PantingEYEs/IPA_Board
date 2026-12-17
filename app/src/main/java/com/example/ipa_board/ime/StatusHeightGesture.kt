package com.example.ipa_board.ime

import android.content.Context
import android.os.SystemClock
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ViewConfiguration
import kotlin.math.abs
import kotlin.math.roundToInt

/** A confirmed single tap clicks the title. The second touch owns the resize gesture. */
internal class StatusHeightGesture(
    context: Context,
    private val currentHeight: () -> Int,
    private val resize: (Int?) -> Unit,
    private val click: () -> Unit
) {
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var startX = 0f
    private var startY = 0f
    private var startHeight = 0
    private var moved = false
    private var resizing = false
    private val detector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(event: MotionEvent) = true

        override fun onSingleTapConfirmed(event: MotionEvent): Boolean {
            click()
            return true
        }

        override fun onDoubleTapEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = event.rawX
                    startY = event.rawY
                    startHeight = currentHeight()
                    moved = false
                    resizing = false
                }
                MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                    // Raw coordinates stay stable as the bottom-anchored IME window moves.
                    val deltaY = startY - event.rawY
                    resizing = resizing || abs(deltaY) > slop
                    moved = moved || resizing || abs(event.rawX - startX) > slop
                    if (resizing) resize(startHeight + deltaY.roundToInt())
                    else if (!moved && event.actionMasked == MotionEvent.ACTION_UP) resize(null)
                }
            }
            return true
        }
    }).apply { setIsLongpressEnabled(false) }

    fun touch(event: MotionEvent) {
        if (event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) cancel()
        else detector.onTouchEvent(event)
    }

    fun cancel() {
        val now = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
        try {
            detector.onTouchEvent(event)
        } finally {
            event.recycle()
        }
    }
}
