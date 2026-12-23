package com.example.ipa_board

import com.example.ipa_board.ime.*
import com.example.ipa_board.ime.CandidateFilter.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class CandidateFiltersTest {
    private companion object {
        val fixtureIndex by lazy {
            val assets = File("src/main/assets")
            HanFilterIndex(assets.resolve("han-filters.bin").readBytes(),
                assets.resolve("engines/rime/stroke.dict.yaml").readBytes())
        }
    }

    @Test fun onlyExplicitLiveConversionBindingsEnableTheirOwnFilters() {
        fun scope(vararg features: EngineFeature) = FilterScope.available("page",
            PageEngineBinding(features.associate { it.key to true }), "ma",
            EngineQueryPolicy(mapOf(EngineFeature.ENGLISH_COMPLETION to false)))
        assertNull(scope(EngineFeature.ENGLISH_COMPLETION, EngineFeature.IPA_CONVERSION))
        val japanese = scope(EngineFeature.JAPANESE_CONVERSION)!!
        assertEquals(setOf(JAPANESE), japanese.kinds)
        val mixed = scope(EngineFeature.JAPANESE_CONVERSION, EngineFeature.ENGLISH_CORRECTION)!!
        assertEquals(setOf(JAPANESE, ENGLISH), mixed.kinds)
        assertEquals(setOf(CandidateKind.CORRECTION), mixed.english)
        assertTrue(scope(EngineFeature.CHINESE_CONVERSION)!!.kinds.containsAll(listOf(SCRIPT, STROKE, TOTAL, RADICAL)))
    }

    @Test fun firstHanUsesCodePointsAndAlternativeSpellings() {
        val first = fixtureIndex.firstHan("🙂/12你好")!!
        assertEquals(setOf("人"), first.radicals)
        assertEquals(setOf(7), first.totals)
        assertTrue(first.orders.containsAll(listOf("pspzzpn", "pspzspn")))
        val ext = fixtureIndex.firstHan("𠀀好")!!
        assertEquals(setOf(2), ext.totals)
        assertTrue("hz" in ext.orders)
        assertNull(fixtureIndex.firstHan("123🚀"))
        assertEquals(setOf(3), fixtureIndex.firstHan("马")!!.totals)
        assertEquals(setOf(10), fixtureIndex.firstHan("馬")!!.totals)
    }

    @Test fun toneReplacesToneAndIntersectsLiveShapePredicatesInEitherOrder() {
        val filters = CandidateFilters().apply { useIndex(fixtureIndex) }
        val mother = Candidate("妈", "简")
        val horse = Candidate("马", "简")
        val rows = listOf(mother)
        fun result() = filters.results({ rows }, rows)
        filters.select(TONE, "ˉ", ToneChoice("ma", rows))
        filters.select(STROKE, "zz")
        assertTrue(result()!!.isEmpty())
        filters.select(TONE, "ˇ", ToneChoice("ma", listOf(Candidate("馬", "繁"), horse)))
        assertEquals(listOf(horse), result())
        filters.select(TOTAL, "3")
        filters.select(RADICAL, "马")
        filters.select(SCRIPT, "简")
        assertEquals(listOf(horse), result())
        filters.select(TONE, null)
        assertTrue(result()!!.isEmpty())
        filters.clear()
        assertNull(result())
    }

    @Test fun sourceChangesAndSwitchingLanguagesNeverLeakOtherEnginesOrLoseSegments() {
        val filters = CandidateFilters().apply { useIndex(fixtureIndex) }
        val segment = Candidate("你好", "繁/简", consumption = CandidateConsumption("nihaoma", 5, "Rime", "p:0"))
        var rows = emptyList<Candidate>()
        filters.select(SCRIPT, "简")
        assertTrue(filters.results({ rows }, rows)!!.isEmpty())
        rows = listOf(segment, Candidate("馬", "繁"))
        assertEquals(listOf(segment), filters.results({ rows }, rows))
        filters.select(RADICAL, "人")
        filters.select(JAPANESE, "漢字")
        assertNull(filters.value(RADICAL))
        val japanese = Candidate("食べる", "日")
        assertEquals(listOf(japanese), filters.results({ assertEquals("JA", it); listOf(japanese) }, rows))
        filters.select(ENGLISH, CandidateKind.CORRECTION.name)
        val correction = Candidate("hello", "EN", kind = CandidateKind.CORRECTION)
        val english = listOf(correction.copy(kind = CandidateKind.COMPLETION), correction)
        assertEquals(listOf(correction), filters.results({ assertEquals("EN", it); english }, rows))
    }

    @Test fun japaneseScriptNeverUsesChineseStrokeData() {
        assertEquals("ひらがな", japaneseScript("あい"))
        assertEquals("カタカナ", japaneseScript("コーヒー"))
        assertEquals("漢字", japaneseScript("お茶"))
        assertEquals("漢字", japaneseScript("𠀀かな"))
        assertNull(japaneseScript("カな"))
        assertNull(japaneseScript("ー"))
    }
}
