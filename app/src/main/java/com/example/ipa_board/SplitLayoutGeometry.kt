package com.example.ipa_board

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

data class SplitKeyRegion(
    val layer: Int, val row: Int, val column: Int, val left: Double, val right: Double
)

/** Horizontal layout in physical (left-to-right) dp. Rows in both layers share vertical bounds. */
object SplitLayoutGeometry {
    fun rowEdges(row: RowLayout, width: Double): List<Double> {
        val total = row.slots.sumOf { it.widthWeight.toDouble() }
        var accumulated = 0.0
        return buildList {
            add(0.0)
            row.slots.forEach { slot ->
                accumulated += slot.widthWeight
                add((accumulated / total) * width)
            }
        }
    }

    /** Nearest legal union-of-rows boundary, including periodic copies outside the source. */
    fun snap(
        layout: KeyboardLayout, sourceWidth: Double, x: Double,
        leftOf: Double? = null, rightOf: Double? = null
    ): Double {
        require(sourceWidth.isFinite() && sourceWidth > 0 && x.isFinite())
        require(leftOf == null || rightOf == null)
        // Clamp to the other handle before choosing periods so crossing it cannot skip the
        // nearest legal boundary. Only adjacent periods can supply a better candidate.
        val bounded = when {
            leftOf != null -> min(x, leftOf)
            rightOf != null -> max(x, rightOf)
            else -> x
        }
        val period = floor(bounded / sourceWidth)
        var best = Double.NaN
        var bestDistance = Double.POSITIVE_INFINITY
        for (row in layout.rows) {
            for (edge in rowEdges(row, sourceWidth)) {
                for (offset in -1..1) {
                    val point = (period + offset) * sourceWidth + edge
                    if (!point.isFinite() || leftOf != null && point >= leftOf ||
                        rightOf != null && point <= rightOf) continue
                    val distance = abs(point - bounded)
                    if (distance < bestDistance || distance == bestDistance && point < best) {
                        bestDistance = distance
                        best = point
                    }
                }
            }
        }
        return best
    }

    /** Callers decide whether to activate Split; editor previews may force it below threshold. */
    fun keys(
        layout: KeyboardLayout, widthDp: Double, portraitWidthDp: Double, oneThirdRule: Boolean = true
    ): List<SplitKeyRegion> {
        if (!widthDp.isFinite() || widthDp <= 0 || !portraitWidthDp.isFinite() || portraitWidthDp <= 0)
            return emptyList()
        val config = layout.split
        val background = config.background
        val backgroundWidth = background.crop?.widthDp ?: background.widthDp ?: widthDp
        val backgroundLeft = (widthDp - backgroundWidth) * background.position.fraction
        val visible = SplitSpan(max(0.0, backgroundLeft), min(widthDp, backgroundLeft + backgroundWidth))
        val result = mutableListOf<SplitKeyRegion>()
        for ((rowIndex, row) in layout.rows.withIndex()) {
            val layers = config.layers.mapIndexed { index, layer ->
                project(row, rowIndex, index + 1, layer, backgroundLeft, backgroundWidth, portraitWidthDp, oneThirdRule)
            }
            val bottom = layers.firstOrNull().orEmpty()
            val top = layers.getOrNull(1).orEmpty()
            if (bottom.isNotEmpty() && top.isNotEmpty()) {
                // After the source crop, each occupied row is contiguous, including unbound keys.
                // Remove its entire upper span. Reflow each surviving side independently; two
                // small pieces with the same column must never combine to pass the threshold.
                val start = bottom.first().left
                val end = bottom.last().right
                if (top.last().right <= start || top.first().left >= end) {
                    result.addAll(bottom)
                } else {
                    result.addAll(fit(bottom, start, min(end, top.first().left), oneThirdRule))
                    result.addAll(fit(bottom, max(start, top.last().right), end, oneThirdRule))
                }
            } else {
                result.addAll(bottom)
            }
            result.addAll(top)
        }
        // Parent/window clipping comes last; it must not stretch an overflowing keyboard.
        return result.mapNotNull { region ->
            val l = max(region.left, visible.left)
            val r = min(region.right, visible.right)
            if (r <= l) null else region.copy(left = l, right = r)
        }.sortedWith(compareBy(SplitKeyRegion::layer, SplitKeyRegion::row, SplitKeyRegion::left))
    }

    private fun project(
        row: RowLayout, rowIndex: Int, layerNumber: Int, layer: SplitLayer,
        backgroundLeft: Double, backgroundWidth: Double, portraitWidth: Double, oneThirdRule: Boolean
    ): List<SplitKeyRegion> {
        val sourceWidth = layer.widthDp ?: portraitWidth
        val crop = layer.cropRange(sourceWidth)
        val left = max(0.0, crop.left)
        val right = min(sourceWidth, crop.right)
        if (right <= left) return emptyList()

        val edges = rowEdges(row, sourceWidth)
        val source = row.slots.indices.map { index ->
            SplitKeyRegion(layerNumber, rowIndex, index, edges[index], edges[index + 1])
        }
        val aligned = backgroundLeft + (backgroundWidth - crop.width) * layer.position.fraction
        return fit(source, left, right, oneThirdRule).map {
            it.copy(left = aligned + (it.left - crop.left), right = aligned + (it.right - crop.left))
        }
    }

    /** Reflow only the portion of a row covered by this uninterrupted visible interval. */
    private fun fit(
        keys: List<SplitKeyRegion>, left: Double, right: Double, oneThirdRule: Boolean
    ): List<SplitKeyRegion> {
        if (right <= left) return emptyList()
        var removed = false
        val pieces = keys.mapNotNull { key ->
            val l = max(left, key.left)
            val r = min(right, key.right)
            if (r <= l) return@mapNotNull null
            val width = key.right - key.left
            val triple = 3.0 * (r - l)
            // Boundary positions may have been translated or reconstructed from anchor ratios.
            // Compare before pixel rounding; account only for floating point edge calculation.
            val tolerance = 8.0 * Math.ulp(max(max(abs(key.left), abs(key.right)), width))
            if (oneThirdRule && triple + tolerance < width) {
                removed = true
                null
            } else key.copy(left = l, right = r)
        }
        if (!removed || pieces.isEmpty()) return pieces
        val total = pieces.sumOf { it.right - it.left }
        var filled = 0.0
        var previous = left
        return pieces.mapIndexed { index, key ->
            filled += key.right - key.left
            val next = if (index == pieces.lastIndex) right else left + (right - left) * (filled / total)
            key.copy(left = previous, right = next).also { previous = next }
        }
    }
}
