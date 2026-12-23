package com.example.ipa_board

import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.test.platform.app.InstrumentationRegistry
import com.example.ipa_board.diagnostics.DiagnosticComponent
import com.example.ipa_board.diagnostics.DiagnosticIssue
import com.example.ipa_board.diagnostics.DiagnosticKind
import com.example.ipa_board.diagnostics.DiagnosticStage
import com.example.ipa_board.diagnostics.DiagnosticStageException
import com.example.ipa_board.ime.*
import com.example.ipa_board.shortcuts.ReplacementRule
import com.example.ipa_board.shortcuts.ReplacementRules
import org.junit.AfterClass
import org.junit.Assert.*
import org.junit.BeforeClass
import org.junit.Test

/** Real native conversion with Luna resources and sessions excluded from the whole deployment. */
class TerraPinyinEngineTest {
    companion object {
        private lateinit var fixture: RimeOwnedFixture
        @BeforeClass @JvmStatic fun setUpNativeRuntime() {
            fixture = RimeOwnedFixture(setOf(PinyinScheme.TERRA))
        }
        @AfterClass @JvmStatic fun tearDownNativeRuntime() { fixture.close() }
    }
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val engine get() = fixture.engine

    private fun policy(conversion: Boolean = true) = EngineQueryPolicy(
        mapOf(EngineFeature.SCRIPT_CONVERSION to conversion),
        pinyinScheme = PinyinScheme.TERRA,
    )

    private fun query(raw: String, conversion: Boolean = true): List<Candidate> {
        engine.configure(policy(conversion))
        return engine.query(raw)
    }

    private fun fullTexts(candidates: List<Candidate>) = candidates.filter { it.consumption == null }.map { it.text }

    @Test fun terraZhuyinAndPredictionWorkWithNoLunaResourcesOrSession() {
        assertTrue(fullTexts(query("niˇhaoˇ")).contains("你好"))
        assertTrue(fullTexts(query("ㄋㄧˇㄏㄠˇ")).contains("你好"))
        val prediction = engine.query("", "谢谢")
        assertTrue("Shared phrase prediction must remain available", prediction.isNotEmpty())
        assertTrue(prediction.all { it.kind == CandidateKind.PREDICTION })
        val deployment = engine.deploymentDirectory
        assertTrue(deployment.canonicalPath.startsWith(fixture.context.noBackupFilesDir.canonicalPath + "/"))
        assertTrue(deployment.walkTopDown().none { it.name.startsWith("luna_") })
        assertTrue(deployment.walkTopDown().any { it.name == "terra_pinyin.schema.yaml" })
        assertTrue(deployment.walkTopDown().any { it.name == "terra_pinyin.dict.yaml" })
        assertTrue(engine.initializedSchemaIds.containsAll(listOf("terra_pinyin", "bopomofo")))
        assertFalse(engine.initializedSchemaIds.contains("luna_pinyin"))
    }

    @Test fun allFourPrimaryToneSymbolsSelectCompatibleSingleToneCharacters() {
        // These four dictionary entries have one pronunciation each: ma1, ma2, ma3, ma4.
        val examples = linkedMapOf("maˉ" to "媽", "maˊ" to "麻", "maˇ" to "馬", "maˋ" to "罵")
        for ((raw, expected) in examples) {
            val texts = fullTexts(query(raw, conversion = false))
            assertTrue("$raw must produce its compatible character: $texts", expected in texts)
            assertTrue("$raw must filter incompatible tones: $texts", (examples.values - expected).none { it in texts })
        }
    }

    @Test fun omittedTonesApostrophesAbbreviationsAndUppercaseStillConvert() {
        for (raw in listOf("nihao", "ni'hao", "niˇhaoˇ", "niˇ'haoˇ", "NIˇHAOˇ")) {
            assertTrue("No greeting for $raw", fullTexts(query(raw)).contains("你好"))
        }
        assertTrue("A supplied first-syllable tone must allow omitted following tone", fullTexts(query("niˇhao")).contains("你好"))
        assertTrue("Upstream initial abbreviation remains usable", query("nˇ").isNotEmpty())
    }

    @Test fun punctuationSurvivesMixedConversionAndNeverSelectsATone() {
        engine.configure(policy())
        fun mixed(raw: String) = MixedCompositionCandidates.query(engine, raw, "", "", false).map { it.text }
        for (mark in "-/<\\;,.>") {
            val raw = "ma$mark"
            assertFalse(engine.acceptsInput(raw))
            val texts = mixed(raw)
            assertTrue(texts.isNotEmpty())
            assertTrue(texts.all { it.endsWith(mark) })
        }
        for (prefix in listOf("/", "(")) assertTrue(prefix + "你好" in mixed(prefix + "nihao"))
        assertTrue("你/好" in mixed("ni/hao"))
        assertTrue("好<" in mixed("haoˇ<"))
        assertTrue("你//好" in mixed("ni//hao"))
        assertFalse("你/好" in fullTexts(query("niˊhao")))
        assertTrue("/你/好" in mixed("/ni/hao"))
        assertTrue("//你/好" in mixed("//ni/hao"))
        assertTrue("你@好.你" in mixed("ni@hao.ni"))
        assertTrue(mixed("https://ni.hao/nihao").any { it.endsWith("://你.好/你好") })
        assertTrue(mixed("C:\\ni\\hao").any { it.endsWith(":\\你\\好") })
        val choices = MixedCompositionCandidates.tones(engine, "/ni/hao", policy())
        assertTrue(choices.getValue('ˇ').candidates.any { it.text == "/你/好" })
    }

