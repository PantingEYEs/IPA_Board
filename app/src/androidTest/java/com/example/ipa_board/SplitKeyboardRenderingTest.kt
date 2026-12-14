package com.example.ipa_board

import android.graphics.Color
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import androidx.test.core.app.ActivityScenario
import android.widget.LinearLayout
import androidx.test.platform.app.InstrumentationRegistry
import com.example.ipa_board.ime.Candidate
import com.example.ipa_board.ime.ImeChromeView
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt

class SplitKeyboardRenderingTest {
    private fun measure(view: View, width: Int, height: Int) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, width, height)
    }

    private fun tap(view: View, x: Int) {
        val now = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(now, now, action, x.toFloat(), 10f, 0)
            try { view.dispatchTouchEvent(event) } finally { event.recycle() }
        }
    }

    @Test fun clippedViewsMatchPhysicalHitBoundsAndBlankUpperKeysDoNotPassThrough() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val context = instrumentation.targetContext
            val host = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
            }
            val row = RowLayout(1f, listOf(
                KeySlot(1f, "a", multifunctionMode = MultifunctionMode.POPUP),
                KeySlot(1f, "", multifunctionMode = MultifunctionMode.POPUP)
            ))
            val split = SplitLayoutConfig(enabled = true, thresholdDp = 150.0, layers = listOf(
                SplitLayer(SplitPosition.LEFT, widthDp = 120.0),
                SplitLayer(SplitPosition.CENTER, widthDp = 80.0).withCrop(40.0, 80.0, 80.0)
            ))
            val layout = KeyboardLayout("Overlap", listOf(row), split = split)
            val clicks = mutableListOf<Int>()
            for (showGrid in listOf(true, false)) {
                clicks.clear()
                // Miniature is measured in pixels; geometry and threshold use the target width.
                KeyboardRenderer.render(context, host, layout, 60, Color.WHITE, showGrid = showGrid,
                    splitReferenceWidthDp = 190f) { _, column, _ -> clicks += column }
                measure(host, 380, 60)
                val keys = host.getChildAt(0) as ViewGroup
                assertEquals(2, keys.childCount)
                val lower = keys.getChildAt(0)
                val upper = keys.getChildAt(1)
                assertEquals(0 to 150, lower.left to lower.right)
                assertEquals(150 to 230, upper.left to upper.right)
                assertEquals("Row 1, key 2: unassigned", upper.contentDescription)
                // The two lower remnants of key 2 were tested independently. Only the left
                // side contained a surviving neighbour; the right-hand gap stays empty.
                for (x in listOf(1, 149, 150, 229, 230, 239, 379)) tap(host, x)
                assertEquals(listOf(0, 0, 1, 1), clicks)
            }
            // The page's ordinary binding editor must continue to expose all original keys.
            KeyboardRenderer.render(context, host, layout, 60, Color.WHITE, useSplit = false)
            measure(host, 380, 60)
            val ordinary = host.getChildAt(0) as ViewGroup
            assertEquals(2, ordinary.childCount)
            assertEquals(190, ordinary.getChildAt(0).width)
            assertEquals(190, ordinary.getChildAt(1).width)
        }
    }

    @Test fun resizingAnAttachedSplitKeyStopsItsRepeatAndDismissesItsPreview() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val repeats = AtomicInteger()
        val taps = AtomicInteger()
        val repeated = CountDownLatch(2)
        lateinit var host: LinearLayout
        lateinit var first: KeyPreviewFrameLayout
        lateinit var down: MotionEvent
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val density = activity.resources.displayMetrics.density
                val root = FrameLayout(activity)
                host = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
                root.addView(host, FrameLayout.LayoutParams((200 * density).toInt(), 100, android.view.Gravity.CENTER))
                activity.setContentView(root)
                val page = KeyboardLayout("Hold", listOf(RowLayout(1f, listOf(
                    KeySlot(1f, "a", longPressAction = KeyAction.REPEAT_BACKSPACE)))),
                    split = SplitLayoutConfig(enabled = true, thresholdDp = 150.0, layers = listOf(SplitLayer())))
                KeyboardRenderer.render(activity, host, page, 100, Color.WHITE, showKeyPreview = true,
                    onKeyLongItemClick = { _, _, _, _ -> repeats.incrementAndGet(); repeated.countDown() },
                    onKeyClick = { _, _, _ -> taps.incrementAndGet() })
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity {
                first = (host.getChildAt(0) as ViewGroup).getChildAt(0) as KeyPreviewFrameLayout
                val now = SystemClock.uptimeMillis()
                down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 12f, 12f, 0)
                assertTrue(host.dispatchTouchEvent(down))
            }
            try {
                assertTrue("The attached Split key must repeat before resizing", repeated.await(4, TimeUnit.SECONDS))
                scenario.onActivity { activity ->
                    assertTrue(first.repeatingHold)
                    assertNotNull(first.visiblePopupContent)
                    host.layoutParams = host.layoutParams.apply { width = (100 * activity.resources.displayMetrics.density).toInt() }
                }
                instrumentation.waitForIdleSync()
                val after = repeats.get()
                scenario.onActivity {
                    assertFalse(first.isAttachedToWindow)
                    assertNull(first.visiblePopupContent)
                    assertFalse(first.repeatingHold)
                    val up = MotionEvent.obtain(down).apply { action = MotionEvent.ACTION_UP }
                    try { host.dispatchTouchEvent(up) } finally { up.recycle() }
                }
                // Observe several 50 ms repeat ticks after the geometry change.
                SystemClock.sleep(180)
                assertEquals(after, repeats.get())
                assertEquals(0, taps.get())
            } finally {
                down.recycle()
            }
        }
    }

    @Test fun pointerLocationTracksTouchesThatStartBetweenSplitKeys() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val context = instrumentation.targetContext
            val parent = FrameLayout(context)
            val chrome = ImeChromeView(context)
            parent.addView(chrome, FrameLayout.LayoutParams(-1, -1))
            val page = KeyboardLayout("Pointer Location", listOf(RowLayout(1f, listOf(KeySlot(1f, "a")))),
                split = SplitLayoutConfig(enabled = true, layers = listOf(
                    SplitLayer(SplitPosition.LEFT, widthDp = 200.0),
                    SplitLayer(SplitPosition.RIGHT, widthDp = 200.0))))
            var taps = 0
            KeyboardRenderer.render(context, chrome.keyboardHost, page, 100, Color.WHITE, showKeyPreview = true,
                splitReferenceWidthDp = 800f) { _, _, _ -> taps++ }
            measure(parent, 800, 500)
            val y = (chrome.keyboardHost.top + (chrome.keyboardHost.parent as View).top + 40).toFloat()

            fun send(down: Long, action: Int, x: Float): Boolean {
                val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0)
                return try { parent.dispatchTouchEvent(event) } finally { event.recycle() }
            }

            val disabled = SystemClock.uptimeMillis()
            assertFalse(send(disabled, MotionEvent.ACTION_DOWN, 400f))
            assertTrue(chrome.currentPointers.isEmpty())
            chrome.showPointerLocation = true

            val drag = SystemClock.uptimeMillis()
            // Use the parent dispatcher so MOVE/UP reach the chrome only if it accepts DOWN.
            assertTrue(send(drag, MotionEvent.ACTION_DOWN, 400f))
            assertTrue(send(drag, MotionEvent.ACTION_MOVE, 150f))
            assertEquals(150f, chrome.currentPointers.getValue(0).x, 0f)
            val bounds = RectF()
            chrome.pointerPaths.getValue(0).computeBounds(bounds, true)
            assertEquals(150f, bounds.left, 0f)
            assertEquals(400f, bounds.right, 0f)
            assertTrue(send(drag, MotionEvent.ACTION_UP, 150f))
            assertTrue(chrome.currentPointers.isEmpty())
            assertFalse(chrome.pointerPaths.getValue(0).isEmpty)
            assertEquals(0, taps)

            // Visible keys still receive their own taps while Pointer Location is enabled.
            val tap = SystemClock.uptimeMillis()
            assertTrue(send(tap, MotionEvent.ACTION_DOWN, 150f))
            assertTrue(send(tap, MotionEvent.ACTION_UP, 150f))
            assertEquals(1, taps)
            assertTrue(chrome.currentPointers.isEmpty())
        }
    }

    @Test fun resizingAcrossThresholdKeepsTheCandidateAndToolbarWithZeroLayers() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val context = instrumentation.targetContext
            val chrome = ImeChromeView(context)
            val density = context.resources.displayMetrics.density
            val page = KeyboardLayout("Empty on wide windows", listOf(RowLayout(1f, listOf(KeySlot(1f, "x")))),
                split = SplitLayoutConfig(enabled = true, thresholdDp = 600.0, layers = emptyList()))
            KeyboardRenderer.render(context, chrome.keyboardHost, page, 90, Color.WHITE)
            val result = Candidate("result", "test")
            var selected: Pair<Candidate, Long>? = null
            chrome.onCandidate = { candidate, generation -> selected = candidate to generation }
            chrome.render("input", listOf(result), "composing", 31)
            val matches = ArrayList<View>()
            chrome.findViewsWithText(matches, result.text, View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION)
            val button = matches.single() as Button
            val toolbar = chrome.multifunctionBar
            for (widthDp in listOf(400, 800, 400)) {
                val width = (widthDp * density).toInt()
                measure(chrome, width, (250 * density).toInt())
                val row = chrome.keyboardHost.getChildAt(0) as ViewGroup
                assertEquals(if (widthDp == 800) 0 else 1, row.childCount)
                assertEquals(if (widthDp == 800) (48 * density).toInt() else width, button.minWidth)
                assertEquals(width, toolbar.width)
                assertEquals("composing", chrome.status.text.toString())
            }
            button.performClick()
            assertEquals(result to 31L, selected)
        }
    }

    @Test fun blankGesturesRouteFromEitherSideOrTheMiddleOnlyWhileSplitIsActiveAndAllowed() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val context = instrumentation.targetContext
            val parent = FrameLayout(context)
            val chrome = ImeChromeView(context)
            parent.addView(chrome)
            val density = context.resources.displayMetrics.density
            fun px(dp: Int) = (dp * density).roundToInt()
            val config = SplitLayoutConfig(enabled = true,
                background = SplitLayer(SplitPosition.CENTER, widthDp = 600.0, snap = false),
                layers = listOf(SplitLayer(SplitPosition.LEFT, widthDp = 200.0),
                    SplitLayer(SplitPosition.RIGHT, widthDp = 200.0)))
            val page = KeyboardLayout("Blank touch", listOf(RowLayout(1f, listOf(KeySlot(1f, "a")))))
            val events = mutableListOf<Pair<Int, Float>>()
            val handler: (MotionEvent) -> Unit = { events += it.actionMasked to it.x }
            chrome.onSplitBlankAreaGesture = handler
            var taps = 0
            fun render(setting: SplitLayoutConfig, widthDp: Int = 800) {
                chrome.setSplitLayout(setting)
                KeyboardRenderer.render(context, chrome.keyboardHost, page.copy(split = setting), px(100), Color.WHITE,
                    showKeyPreview = true) { _, _, _ -> taps++ }
                measure(parent, px(widthDp), px(300))
            }
            fun send(down: Long, action: Int, xDp: Int, yDp: Int = 30): Boolean {
                val body = chrome.keyboardHost.parent as View
                val y = body.top + chrome.keyboardHost.top + px(yDp)
                val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, px(xDp).toFloat(), y.toFloat(), 0)
                return try { parent.dispatchTouchEvent(event) } finally { event.recycle() }
            }
            fun dragFrom(start: Int) {
                val down = SystemClock.uptimeMillis()
                assertTrue(send(down, MotionEvent.ACTION_DOWN, start))
                assertTrue(send(down, MotionEvent.ACTION_MOVE, 170))
                assertEquals(px(170).toFloat(), chrome.currentPointers.getValue(0).x, 0f)
                assertTrue(send(down, MotionEvent.ACTION_UP, 170))
                assertTrue(chrome.currentPointers.isEmpty())
                assertFalse(chrome.pointerPaths.getValue(0).isEmpty)
                assertEquals(0, taps)
            }

            chrome.showPointerLocation = true
            render(config)
            dragFrom(50)
            assertTrue(events.isEmpty())
            val allowed = config.copy(allowBlankAreaGestures = true)
            render(allowed)
            for (start in listOf(50, 400, 750)) {
                events.clear()
                dragFrom(start)
                assertEquals(listOf(MotionEvent.ACTION_DOWN to px(start).toFloat(),
                    MotionEvent.ACTION_MOVE to px(170).toFloat(), MotionEvent.ACTION_UP to px(170).toFloat()), events)
            }

            events.clear()
            chrome.onSplitBlankAreaGesture = null
            dragFrom(750)
            assertTrue(events.isEmpty())
            chrome.onSplitBlankAreaGesture = handler
            chrome.showPointerLocation = false
            val touch = SystemClock.uptimeMillis()
            assertTrue(send(touch, MotionEvent.ACTION_DOWN, 750))
            assertTrue(send(touch, MotionEvent.ACTION_MOVE, 170))
            assertTrue(send(touch, MotionEvent.ACTION_UP, 170))
            assertEquals(listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP), events.map { it.first })
            assertTrue(chrome.pointerPaths.isEmpty())

            events.clear()
            val key = SystemClock.uptimeMillis()
            assertTrue(send(key, MotionEvent.ACTION_DOWN, 170))
            assertTrue(send(key, MotionEvent.ACTION_UP, 170))
            assertEquals(1, taps)
            assertTrue(events.isEmpty())

            val interrupted = SystemClock.uptimeMillis()
            assertTrue(send(interrupted, MotionEvent.ACTION_DOWN, 50))
            render(allowed, widthDp = 500)
            send(interrupted, MotionEvent.ACTION_UP, 170)
            assertEquals(listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_CANCEL), events.map { it.first })
            assertEquals(1, taps)

            // The area below the only row stays blank below the Split threshold.
            assertFalse(send(SystemClock.uptimeMillis(), MotionEvent.ACTION_DOWN, 50, yDp = 130))
            assertEquals(2, events.size)
        }
    }
}
