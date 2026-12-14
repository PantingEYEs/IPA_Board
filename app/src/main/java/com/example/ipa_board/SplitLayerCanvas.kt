package com.example.ipa_board

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Source-layer handles use physical keyboard dp. The separate Result strip uses runtime geometry. */
internal class SplitLayerCanvas(
    context: Context,
    private val layout: KeyboardLayout,
    private var config: SplitLayoutConfig,
    private val index: Int,
    private val portraitWidth: Double,
    private val widthMode: Boolean,
    private val change: (SplitLayer) -> Unit,
    private val metrics: (Double, SplitSpan) -> Unit
) : View(context) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var viewportLeft = 0.0
    private var viewportSpan = 0.0
    private var resultKeys = emptyList<SplitKeyRegion>()
    private val rowFractions = buildList {
        add(0.0)
        val total = layout.rows.sumOf { it.heightWeight.toDouble() }
        layout.rows.forEach { add(last() + it.heightWeight / total) }
    }
    private enum class Drag { LEFT, RIGHT, OVERLAPPING_HANDLES, PAN }
    private var drag: Drag? = null
    private var pointer = -1
    private var startX = 0f
    private var startWidth = 0.0
    private var startLeft = 0.0
    private var startCrop = SplitSpan(0.0, 0.0)
    private var moved = false

    private val layer get() = if (index == 0) config.background else config.layers[index - 1]
    private val windowDp get() = width.toDouble() / density
    private val sourceWidth get() = layer.widthDp ?: if (index == 0) windowDp else portraitWidth
    private val sourceLeft: Double
        get() {
            if (index == 0) return (windowDp - sourceWidth) * layer.position.fraction
            val background = config.background
            val backgroundWidth = background.crop?.widthDp ?: background.widthDp ?: windowDp
            return (windowDp - backgroundWidth) * background.position.fraction +
                (backgroundWidth - sourceWidth) * layer.position.fraction
        }
    private val activeBounds get() = if (widthMode) SplitSpan(0.0, sourceWidth) else layer.cropRange(sourceWidth)
    private val canDragLeft get() = !widthMode || layer.position != SplitPosition.LEFT
    private val canDragRight get() = !widthMode || layer.position != SplitPosition.RIGHT
    private val sourceTop get() = min(22f * density, height * .13f)
    private val sourceBottom get() = height * .65f

    init { contentDescription = context.getString(R.string.split_editor_source) }

    fun update(value: SplitLayoutConfig) {
        config = value
        refresh()
    }

    private fun refresh() {
        if (width <= 0) return
        metrics(sourceWidth, layer.cropRange(sourceWidth))
        resultKeys = SplitLayoutGeometry.keys(layout.copy(split = config), windowDp, portraitWidth)
        invalidate()
    }

    fun fit() {
        if (width <= 0) return
        val crop = layer.cropRange(sourceWidth)
        val start = min(0.0, sourceLeft + min(0.0, crop.left))
        val end = max(windowDp, sourceLeft + max(sourceWidth, crop.right))
        val margin = (end - start) * .08
        viewportLeft = start - margin
        viewportSpan = end - start + margin * 2
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // A portrait layout can arrive while the Activity is still requesting landscape.
        // Keep an existing camera for recovery; fit the initial camera to the landscape width.
        if (viewportSpan <= 0 && resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) fit()
        refresh()
    }

    fun saveViewport(bundle: Bundle) {
        bundle.putDouble("split.viewLeft", viewportLeft)
        bundle.putDouble("split.viewSpan", viewportSpan)
    }

    fun restoreViewport(bundle: Bundle?) {
        if (bundle == null) return
        viewportLeft = bundle.getDouble("split.viewLeft")
        viewportSpan = bundle.getDouble("split.viewSpan")
    }

    private fun pixel(world: Double): Float =
        ((world - viewportLeft) / viewportSpan * width).coerceIn(-1e7, 1e7).toFloat()

    private fun rowY(row: Int, top: Float, bottom: Float) =
        (top + (bottom - top) * rowFractions[row]).toFloat()

    private fun fill(canvas: Canvas, l: Float, top: Float, r: Float, bottom: Float, color: Int) {
        paint.color = color
        if (r > l && bottom > top) canvas.drawRect(l, top, r, bottom, paint)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (viewportSpan <= 0 || height == 0) return
        canvas.drawColor(Color.BLACK)
        caption(canvas, R.string.split_editor_source, sourceTop)
        val origin = sourceLeft
        val w = sourceWidth
        fill(canvas, pixel(origin), sourceTop, pixel(origin + w), sourceBottom, 0xff333333.toInt())
        if (index != 0) {
            layout.rows.forEachIndexed { r, row ->
                val edges = SplitLayoutGeometry.rowEdges(row, w)
                row.slots.indices.forEach { c ->
                    key(canvas, pixel(origin + edges[c]), pixel(origin + edges[c + 1]),
                        rowY(r, sourceTop, sourceBottom), rowY(r + 1, sourceTop, sourceBottom), r, c, 0xff454545.toInt())
                }
            }
        }
        val crop = layer.cropRange(w)
        val cropLeft = pixel(origin + crop.left)
        val cropRight = pixel(origin + crop.right)
        fill(canvas, 0f, sourceTop, cropLeft, sourceBottom, 0x90000000.toInt())
        fill(canvas, cropRight, sourceTop, width.toFloat(), sourceBottom, 0x90000000.toInt())
        // Outline the retained strip, even where neither the source nor any keys are present.
        fill(canvas, cropLeft, sourceTop, cropRight, sourceTop + density, Color.LTGRAY)
        fill(canvas, cropLeft, sourceBottom - density, cropRight, sourceBottom, Color.LTGRAY)
        val bounds = activeBounds
        if (canDragLeft) handle(canvas, pixel(origin + bounds.left))
        if (canDragRight) handle(canvas, pixel(origin + bounds.right))
        val previewTop = sourceBottom + min(22f * density, height * .12f)
        caption(canvas, R.string.split_editor_preview, previewTop)
        for (region in resultKeys) {
            val l = (region.left / windowDp * width).toFloat()
            val r = (region.right / windowDp * width).toFloat()
            key(canvas, l, r, rowY(region.row, previewTop, height.toFloat()),
                rowY(region.row + 1, previewTop, height.toFloat()), region.row, region.column,
                if (region.layer == index) 0xff555555.toInt() else 0xff303030.toInt())
        }
    }

    private fun caption(canvas: Canvas, res: Int, baseline: Float) {
        paint.color = Color.LTGRAY
        paint.textSize = min(12f * density, height * .09f)
        paint.textAlign = Paint.Align.LEFT
        canvas.drawText(context.getString(res), 4f * density, baseline - 3f * density, paint)
    }

    private fun key(canvas: Canvas, l: Float, r: Float, t: Float, b: Float, row: Int, column: Int, color: Int) {
        if (r <= 0 || l >= width || r <= l || t >= b) return
        fill(canvas, l + .5f, t + .5f, r - .5f, b - .5f, color)
        val label = layout.rows[row].slots[column].displayText()
        if (label.isEmpty()) return
        canvas.save()
        canvas.clipRect(l, t, r, b)
        paint.color = Color.WHITE
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = min(16f * density, (b - t) * .66f)
        canvas.drawText(label, (l + r) / 2, (t + b - paint.ascent() - paint.descent()) / 2, paint)
        canvas.restore()
    }

    private fun handle(canvas: Canvas, x: Float) {
        fill(canvas, x - density, sourceTop, x + density, sourceBottom, Color.WHITE)
        paint.color = Color.WHITE
        canvas.drawCircle(x, (sourceTop + sourceBottom) / 2, 5.5f * density, paint)
    }

    fun pauseGesture() {
        pointer = -1
        drag = null
        moved = false
        parent?.requestDisallowInterceptTouchEvent(false)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled || viewportSpan <= 0) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (event.y > sourceBottom) return false
                startX = event.x
                startWidth = sourceWidth
                startLeft = viewportLeft
                startCrop = layer.cropRange(startWidth)
                val bounds = activeBounds
                val dl = if (canDragLeft) abs(event.x - pixel(sourceLeft + bounds.left)) else Float.MAX_VALUE
                val dr = if (canDragRight) abs(event.x - pixel(sourceLeft + bounds.right)) else Float.MAX_VALUE
                drag = when {
                    min(dl, dr) > 22f * density -> Drag.PAN
                    canDragLeft && canDragRight && abs(pixel(sourceLeft + bounds.right) -
                        pixel(sourceLeft + bounds.left)) <= slop && max(dl, dr) <= slop -> Drag.OVERLAPPING_HANDLES
                    dl <= dr -> Drag.LEFT
                    else -> Drag.RIGHT
                }
                pointer = event.getPointerId(0)
                moved = false
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                val p = event.findPointerIndex(pointer)
                if (p < 0 || drag == null) return false
                val dx = event.getX(p) - startX
                if (abs(dx) > slop) moved = true
                if (moved) {
                    if (drag == Drag.OVERLAPPING_HANDLES) drag = if (dx < 0f) Drag.LEFT else Drag.RIGHT
                    move(dx.toDouble() / width * viewportSpan)
                }
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    if (!moved) performClick()
                    pauseGesture()
                }
                return true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (event.getPointerId(event.actionIndex) == pointer) pauseGesture()
                return true
            }
            MotionEvent.ACTION_CANCEL -> { pauseGesture(); return true }
        }
        return drag != null
    }

    private fun move(delta: Double) {
        val op = drag ?: return
        if (op == Drag.PAN) {
            viewportLeft = startLeft - delta
            invalidate()
            return
        }
        val left = op == Drag.LEFT
        if (widthMode) {
            val f = layer.position.fraction
            val width = if (left) startWidth - delta / f else startWidth + delta / (1.0 - f)
            if (width.isFinite() && width <= Float.MAX_VALUE.toDouble())
                change(layer.copy(widthDp = max(1.0, width)))
            return
        }
        val edge = if (left) startCrop.left + delta else startCrop.right + delta
        val other = if (left) startCrop.right else startCrop.left
        val position = when {
            index != 0 && layer.snap -> SplitLayoutGeometry.snap(layout, startWidth, edge,
                leftOf = if (left) other else null, rightOf = if (left) null else other)
            left -> min(edge, other - 1.0)
            else -> max(edge, other + 1.0)
        }
        if (position.isFinite() && abs(position - other) in Double.MIN_VALUE..Float.MAX_VALUE.toDouble()) {
            val l = if (left) position else other
            val r = if (left) other else position
            val ratio = (l + (r - l) * layer.position.fraction) / startWidth
            if (abs(ratio) <= Float.MAX_VALUE.toDouble()) change(layer.withCrop(l, r, startWidth))
        }
    }

    override fun performClick(): Boolean { super.performClick(); return true }
}
