package com.example.ipa_board

import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.test.platform.app.InstrumentationRegistry
import com.example.ipa_board.ime.*
import org.junit.Assert.*
import org.junit.Test

class CompositionControllerTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    @Test fun resizeCanReattachThePendingSpanOnlyWhileItsRangeAndContentsStillMatch() {
        instrumentation.runOnMainSync {
            val editor = EditText(instrumentation.targetContext)
            val ic = requireNotNull(editor.onCreateInputConnection(EditorInfo()))
            ic.commitText("前", 1)
            val controller = CompositionController({ ic }, { _, _ -> }, {})
            controller.input("abc")
            val generation = controller.revision
            ic.finishComposingText()
            assertTrue(controller.resumeAfterResize())
            assertEquals("前abc", editor.text.toString())
            assertEquals(1, BaseInputConnection.getComposingSpanStart(editor.text))
            assertEquals(4, BaseInputConnection.getComposingSpanEnd(editor.text))
            assertEquals(generation, controller.revision)
            ic.finishComposingText()
            editor.setSelection(0)
            assertFalse(controller.resumeAfterResize())
            editor.setText("前xyz")
            editor.setSelection(4)
            assertFalse(controller.resumeAfterResize())
            assertEquals("前xyz", editor.text.toString())
            assertEquals(-1, BaseInputConnection.getComposingSpanStart(editor.text))
        }
    }

    @Test fun undefinedSlopePlaceholderDoesNotReplaceComposition() {
        instrumentation.runOnMainSync {
            val editor = EditText(instrumentation.targetContext)
            val ic = requireNotNull(editor.onCreateInputConnection(EditorInfo()))
            val controller = CompositionController({ ic }, { _, _ -> }, {})
            controller.input("90°")
            val placeholder = Candidate("Undefined", "∑", rank = -5)
            controller.updateCandidates(listOf(placeholder))
            val revision = controller.revision
            assertFalse(controller.select(placeholder))
            assertEquals("90°", controller.raw)
            assertEquals("90°", editor.text.toString())
            assertEquals(revision, controller.revision)
        }
    }
    @Test fun mathSelectionRemovesApproximationMarkersFromAllComplexComponentsOnly() {
        instrumentation.runOnMainSync {
            val editor = EditText(instrumentation.targetContext)
            val ic = requireNotNull(editor.onCreateInputConnection(EditorInfo()))
            val controller = CompositionController({ ic }, { _, _ -> }, {})
            controller.input("sqrt(i)")
            val result = Candidate("0.7071…+(0.7071…)i", "∑", rank = -1)
            controller.updateCandidates(listOf(result))
            assertTrue(controller.select(result))
            assertEquals("0.7071+(0.7071)i", controller.raw)
            assertEquals(controller.raw, editor.text.toString())
            controller.input("+1")
            assertTrue(controller.literal())
            assertEquals("0.7071+(0.7071)i+1", editor.text.toString())
            controller.input("a")
            val literal = Candidate("word…", "EN")
            controller.updateCandidates(listOf(literal))
            assertTrue(controller.select(literal))
            assertEquals("0.7071+(0.7071)i+1word…", editor.text.toString())
        }
    }
    @Test fun widthTogglePreservesPendingTextAndCandidatesCommitWithoutAnotherConversion() {
        instrumentation.runOnMainSync {
            val editor = EditText(instrumentation.targetContext)
            val ic = requireNotNull(editor.onCreateInputConnection(EditorInfo()))
            ic.commitText("已有上下文 ", 1)
            var enabled = false
            val queries = mutableListOf<String>()
            val controller = CompositionController({ ic }, { _, raw -> queries += raw }, {},
                transformInput = { if (enabled) CharacterWidthConverter.swap(it) else it })
            val raw = "nihao123,Ａ"
            controller.input(raw)
            assertEquals("已有上下文 $raw", editor.text.toString())
            val old = controller.revision
            val word = Candidate("你好123,Ａ", "简/EN")
            controller.acceptResults(old, listOf(word))
            val queryCount = queries.size
            val caret = editor.selectionStart
            enabled = true
            assertEquals(raw, controller.raw)
            assertEquals(raw, controller.displayText)
            assertEquals(old, controller.revision)
            assertEquals(queryCount, queries.size)
            assertEquals(raw, queries.last())
            assertEquals("已有上下文 $raw", editor.text.toString())
            assertEquals(caret, editor.selectionStart)
            assertEquals("已有上下文 ".length, BaseInputConnection.getComposingSpanStart(editor.text))
            assertEquals("已有上下文 ", controller.beforeCursor)
            assertTrue("A width toggle must not reinterpret this pending candidate", controller.select(word, old))
            assertEquals("已有上下文 你好123,Ａ", editor.text.toString())
            assertEquals(-1, BaseInputConnection.getComposingSpanStart(editor.text))
            controller.input("b")
            assertEquals("ｂ", controller.raw)
            assertEquals("ｂ", queries.last())
            assertEquals("ｂ", controller.displayText)
            enabled = false
            assertTrue(controller.literal())
            assertEquals("已有上下文 你好123,Ａｂ", editor.text.toString())
        }
    }

    @Test fun widthConversionKeepsContextWhenKanaLengthChangesAndConvertsOverflowTextOnce() {
        instrumentation.runOnMainSync {
            val editor = EditText(instrumentation.targetContext)
            val ic = requireNotNull(editor.onCreateInputConnection(EditorInfo()))
            ic.commitText("前文後文", 1)
            editor.setSelection(2)
            val controller = CompositionController({ ic }, { _, _ -> }, {},
                transformInput = CharacterWidthConverter::swap)
            controller.input("ｶﾞ")
            assertEquals("ガ", controller.raw)
            assertEquals("前文ガ後文", editor.text.toString())
            assertEquals("前文", controller.beforeCursor)
            assertEquals("後文", controller.afterCursor)
            val word = Candidate("パ", "日")
            controller.acceptResults(controller.revision, listOf(word))
            assertTrue(controller.select(word))
            assertEquals("前文パ後文", editor.text.toString())
            assertEquals("前文パ", controller.beforeCursor)
            assertEquals("後文", controller.afterCursor)
            controller.input("a")
            controller.input("Ａ".repeat(65))
            assertEquals("前文パａ" + "A".repeat(65) + "後文", editor.text.toString())
            assertEquals("", controller.raw)
            assertEquals(-1, BaseInputConnection.getComposingSpanStart(editor.text))
            controller.input("1１")
            controller.finish()
            assertEquals("前文パａ" + "A".repeat(65) + "１1後文", editor.text.toString())
            assertEquals(-1, BaseInputConnection.getComposingSpanStart(editor.text))
        }
    }

    @Test fun rejectedWidthCommitRetainsOriginalRawForAnUnambiguousRetry() {
        instrumentation.runOnMainSync {
            val committed = mutableListOf<String>()
            var accept = false
            val ic = object : BaseInputConnection(View(instrumentation.targetContext), false) {
                override fun setComposingText(text: CharSequence?, newCursorPosition: Int) = false
                override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                    committed += text.toString()
                    return accept
                }
            }
            var enabled = true
            val controller = CompositionController({ ic }, { _, _ -> }, {},
                transformInput = { if (enabled) CharacterWidthConverter.swap(it) else it })
            controller.input("aＡ😀")
            assertFalse(controller.literal())
            assertEquals("ａA😀", controller.raw)
            enabled = false
            accept = true
            assertTrue(controller.literal())
            assertEquals(listOf("ａA😀", "ａA😀"), committed)
            assertEquals("", controller.raw)
        }
    }

    @Test fun selectedCandidateReplacesComposingTextExactlyOnceAndOldResultsCannotCommit() {
        instrumentation.runOnMainSync {
            val editor = EditText(instrumentation.targetContext)
            val ic = editor.onCreateInputConnection(EditorInfo())!!
            val controller = CompositionController({ ic }, { _, _ -> }, {})
            controller.input("nihao")
            assertEquals("nihao", editor.text.toString())
            val old = controller.revision
            controller.acceptResults(old, listOf(Candidate("你好", "简/繁")))
            assertTrue(controller.select(controller.candidates.single(), old))
            assertEquals("你好", editor.text.toString())
            controller.input("hello")
            controller.acceptResults(old, listOf(Candidate("坏", "简")))
            assertTrue(controller.candidates.isEmpty())
            assertFalse(controller.select(Candidate("你好", "简/繁"), old))
            assertTrue(controller.literal())
            assertEquals("你好hello", editor.text.toString())
        }
    }
    @Test fun backspaceDeletesCompositionBeforeCommittedTextAndSpaceUsesLanguageRule() {
        instrumentation.runOnMainSync {
            val editor = EditText(instrumentation.targetContext)
            val ic = editor.onCreateInputConnection(EditorInfo())!!
            val controller = CompositionController({ ic }, { _, _ -> }, {})
            ic.commitText("IPA ", 1)
            controller.input("ab"); controller.backspace(); controller.backspace()
            assertEquals("IPA ", editor.text.toString())
            assertFalse(controller.backspace())
            controller.input("hello")
            controller.acceptResults(controller.revision, listOf(Candidate("hello", "EN")))
            val englishSpace = controller.space()
            assertTrue(englishSpace.handled)
            assertTrue(englishSpace.insertedSpace)
            assertEquals("IPA hello ", editor.text.toString())
            controller.input("hanyu")
            controller.acceptResults(controller.revision, listOf(Candidate("漢語", "繁")))
            val chineseSpace = controller.space()
            assertTrue(chineseSpace.handled)
            assertFalse(chineseSpace.insertedSpace)
            assertEquals("IPA hello 漢語", editor.text.toString())
        }
    }
    @Test fun movingCursorPreservesCompositionAndTypingUsesItsCaret() {
        instrumentation.runOnMainSync {
            val editor = EditText(instrumentation.targetContext)
            val ic = editor.onCreateInputConnection(EditorInfo())!!
            val controller = CompositionController({ ic }, { _, _ -> }, {})
            controller.input("hello")
            controller.externalSelection(5, 5, 5)
            editor.setSelection(0)
            controller.externalSelection(0, 0, 5)
            assertEquals("hello", controller.raw)
            assertEquals("hello", editor.text.toString())
            controller.input("a")
            assertEquals("ahello", controller.raw)
            assertTrue(controller.literal())
            assertEquals("ahello", editor.text.toString())
        }
    }
    @Test fun editorRejectingCompositionStillAcceptsOneLiteralCommit() {
        instrumentation.runOnMainSync {
            val committed = mutableListOf<String>()
            val ic = object : BaseInputConnection(View(instrumentation.targetContext), false) {
                override fun setComposingText(text: CharSequence?, newCursorPosition: Int) = false
                override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean { committed.add(text.toString()); return true }
            }
            val controller = CompositionController({ ic }, { _, _ -> }, {})
            controller.input("nihao"); controller.literal()
            assertEquals(listOf("nihao"), committed)
        }
    }
    @Test fun predictionUsesCursorContextAndNeverReplacesPreviousWordsOrSelection() {
        instrumentation.runOnMainSync {
            val editor = EditText(instrumentation.targetContext)
            val ic = editor.onCreateInputConnection(EditorInfo())!!
            val controller = CompositionController({ ic }, { _, _ -> }, {})
            ic.commitText("你好 thank ", 1)
            controller.start()
            assertEquals("你好 thank ", controller.beforeCursor)
            val prediction = Candidate("you", "EN", kind = CandidateKind.PREDICTION)
            controller.acceptResults(controller.revision, listOf(prediction))
            assertTrue(controller.select(prediction))
            assertEquals("你好 thank you ", editor.text.toString())
            controller.acceptResults(controller.revision, listOf(prediction))
            val old = controller.revision
            controller.input("hel")
            assertEquals("你好 thank you ", controller.beforeCursor)
            assertFalse(controller.select(prediction, old))
            controller.literal()
            controller.acceptResults(controller.revision, listOf(prediction))
            editor.setSelection(0, 2)
            assertFalse(controller.select(prediction))
            assertEquals("你好 thank you hel", editor.text.toString())
        }
    }
    @Test fun chineseAndJapanesePredictionsInsertWithoutEnglishSpaces() {
        instrumentation.runOnMainSync {
            val editor = EditText(instrumentation.targetContext)
            val ic = editor.onCreateInputConnection(EditorInfo())!!
            val controller = CompositionController({ ic }, { _, _ -> }, {})
            ic.commitText("今天", 1)
            controller.start()
            val chinese = Candidate("天气", "简", kind = CandidateKind.PREDICTION)
            controller.acceptResults(controller.revision, listOf(chinese))
            assertTrue(controller.select(chinese))
            assertEquals("今天天气", editor.text.toString())
            val japanese = Candidate("です", "日", kind = CandidateKind.PREDICTION)
            controller.acceptResults(controller.revision, listOf(japanese))
            assertTrue(controller.select(japanese))
            assertEquals("今天天气です", editor.text.toString())
        }
    }
    @Test fun mixedCandidatePreservesNumbersAndPunctuationOnCommit() {
        instrumentation.runOnMainSync {
            val editor = EditText(instrumentation.targetContext)
            val ic = editor.onCreateInputConnection(EditorInfo())!!
            val controller = CompositionController({ ic }, { _, _ -> }, {})
            controller.input("nihao123,hel!")
            val converted = Candidate("你好123,hello!", "简/EN", kind = CandidateKind.COMPLETION)
            controller.acceptResults(controller.revision, listOf(converted))
            assertTrue(controller.select(converted))
            assertEquals("你好123,hello!", editor.text.toString())
        }
    }
    @Test fun sameWordInNewRevisionCannotBeCommittedFromOldCandidateSnapshot() {
        instrumentation.runOnMainSync {
            val editor = EditText(instrumentation.targetContext)
            val ic = editor.onCreateInputConnection(EditorInfo())!!
            val controller = CompositionController({ ic }, { _, _ -> }, {})
            controller.input("hel")
            val word = Candidate("hello", "EN", kind = CandidateKind.COMPLETION)
            val old = controller.revision
            controller.acceptResults(old, listOf(word))
            controller.input("l")
            controller.acceptResults(controller.revision, listOf(word))
            assertFalse(controller.select(word, old))
            assertEquals("hell", editor.text.toString())
            assertTrue(controller.select(word))
            controller.acceptResults(controller.revision, listOf(Candidate("world", "EN", kind = CandidateKind.PREDICTION)))
            assertTrue(controller.select(controller.candidates.single()))
            assertEquals("hello world ", editor.text.toString())
        }
    }

    @Test fun finishDeactivatesControllerAndStartReactivatesIt() {
        instrumentation.runOnMainSync {
            val editor = EditText(instrumentation.targetContext)
            val ic = editor.onCreateInputConnection(EditorInfo())!!
            val controller = CompositionController({ ic }, { _, _ -> }, {})
            controller.start()
            controller.input("a")
            val candidate = Candidate("a", "EN", kind = CandidateKind.COMPLETION)
            controller.acceptResults(controller.revision, listOf(candidate))
            assertEquals(1, controller.candidates.size)

            controller.finish()
            controller.input("b")
            val candidateB = Candidate("b", "EN", kind = CandidateKind.COMPLETION)
            controller.acceptResults(controller.revision, listOf(candidateB))
            assertTrue("Inactive controller must reject candidate results", controller.candidates.isEmpty())

            controller.start()
            controller.input("c")
            val candidateC = Candidate("c", "EN", kind = CandidateKind.COMPLETION)
            controller.acceptResults(controller.revision, listOf(candidateC))
            assertEquals(1, controller.candidates.size)
            assertEquals("c", controller.candidates.first().text)
        }
    }
}
