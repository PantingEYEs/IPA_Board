package com.example.ipa_board

import org.json.JSONArray
import org.json.JSONObject

enum class SplitPosition(val fraction: Double) {
    LEFT(0.0), CENTER(0.5), RIGHT(1.0);

    fun mirrored() = when (this) {
        LEFT -> RIGHT
        CENTER -> CENTER
        RIGHT -> LEFT
    }
}

data class SplitSpan(val left: Double, val right: Double) {
    val width get() = right - left
}

/** The anchor is a fraction of the source keyboard; it can lie outside either edge. */
data class SplitCrop(val widthDp: Double, val anchorRatio: Double) {
    init {
        require(validSize(widthDp) && validCoordinate(anchorRatio)) { "Invalid Split crop" }
    }
}

data class SplitLayer(
    val position: SplitPosition = SplitPosition.LEFT,
    val widthDp: Double? = null,
    val crop: SplitCrop? = null,
    val snap: Boolean = true
) {
    init { require(widthDp == null || validSize(widthDp)) { "Invalid Split layer width" } }

    fun cropRange(sourceWidth: Double): SplitSpan {
        require(validSize(sourceWidth))
        val saved = crop ?: return SplitSpan(0.0, sourceWidth)
        val start = sourceWidth * saved.anchorRatio - position.fraction * saved.widthDp
        return SplitSpan(start, start + saved.widthDp)
    }

    fun withCrop(left: Double, right: Double, sourceWidth: Double): SplitLayer {
        require(left.isFinite() && right.isFinite() && validSize(sourceWidth))
        val width = right - left
        return copy(crop = SplitCrop(width, (left + width * position.fraction) / sourceWidth))
    }

    /** Moving the strip changes its alignment, but leaves both handles on the same source keys. */
    fun withPosition(position: SplitPosition, sourceWidth: Double): SplitLayer {
        if (this.position == position || crop == null) return copy(position = position)
        require(validSize(sourceWidth))
        val sourceAnchor = sourceWidth * crop.anchorRatio +
            (position.fraction - this.position.fraction) * crop.widthDp
        return copy(position = position, crop = crop.copy(anchorRatio = sourceAnchor / sourceWidth))
    }

    internal fun toJson() = JSONObject().apply {
        put("position", position.name.lowercase())
        widthDp?.let { put("widthDp", it) }
        crop?.let {
            put("crop", JSONObject().put("widthDp", it.widthDp).put("anchorRatio", it.anchorRatio))
        }
        put("snap", snap)
    }

    companion object {
        internal fun fromJson(obj: JSONObject): SplitLayer {
            val crop = if (obj.has("crop")) obj.getJSONObject("crop").let {
                SplitCrop(it.number("widthDp"), it.number("anchorRatio"))
            } else null
            return SplitLayer(
                position = SplitPosition.valueOf(obj.getString("position").uppercase()),
                widthDp = if (obj.has("widthDp")) obj.number("widthDp") else null,
                crop = crop,
                snap = obj.get("snap") as? Boolean ?: error("Invalid Split snapping option")
            )
        }
    }
}

data class SplitLayoutConfig(
    val enabled: Boolean = false,
    val thresholdDp: Double = 600.0,
    val background: SplitLayer = SplitLayer(SplitPosition.CENTER, snap = false),
    val layers: List<SplitLayer> = listOf(SplitLayer(SplitPosition.LEFT), SplitLayer(SplitPosition.RIGHT)),
    val allowBlankAreaGestures: Boolean = false
) {
    init {
        require(validSize(thresholdDp) && layers.size <= 2 && !background.snap) { "Invalid Split configuration" }
    }

    fun addLayer(): SplitLayoutConfig {
        if (layers.size >= 2) return this
        val position = layers.lastOrNull()?.position?.mirrored() ?: SplitPosition.LEFT
        return copy(layers = layers + SplitLayer(position))
    }

    fun isActive(widthDp: Double) = enabled && widthDp >= thresholdDp

    fun toJson() = JSONObject().apply {
        put("enabled", enabled)
        put("thresholdDp", thresholdDp)
        put("background", background.toJson())
        put("layers", JSONArray().apply { layers.forEach { put(it.toJson()) } })
        if (allowBlankAreaGestures) put("allowBlankAreaGestures", true)
    }

    companion object {
        fun fromJson(obj: JSONObject): SplitLayoutConfig {
            val layers = obj.getJSONArray("layers")
            require(layers.length() <= 2) { "At most two Split keyboard layers are supported" }
            return SplitLayoutConfig(
                enabled = obj.get("enabled") as? Boolean ?: error("Invalid Split enabled option"),
                thresholdDp = obj.number("thresholdDp"),
                background = SplitLayer.fromJson(obj.getJSONObject("background")),
                layers = List(layers.length()) { SplitLayer.fromJson(layers.getJSONObject(it)) },
                allowBlankAreaGestures = if (obj.has("allowBlankAreaGestures")) {
                    obj.get("allowBlankAreaGestures") as? Boolean ?: error("Invalid Split blank area gesture option")
                } else false
            )
        }
    }
}

// Bound externally supplied values to the finite Android drawing coordinate domain. Geometry
// uses Double throughout, so ratio * sourceWidth and weight normalization cannot overflow.
private fun validCoordinate(value: Double) = value.isFinite() && kotlin.math.abs(value) <= Float.MAX_VALUE.toDouble()
private fun validSize(value: Double) = value > 0.0 && validCoordinate(value)
private fun JSONObject.number(key: String): Double =
    (get(key) as? Number)?.toDouble() ?: throw IllegalArgumentException("Invalid Split numeric field: $key")
