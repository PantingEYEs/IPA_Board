package com.example.ipa_board

import android.content.res.Configuration
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test

class SplitLayerEditorTest {
    @Test fun draggingCropUsesVirtualKeyEdgesAndEnablingSnapDoesNotMoveEitherLine() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val context = instrumentation.targetContext.createConfigurationContext(
                Configuration(instrumentation.targetContext.resources.configuration).apply {
                    orientation = Configuration.ORIENTATION_LANDSCAPE
                })
            val row = RowLayout(1f, listOf(KeySlot(1f, "A"), KeySlot(3f, "B")))
            val layout = KeyboardLayout("Crop fixture", listOf(row))
            val original = SplitLayer(widthDp = 200.0, snap = false).withCrop(17.0, 183.0, 200.0)
            var state = SplitLayoutConfig(enabled = true, layers = listOf(original))
            lateinit var canvas: SplitLayerCanvas
            canvas = SplitLayerCanvas(context, layout, state, 1, 200.0, false, { newLayer ->
                state = state.copy(layers = listOf(newLayer))
                canvas.update(state)
            }) { _, _ -> }
            canvas.layout(0, 0, 800, 240)
            // A known camera makes the pointer positions independent of screen density.
            canvas.restoreViewport(Bundle().apply {
                putDouble("split.viewLeft", -100.0)
                putDouble("split.viewSpan", 400.0)
            })
            fun drag(from: Double, to: Double) {
                val down = SystemClock.uptimeMillis()
                for ((action, x) in listOf(MotionEvent.ACTION_DOWN to from,
                    MotionEvent.ACTION_MOVE to to, MotionEvent.ACTION_UP to to)) {
                    val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action,
                        ((x + 100.0) * 2).toFloat(), 70f, 0)
                    try { canvas.dispatchTouchEvent(event) } finally { event.recycle() }
                }
            }
            state = state.copy(layers = listOf(original.copy(snap = true)))
            canvas.update(state)
            assertEquals(SplitSpan(17.0, 183.0), state.layers.single().cropRange(200.0))
            drag(183.0, 256.0)
            assertEquals(SplitSpan(17.0, 250.0), state.layers.single().cropRange(200.0))
            drag(17.0, 213.0)
            assertEquals(SplitSpan(200.0, 250.0), state.layers.single().cropRange(200.0))
        }
    }
}