    @Test fun fifthToneIsDistinctAndPrefixSelectionConsumesTheAdjacentSeparator() {
        val neutral = fullTexts(query("ma˙"))
        assertEquals(neutral, fullTexts(query("˙ma")))
        assertTrue("neutral readings $neutral", "嗎" in neutral && "媽" !in neutral)
        assertTrue("嗎" in fullTexts(query("ma")))
        for (raw in listOf("niˇ'haoˇ", "niˇhaoˇ", "niˇ˙ma")) {
            val first = query(raw).first { it.text == "你" && it.consumption != null }
            assertEquals(if (raw.endsWith("ma")) "˙ma" else "haoˇ", raw.drop(first.consumption!!.end))
        }
    }

    @Test fun toneProbesUseFullFinalMatchesOnlyAndRespectMixedInputPolicy() {
        engine.configure(policy())
        val options = MixedCompositionCandidates.tones(engine, "123niˇhaoˇ!", policy())
        val fourth = options.getValue('ˋ')
        assertEquals("123niˇhaoˋ!", fourth.raw)
        assertTrue(fourth.candidates.all { it.consumption == null && it.text.startsWith("123") && it.text.endsWith("!") })
        val all = MixedCompositionCandidates.tones(engine, "ma", policy())
        assertEquals(TerraTone.MARKS.toSet(), all.keys)
        assertTrue(all.values.all { it.raw == "ma" })
        assertTrue(all.getValue('˙').candidates.any { it.text == "嗎" })
        // A convertible first segment must not rescue an unsupported reading of the last.
        val last = MixedCompositionCandidates.tones(engine, "ne", policy())
        assertFalse('ˊ' in last)
        assertEquals(last.keys, MixedCompositionCandidates.tones(engine, "ma123ne!", policy()).keys)
        val replacements = ReplacementRules.append(all.getValue('ˇ').candidates,
            listOf(ReplacementRule("tone", "馬", "罵"), ReplacementRule("second", "罵", "再")))
        assertEquals("罵", replacements.last().text)
        assertEquals("tone", replacements.last().replacementId)
        assertTrue(MixedCompositionCandidates.tones(engine, "123ma", EngineQueryPolicy(
            mapOf(EngineFeature.SEGMENTATION to false), PinyinScheme.TERRA)).isEmpty())
    }

    @Test fun simplifiedTraditionalAndLiteralMixedInputRetainTheirContracts() {
        val raw = "hanˋyuˇ"
        val both = query(raw)
        assertTrue(fullTexts(both).contains("漢語"))
        assertTrue(fullTexts(both).contains("汉语"))
        val traditional = query(raw, conversion = false)
        assertTrue(fullTexts(traditional).contains("漢語"))
        assertTrue(traditional.all { it.language == "繁" })

        engine.configure(policy())
        val mixedRaw = "前😀niˇhaoˇ123!"
        val mixed = MixedCompositionCandidates.query(engine, mixedRaw, "", "", supportsPrediction = false)
        assertTrue(mixed.map { it.text }.contains("前😀你好123!"))
        assertTrue(mixed.all { it.text.startsWith("前😀") && it.text.endsWith("123!") })
        assertFalse(engine.acceptsInput(mixedRaw))
    }

    @Test fun purePunctuationAndMalformedToneSpellingDoNotSilentlyLoseSymbols() {
        engine.configure(policy())
        for (raw in listOf("-", "/", "<", "\\", "1/2", "3-2", "<\\")) {
            assertFalse(engine.acceptsInput(raw))
            assertTrue(MixedCompositionCandidates.query(engine, raw, "", "", supportsPrediction = false).isEmpty())
        }
        for (raw in listOf("<hao", "hao<<", "hao//", "https://example.com", "name@example.com")) {
            assertFalse("Invalid whole spelling: $raw", engine.acceptsInput(raw))
            val result = MixedCompositionCandidates.query(engine, raw, "", "", supportsPrediction = false)
            val punctuation = raw.filter { !it.isLetterOrDigit() }
            assertTrue("Literal delimiters must not disappear for $raw: $result", result.all { candidate ->
                candidate.text.filter { !it.isLetterOrDigit() } == punctuation
            })
        }
    }

