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

/** Filters declare compatibility explicitly. A future stroke filter can intersect tone results. */
internal enum class CandidateFilter(val language: String) {
    TONE("ZH"), STROKE("ZH");

    fun combinesWith(other: CandidateFilter) =
        (this == TONE && other == STROKE) || (this == STROKE && other == TONE)
}

/** A selection supplies full conversions. Different filters can only narrow the first set. */
internal class CandidateFilters {
    private data class Selection(val value: String, val candidates: List<Candidate>)
    private val active = linkedMapOf<CandidateFilter, Selection>()

    fun clear() = active.clear()
    fun remove(kind: CandidateFilter) { active.remove(kind) }
    fun value(kind: CandidateFilter) = active[kind]?.value
    fun select(kind: CandidateFilter, value: String, candidates: List<Candidate>) {
        active.keys.removeAll { !kind.combinesWith(it) }
        active[kind] = Selection(value, candidates)
    }

    fun results(): List<Candidate>? = active.values.map { it.candidates }.reduceOrNull { rows, next ->
        val matches = next.mapTo(hashSetOf()) { it.id }
        rows.filter { it.id in matches }
    }
}

internal data class ToneScope(val page: String, val raw: String, val policy: EngineQueryPolicy) {
    companion object {
        fun available(page: String?, binding: PageEngineBinding?, raw: String, policy: EngineQueryPolicy): ToneScope? {
            val feature = EngineFeature.CHINESE_CONVERSION
            if (page == null || binding?.states?.get(feature.key) != true || !policy.enabled(feature) ||
                policy.pinyinScheme != PinyinScheme.TERRA || raw.none { it in 'a'..'z' || it in 'A'..'Z' }) return null
            if (!policy.enabled(EngineFeature.SEGMENTATION) && TerraTone.encode(raw) == null) return null
            return ToneScope(page, raw, policy)
        }
    }
}
