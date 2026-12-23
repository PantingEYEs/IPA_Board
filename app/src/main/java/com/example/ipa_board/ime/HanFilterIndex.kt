package com.example.ipa_board.ime

import java.nio.ByteBuffer

internal data class HanFeatures(
    val radicals: Set<String>,
    val totals: Set<Int>,
    val orders: List<String>,
)

/** Built once off the UI thread. Keep byte offsets into the existing Rime resource instead of
 * retaining a String and collection for every spelling in the dictionary. */
internal class HanFilterIndex(unihan: ByteArray, private val strokes: ByteArray) {
    private val records = ByteBuffer.wrap(unihan)
    private val size = unihan.size / RECORD_SIZE
    private val offsets: LongArray

    init {
        require(size > 0 && unihan.size % RECORD_SIZE == 0)
        val entries = LongArray(strokes.count { it == 10.toByte() } + 1)
        var used = 0
        var start = 0
        for (end in 0..strokes.size) {
            if (end != strokes.size && strokes[end] != 10.toByte()) continue
            val line = strokes.decodeToString(start, end)
            val tab = line.indexOf('\t')
            if (tab > 0 && line.codePointCount(0, tab) == 1 &&
                tab + 1 < line.length && (tab + 1 until line.length).all { line[it] in CODES }) {
                // The suffix is ASCII. Derive its byte offset from the end, including for non-BMP glyphs.
                val offset = end - (line.length - tab - 1)
                entries[used++] = (line.codePointAt(0).toLong() shl 32) or offset.toLong()
            }
            start = end + 1
        }
        require(used > 0)
        offsets = entries.copyOf(used).apply { sort() }
    }

    fun firstHan(text: String): HanFeatures? {
        var pos = 0
        while (pos < text.length) {
            val cp = text.codePointAt(pos)
            pos += Character.charCount(cp)
            var row = lowerBound(size) { records.getInt(it * RECORD_SIZE) >= cp }
            val radicals = mutableSetOf<String>()
            val totals = mutableSetOf<Int>()
            while (row < size && records.getInt(row * RECORD_SIZE) == cp) {
                val radical = records.getInt(row * RECORD_SIZE + 4)
                val count = records.get(row * RECORD_SIZE + 8).toInt() and 255
                if (radical != 0) radicals += String(Character.toChars(radical))
                if (count != 0) totals += count
                row++
            }
            val orders = mutableListOf<String>()
            var i = lowerBound(offsets.size) { (offsets[it] shr 32).toInt() >= cp }
            while (i < offsets.size && (offsets[i] shr 32).toInt() == cp) {
                val start = offsets[i++].toInt()
                var end = start
                while (end < strokes.size && strokes[end] != 10.toByte()) end++
                orders += strokes.decodeToString(start, end)
            }
            // A missing property on the first Han character must never select the next character.
            if (radicals.isNotEmpty() || totals.isNotEmpty() || orders.isNotEmpty() ||
                Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN)
                return HanFeatures(radicals, totals, orders)
        }
        return null
    }

    private inline fun lowerBound(size: Int, atLeast: (Int) -> Boolean): Int {
        var left = 0
        var right = size
        while (left < right) {
            val mid = (left + right) ushr 1
            if (atLeast(mid)) right = mid else left = mid + 1
        }
        return left
    }

    companion object {
        // tools/build_han_filters.py: code point, radical glyph, total strokes.
        private const val RECORD_SIZE = 9
        const val CODES = "hspnz"
        const val SYMBOLS = "一丨丿丶乙"
        fun symbols(prefix: String) = prefix.map { SYMBOLS[CODES.indexOf(it)] }.joinToString("")
    }
}
