package com.example.ipa_board.ime

internal enum class CandidateFilter(val language: String) {
    TONE("ZH"), SCRIPT("ZH"), STROKE("ZH"), RADICAL("ZH"), TOTAL("ZH"),
    JAPANESE("JA"), ENGLISH("EN");

    fun combinesWith(other: CandidateFilter) = this != other && language == "ZH" && other.language == "ZH"
}

internal data class FilterScope(
    val page: String, val raw: String, val policy: EngineQueryPolicy,
    val kinds: Set<CandidateFilter>, val english: Set<CandidateKind>
) {
    companion object {
        fun available(page: String?, binding: PageEngineBinding?, raw: String, policy: EngineQueryPolicy): FilterScope? {
            if (page == null || binding == null || raw.isEmpty()) return null
            fun bound(feature: EngineFeature) = binding.states[feature.key] == true && policy.enabled(feature)
            val english = buildSet {
                if (bound(EngineFeature.ENGLISH_COMPLETION)) {
                    add(CandidateKind.EXACT)
                    add(CandidateKind.COMPLETION)
                }
                if (bound(EngineFeature.ENGLISH_CORRECTION)) add(CandidateKind.CORRECTION)
            }
            val kinds = buildSet {
                if (bound(EngineFeature.CHINESE_CONVERSION)) {
                    if (policy.pinyinScheme == PinyinScheme.TERRA && raw.any { it in 'a'..'z' || it in 'A'..'Z' } &&
                        (policy.enabled(EngineFeature.SEGMENTATION) || TerraTone.encode(raw) != null))
                        add(CandidateFilter.TONE)
                    add(CandidateFilter.SCRIPT)
                    add(CandidateFilter.STROKE)
                    add(CandidateFilter.RADICAL)
                    add(CandidateFilter.TOTAL)
                }
                if (bound(EngineFeature.JAPANESE_CONVERSION)) add(CandidateFilter.JAPANESE)
                if (english.isNotEmpty()) add(CandidateFilter.ENGLISH)
            }
            return if (kinds.isEmpty()) null else FilterScope(page, raw, policy, kinds, english)
        }
    }
}

/** The Japanese categories describe the displayed spelling, not a reading guessed from kanji.
 * Common punctuation and the prolonged sound mark do not turn a kana word into a mixed word. */
internal fun japaneseScript(text: String): String? {
    var hiragana = false
    var katakana = false
    var offset = 0
    while (offset < text.length) {
        val cp = text.codePointAt(offset)
        offset += Character.charCount(cp)
        when (Character.UnicodeScript.of(cp)) {
            Character.UnicodeScript.HAN -> return "漢字"
            Character.UnicodeScript.HIRAGANA -> hiragana = true
            Character.UnicodeScript.KATAKANA -> katakana = true
            else -> Unit
        }
    }
    return when {
        hiragana && !katakana -> "ひらがな"
        katakana && !hiragana -> "カタカナ"
        else -> null
    }
}

/** Only tone supplies its own batch. Re-evaluate every other predicate against live source
 * candidates, including those found only after a tone probe. Never filter appended replacements. */
internal class CandidateFilters {
    private val active = linkedMapOf<CandidateFilter, String>()
    private var toneRows: List<Candidate>? = null
    private val features = mutableMapOf<String, HanFeatures?>()
    var index: HanFilterIndex? = null
        private set
    val language get() = active.keys.firstOrNull()?.language

    fun useIndex(data: HanFilterIndex) {
        index = data
        features.clear()
    }

    fun clear() {
        active.clear()
        features.clear()
        toneRows = null
    }

    fun value(kind: CandidateFilter) = active[kind]

    fun select(kind: CandidateFilter, value: String?, tone: ToneChoice? = null) {
        if (value == null) active.remove(kind)
        else {
            require(kind != CandidateFilter.TONE || tone != null)
            active.keys.removeAll { !kind.combinesWith(it) }
            active[kind] = value
        }
        if (kind == CandidateFilter.TONE || CandidateFilter.TONE !in active) toneRows = tone?.candidates
    }

    fun han(text: String): HanFeatures? {
        val data = index ?: return null
        if (text !in features) features[text] = data.firstHan(text)
        return features[text]
    }

    fun matches(row: Candidate, kind: CandidateFilter, value: String): Boolean = when (kind) {
        CandidateFilter.SCRIPT -> value in row.language.split('/')
        CandidateFilter.STROKE -> han(row.text)?.orders?.any { it.startsWith(value) } == true
        CandidateFilter.RADICAL -> han(row.text)?.radicals?.contains(value) == true
        CandidateFilter.TOTAL -> han(row.text)?.totals?.contains(value.toInt()) == true
        CandidateFilter.JAPANESE -> japaneseScript(row.text) == value
        CandidateFilter.ENGLISH -> row.kind.name == value
        CandidateFilter.TONE -> error("Tone requires a Rime probe")
    }

    /** For a menu row, ignore its own selection so another option can replace it directly. */
    fun matching(source: List<Candidate>, except: CandidateFilter? = null): List<Candidate> {
        val batch = if (except == CandidateFilter.TONE || (except != null && except.language != "ZH"))
            source else toneRows ?: source
        return batch.filter { row ->
            active.all { (kind, value) ->
                kind == CandidateFilter.TONE || kind == except || (except != null && !except.combinesWith(kind)) ||
                    matches(row, kind, value)
            }
        }
    }

    fun results(source: (String) -> List<Candidate>, ranked: List<Candidate>): List<Candidate>? {
        val origin = language ?: return null
        val rows = matching(source(origin))
        if (toneRows != null) return rows
        val order = ranked.mapIndexed { i, row -> row.id to i }.toMap()
        return CandidateRanker.unranked(rows).sortedBy { order[it.id] ?: Int.MAX_VALUE }
    }
}