    @Test fun nativeBatchEnumerationReadsOnceAndLeavesNoPriorComposition() {
        engine.configure(policy())
        val before = fixture.queries.calls.size
        val raw = "niˇhaoˇshiˋjieˋ"
        val results = engine.query(raw)
        val call = fixture.queries.calls.drop(before).single()
        assertEquals("terra_pinyin", call.schema)
        assertEquals(RimePinyinInput(PinyinScheme.TERRA).encode(raw), call.input)
        val packet = requireNotNull(call.packet)
        assertTrue("Read real native candidates", RimeCandidateBatch.decode(packet, call.input.length).isNotEmpty())
        assertTrue(results.any { it.consumption == null })
        assertTrue(results.any { it.consumption != null })
        engine.query("maˇ")
        assertEquals(results, engine.query(raw))
        assertArrayEquals(packet, fixture.queries.calls.last().packet)
    }

    @Test fun wrappedProcessFailuresPropagateUnchangedWithoutPermanentlyDisablingTerra() {
        engine.configure(policy())
        for (kind in listOf(DiagnosticKind.MEMORY, DiagnosticKind.NATIVE_LINK)) {
            val failure = DiagnosticStageException(
                DiagnosticIssue(DiagnosticComponent.RIME, DiagnosticStage.QUERY, kind),
                IllegalStateException("Synthetic process-wide failure"),
            )
            fixture.queries.failNextQuery = failure
            val thrown = assertThrows(DiagnosticStageException::class.java) { engine.query("maˇ") }
            assertSame("Process failures must retain their original diagnostic wrapper", failure, thrown)
            assertTrue("A process failure must not cache Terra as an unavailable schema",
                fullTexts(query("niˇhaoˇ")).contains("你好"))
        }
    }

    @Test fun nativePartialSelectionAndReplacementKeepTheCompleteToneBearingSuffixInBothPreeditModes() {
        val raw = "niˇhaoˇshiˋjieˋ"
        val results = query(raw)
        val partial = requireNotNull(results.firstOrNull { it.text == "你好" && it.consumption != null }) {
            "No native partial greeting: $results"
        }
        assertEquals("shiˋjieˋ", raw.drop(partial.consumption!!.end))
        assertEquals("niˇhaoˇ".length, partial.consumption.end)
        assertTrue(results.any { it.consumption == null })
        results.mapNotNull { it.consumption }.forEach { assertTrue(it.validFor(raw)) }

        for (inline in listOf(false, true)) instrumentation.runOnMainSync {
            val editor = EditText(fixture.context)
            val connection = requireNotNull(editor.onCreateInputConnection(EditorInfo()))
            val controller = CompositionController({ connection }, { _, _ -> }, {}, initialInlineEnabled = inline)
            try {
                controller.input(raw)
                val augmented = ReplacementRules.append(listOf(partial), listOf(ReplacementRule("owned-terra-rule", "你好", "您好")))
                assertEquals(partial.consumption, augmented.last().consumption)
                controller.acceptResults(controller.revision, augmented)
                val previousRevision = controller.revision
                assertTrue(controller.select(augmented.last()))
                assertEquals("shiˋjieˋ", controller.raw)
                assertEquals(controller.raw.length, controller.caret)
                assertEquals(if (inline) "您好shiˋjieˋ" else "您好", editor.text.toString())
                assertFalse(controller.select(augmented.last(), previousRevision))
                if (inline) assertEquals(2, BaseInputConnection.getComposingSpanStart(editor.text))
            } finally { controller.finish() }
        }
    }

    @Test fun deletingAndRestoringToneAtTheCaretUpdatesNativeChoicesAndPreservesRawInput() {
        val thirdTone = query("maˇ", conversion = false)
        val fourthTone = query("maˋ", conversion = false)
        for (inline in listOf(false, true)) instrumentation.runOnMainSync {
            val editor = EditText(fixture.context)
            val connection = requireNotNull(editor.onCreateInputConnection(EditorInfo()))
            val controller = CompositionController({ connection }, { _, _ -> }, {}, initialInlineEnabled = inline)
            try {
                controller.input("maˇ")
                controller.acceptResults(controller.revision, thirdTone)
                val stale = controller.candidates.first { it.text == "馬" }
                val oldRevision = controller.revision
                assertTrue(controller.backspace())
                assertEquals("ma", controller.raw)
                controller.input("ˋ")
                assertEquals("maˋ", controller.raw)
                assertFalse(controller.select(stale, oldRevision))
                controller.acceptResults(controller.revision, fourthTone)
                assertTrue(controller.moveCaret(-1))
                assertEquals(2, controller.caret)
                assertEquals("maˋ", controller.raw)
                assertTrue(controller.moveCaret(1))
                controller.acceptResults(controller.revision, fourthTone)
                assertTrue(controller.select(controller.candidates.first { it.text == "罵" }))
                assertEquals("罵", editor.text.toString())
                assertEquals("", controller.raw)
            } finally { controller.finish() }
        }
    }
}
