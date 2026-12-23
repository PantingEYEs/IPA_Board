package com.example.ipa_board

import com.example.ipa_board.ime.*
import org.junit.Assert.*
import org.junit.Test

class RimePinyinInputTest {
    private val terra = RimePinyinInput(PinyinScheme.TERRA)

    @Test fun unicodeMarksAreNativeKeysOnlyInsideTerra() {
        val luna = RimePinyinInput(PinyinScheme.LUNA)
        for ((raw, encoded) in mapOf("maˉ" to "ma-", "maˊ" to "ma/", "maˇ" to "ma<", "maˋ" to "ma\\",
            "ma˙" to "ma;", "˙ma" to "ma;", "NIˇHAOˇ" to "ni<hao<", "niˇ'haoˇ" to "ni<'hao<",
            "niˇ˙ma" to "ni<ma;", "niˇ'" to "ni<'", "hˇ" to "h<")) {
            assertEquals(encoded, terra.encode(raw))
            assertEquals(raw.length, encoded.length)
            assertFalse(luna.accepts(raw))
        }
        for (raw in listOf("", "ni'hao", "'nihao", "nihao'", "ni''hao")) assertTrue(luna.accepts(raw))
        for (mark in "-/<\\;,.>") assertFalse(terra.accepts("ma$mark"))
    }

    @Test fun rejectInvalidTonePositionsAndUnrelatedCharacters() {
        for (raw in listOf("", "˙", "ˇhao", "haoˇˇ", "haoˉˊ", "˙maˋ", "ni3hao3", "1/2", "3-2", "nǐhǎo", "ü", "a:b", "你好"))
            assertNull(raw, terra.encode(raw))
    }

    @Test fun mixedSegmentsTreatAddressesAsOrdinaryText() {
        fun parts(raw: String) = terra.segmentPattern.findAll(raw).map { it.value }.toList()
        assertEquals(listOf("niˇhaoˇ"), parts("中文😀niˇhaoˇ123!"))
        for (raw in listOf("ni//hao", "ni.hao", "ni,hao", "ni/hao"))
            assertEquals(listOf("ni", "hao"), parts(raw))
        for (mark in "-/<\\;,.") assertEquals(listOf("nihao"), parts(mark + "nihao"))
        assertEquals(listOf("https", "example", "com", "path"), parts("https://example.com/path"))
        assertEquals(listOf("person", "example", "com"), parts("person@example.com"))
        assertEquals(listOf("usr", "bin"), parts("/usr/bin"))
        assertEquals(listOf("server", "share"), parts("//server/share"))
        assertEquals(listOf("www", "example", "com"), parts("www.example.com"))
        assertEquals(listOf("C", "path", "file"), parts("C:\\path\\file"))
        for (literal in listOf("1/2", "3-2")) assertTrue(literal, parts(literal).isEmpty())
    }

    @Test fun retoneChangesOnlyAnExplicitFinalMark() {
        assertEquals("niˇhaoˋ" to "niˇhao", TerraTone.retone("niˇhao", 'ˋ'))
        assertEquals("niˇhaoˋ" to "niˇhaoˋ", TerraTone.retone("niˇhaoˇ", 'ˋ'))
        assertEquals("niˇ'maˋ'" to "niˇ'maˋ'", TerraTone.retone("niˇ'˙ma'", 'ˋ'))
        assertEquals("ma˙maˋ" to "ma˙ma", TerraTone.retone("ma˙ma", 'ˋ'))
        assertEquals("ma˙" to "˙ma", TerraTone.retone("˙ma", '˙'))
    }

    @Test fun filtersReplaceTheSameKindAndIntersectOnlyCompatibleKinds() {
        val filters = CandidateFilters()
        val horse = Candidate("馬", "繁")
        val mother = Candidate("媽", "繁")
        filters.select(CandidateFilter.TONE, "ˉ", listOf(mother))
        filters.select(CandidateFilter.TONE, "ˇ", listOf(horse))
        assertEquals(listOf(horse), filters.results())
        filters.select(CandidateFilter.STROKE, "test", listOf(mother))
        assertEquals(emptyList<Candidate>(), filters.results())
        filters.remove(CandidateFilter.TONE)
        assertEquals(listOf(mother), filters.results())
        filters.clear()
        assertNull(filters.results())
    }

    @Test fun toneMenuRequiresExplicitPageConversionAndLiveTerra() {
        val policy = EngineQueryPolicy(pinyinScheme = PinyinScheme.TERRA)
        val feature = EngineFeature.CHINESE_CONVERSION
        val bound = PageEngineBinding(mapOf(feature.key to true))
        assertNotNull(ToneScope.available("page", bound, "ma", policy))
        assertNull(ToneScope.available("page", null, "ma", policy))
        assertNull(ToneScope.available("page", PageEngineBinding(mapOf(EngineFeature.CHINESE_PREDICTION.key to true)), "ma", policy))
        assertNull(ToneScope.available("page", bound, "ma", EngineQueryPolicy()))
        assertNull(ToneScope.available("page", bound, "ma", EngineQueryPolicy(mapOf(feature to false), PinyinScheme.TERRA)))
        assertNull(ToneScope.available("page", bound, "ㄇㄚ", policy))
    }
}
