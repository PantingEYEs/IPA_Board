package com.example.ipa_board.ime

import android.os.Bundle

/** Full conversions only. Keep probes off the ordinary candidate and semantic ranking channels. */
internal data class ToneChoice(val raw: String, val candidates: List<Candidate>) {
    fun toBundle() = Bundle().apply {
        putString("raw", raw)
        putStringArrayList("text", ArrayList(candidates.map { it.text }))
        putStringArrayList("language", ArrayList(candidates.map { it.language }))
    }

    companion object {
        const val PROBE = "terraToneProbe"

        fun read(bundle: Bundle, original: String) = buildMap {
            for (mark in TerraTone.MARKS) {
                val data = bundle.getBundle(mark.toString()) ?: continue
                val raw = data.getString("raw") ?: continue
                if (raw.length != original.length || raw.filterNot { it in TerraTone.MARKS } !=
                    original.filterNot { it in TerraTone.MARKS }) continue
                val languages = data.getStringArrayList("language") ?: continue
                val texts = data.getStringArrayList("text") ?: continue
                if (texts.isEmpty() || texts.size != languages.size) continue
                put(mark, ToneChoice(raw, texts.mapIndexed { i, text -> Candidate(text, languages[i], i) }))
            }
        }
    }
}
