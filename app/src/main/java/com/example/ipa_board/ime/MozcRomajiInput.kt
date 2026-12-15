package com.example.ipa_board.ime

/** ASCII hyphens in a Romaji spelling are handed to Mozc's native long-vowel rule. */
internal object MozcRomajiInput {
    private const val SPELLING = "[A-Za-z]+(?:['-][A-Za-z]+)*"
    // Preserve the direct path's existing treatment of empty input and apostrophes.
    private val whole = Regex("[A-Za-z']*|$SPELLING[-']?")
    val segmentPattern = Regex("$SPELLING(?:-(?!-))?")

    fun accepts(raw: String): Boolean = whole.matches(raw)
}
