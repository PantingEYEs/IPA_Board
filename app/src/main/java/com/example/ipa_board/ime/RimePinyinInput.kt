package com.example.ipa_board.ime

import java.util.Locale

/** Each registered spelling owns its syntax; the shared Rime runtime only receives encoded keys. */
internal class RimePinyinInput(scheme: PinyinScheme) {
    private val spelling: Spelling = when (scheme) {
        PinyinScheme.LUNA -> LunaSpelling
        PinyinScheme.TERRA -> TerraSpelling
    }
    val segmentPattern: Regex get() = spelling.segmentPattern
    fun encode(raw: String): String? = spelling.encode(raw)
    fun accepts(raw: String): Boolean = encode(raw) != null

    private interface Spelling {
        val segmentPattern: Regex
        fun encode(raw: String): String?
    }

    /** Retain the compatibility schema's historical quote handling, including incomplete input. */
    private object LunaSpelling : Spelling {
        override val segmentPattern = Regex("[A-Za-z]+(?:'[A-Za-z]+)*")
        override fun encode(raw: String): String? = raw.takeIf {
            it.all { char -> char in 'a'..'z' || char in 'A'..'Z' || char == '\'' }
        }?.lowercase(Locale.ROOT)
    }

    private object TerraSpelling : Spelling {
        // Keep malformed runs intact so a misplaced mark can't silently move to a neighbour.
        override val segmentPattern = Regex("˙?[A-Za-z][A-Za-zˉˊˇˋ˙']*")
        override fun encode(raw: String): String? = TerraTone.encode(raw)
    }
}

/** Only the native spelling sees ASCII tone keys. Each key still occupies one input offset. */
internal object TerraTone {
    const val MARKS = "ˉˊˇˋ˙"
    private const val KEYS = "-/<\\;"
    private fun Char.roman() = this in 'a'..'z' || this in 'A'..'Z'

    fun encode(raw: String): String? {
        if (raw.isEmpty()) return null
        val keys = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val leading = raw[i] == '˙'
            if (leading) i++
            if (i == raw.length || !raw[i].roman()) return null
            while (i < raw.length && raw[i].roman()) keys.append(raw[i++].lowercaseChar())
            if (leading) keys.append(';')
            else if (i < raw.length && raw[i] in MARKS) keys.append(KEYS[MARKS.indexOf(raw[i++])])
            if (i < raw.length && raw[i] == '\'') keys.append(raw[i++])
        }
        return keys.toString()
    }

    /** Return the query spelling and the visible spelling. Only an existing mark is edited. */
    fun retone(raw: String, tone: Char): Pair<String, String> {
        require(tone in MARKS)
        val body = raw.removeSuffix("'")
        val tail = raw.substring(body.length)
        val last = body.indexOfLast { !it.roman() }
        val marked = last >= 0 && (last == body.lastIndex || body[last] == '˙' &&
            (last == 0 || !body[last - 1].roman()))
        val base = if (marked) body.removeRange(last, last + 1) else body
        val query = base + tone + tail
        return query to if (!marked || body[last] == tone) raw else query
    }

    // Avoid splitting unmistakable addresses and absolute paths into Chinese words.
    private val literal = Regex("""[a-zA-Z][\w+.-]*://\S+|[\w.+-]+@[\w.-]+|(?:[\w-]+\.){2,}[a-zA-Z]{2,}(?:/\S*)?|[\w-]+\.(?i:com|org|net|edu|gov|cn|jp|io)\b(?:/\S*)?|(?<!\w)(?:[a-zA-Z]:\\|[/\\]{2}|/[\w.-]+/)\S+""")
    fun segments(raw: String, pattern: Regex): Sequence<MatchResult> {
        val protected = literal.findAll(raw).map { it.range }.toList()
        return pattern.findAll(raw).filter { match -> protected.none { match.range.first in it } }
    }
}
