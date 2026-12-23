package com.example.ipa_board

import android.R
import android.content.Context
import android.text.InputType
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale

@RunWith(AndroidJUnit4::class)
class KeyboardInputControllerTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private fun key(action: KeyAction) = KeySlot(1f, action = action)
    private fun text(value: String) = KeySlot(1f, value)

    @Test fun widthConversionFollowsShiftButLeavesCtrlCommandsAndPasteActionsIntact() {
        instrumentation.runOnMainSync {
            val connection = RecordingConnection(instrumentation.targetContext)
            var enabled = false
            val controller = KeyboardInputController(transformOutput = { if (enabled) CharacterWidthConverter.swap(it) else it })
            controller.handle(text("aＡ😀"), connection, null)
            assertEquals("aＡ😀", connection.committed.last())
            enabled = true
            controller.handle(key(KeyAction.SHIFT), connection, null)
            assertTrue(controller.handle(text("aＡ😀"), connection, null))
            assertEquals("ＡA😀", connection.committed.last())
            assertEquals(ShiftState.OFF, controller.shiftState)
            val before = connection.committed.toList()
            controller.handle(key(KeyAction.CTRL), connection, null)
            assertTrue(controller.handle(text("z"), connection, null))
            assertKeyPair(connection.events, KeyEvent.KEYCODE_Z, KeyEvent.META_CTRL_ON)
            assertFalse(controller.ctrlEnabled)
            assertTrue(controller.handle(key(KeyAction.PASTE), connection, null))
            assertEquals(R.id.paste, connection.contextActions.last())
            assertEquals("Commands must not be replaced by converted typed text", before, connection.committed)
            controller.handle(text("aＡ😀"), connection, null)
            assertEquals("ａA😀", connection.committed.last())
        }
    }

    private fun withRecordingConnection(test: (KeyboardInputController, RecordingConnection) -> Unit) {
        instrumentation.runOnMainSync {
            test(KeyboardInputController(), RecordingConnection(instrumentation.targetContext))
        }
    }

    @Test fun undoAndRedoUseTheEditorsOwnActionsForDirectAndConfiguredCtrlKeys() = withRecordingConnection { controller, connection ->
        controller.ctrlShortcuts = mapOf("z" to KeyAction.UNDO, "y" to KeyAction.REDO)
        for ((action, letter, contextAction) in listOf(Triple(KeyAction.UNDO, "Z", R.id.undo), Triple(KeyAction.REDO, "Y", R.id.redo))) {
            connection.contextActions.clear()
            assertTrue(controller.handle(key(action), connection, null))
            assertEquals(listOf(contextAction), connection.contextActions)
            assertTrue(connection.events.isEmpty())
            controller.handle(key(KeyAction.SHIFT), connection, null)
            controller.handle(key(KeyAction.CTRL), connection, null)
            assertTrue(controller.handle(text(letter), connection, null))
            assertEquals(listOf(contextAction, contextAction), connection.contextActions)
            assertTrue(connection.events.isEmpty())
            assertTrue(connection.committed.isEmpty())
            assertFalse(controller.ctrlEnabled)
            assertEquals(ShiftState.OFF, controller.shiftState)
        }
    }

    @Test fun historyFallbackSendsOneExactCtrlPairWithoutLettingShiftChangeTheCommand() = withRecordingConnection { controller, connection ->
        connection.acceptContextActions = false
        controller.ctrlShortcuts = mapOf("z" to KeyAction.UNDO, "y" to KeyAction.REDO)
        controller.shiftShortcuts = controller.ctrlShortcuts
        for ((action, letter, code) in listOf(Triple(KeyAction.UNDO, "z", KeyEvent.KEYCODE_Z), Triple(KeyAction.REDO, "y", KeyEvent.KEYCODE_Y))) {
            val contextAction = if (action == KeyAction.UNDO) R.id.undo else R.id.redo
            for (path in listOf("direct", "ctrl", "shift", "execute")) {
                controller.reset()
                connection.contextActions.clear()
                connection.events.clear()
                controller.handle(key(KeyAction.SHIFT), connection, null)
                val handled = when (path) {
                    "direct" -> {
                        controller.handle(key(KeyAction.CTRL), connection, null)
                        controller.handle(key(action), connection, null)
                    }
                    "ctrl" -> {
                        controller.handle(key(KeyAction.CTRL), connection, null)
                        controller.handle(text(letter), connection, null)
                    }
                    "shift" -> controller.handle(text(letter), connection, null)
                    else -> controller.executeAction(action, connection, null,
                        KeyEvent.META_CTRL_ON or KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON)
                }
                assertTrue("$action $path", handled)
                assertEquals(listOf(contextAction), connection.contextActions)
                assertKeyPair(connection.events, code, KeyEvent.META_CTRL_ON)
                assertFalse(controller.ctrlEnabled)
                assertEquals(if (path == "ctrl" || path == "shift") ShiftState.OFF else ShiftState.SINGLE, controller.shiftState)
            }
        }
        assertTrue(connection.committed.isEmpty())
        assertTrue(connection.codePointDeletions.isEmpty())
        assertTrue(connection.surroundingDeletions.isEmpty())
    }

    @Test fun rejectedAndDisconnectedHistoryActionsConsumeCtrlWithoutRepeatingOrCommittingText() = withRecordingConnection { controller, connection ->
        connection.acceptContextActions = false
        connection.acceptEvents = false
        controller.ctrlShortcuts = mapOf("z" to KeyAction.UNDO, "y" to KeyAction.REDO)
        for ((action, letter, code) in listOf(Triple(KeyAction.UNDO, "z", KeyEvent.KEYCODE_Z), Triple(KeyAction.REDO, "y", KeyEvent.KEYCODE_Y))) {
            val contextAction = if (action == KeyAction.UNDO) R.id.undo else R.id.redo
            for (slot in listOf(key(action), text(letter))) {
                controller.reset()
                connection.events.clear()
                connection.contextActions.clear()
                controller.handle(key(KeyAction.SHIFT), connection, null)
                controller.handle(key(KeyAction.CTRL), connection, null)
                assertFalse(controller.handle(slot, connection, null))
                assertEquals(listOf(contextAction), connection.contextActions)
                assertKeyPair(connection.events, code, KeyEvent.META_CTRL_ON)
                assertFalse(controller.ctrlEnabled)
                assertEquals(ShiftState.SINGLE, controller.shiftState)
                connection.events.clear()
                connection.contextActions.clear()
                controller.handle(key(KeyAction.CTRL), null, null)
                assertFalse(controller.handle(slot, null, null))
                assertFalse(controller.ctrlEnabled)
                assertEquals(ShiftState.SINGLE, controller.shiftState)
                assertTrue(connection.events.isEmpty())
                assertTrue(connection.contextActions.isEmpty())
            }
        }
        assertTrue(connection.committed.isEmpty())
    }

    @Test fun undoAndRedoRestoreATestOwnedEditorsNativeHistory() {
        instrumentation.runOnMainSync {
            val editor = EditText(instrumentation.targetContext).apply {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                setText("前後")
                setSelection(1)
            }
            val info = EditorInfo()
            val connection = requireNotNull(editor.onCreateInputConnection(info))
            val controller = KeyboardInputController().apply {
                ctrlShortcuts = mapOf("z" to KeyAction.UNDO, "y" to KeyAction.REDO)
            }
            assertTrue(connection.commitText("合成文本", 1))
            assertEquals("前合成文本後", editor.text.toString())
            controller.handle(key(KeyAction.CTRL), connection, info)
            assertTrue(controller.handle(text("z"), connection, info))
            assertEquals("前後", editor.text.toString())
            controller.handle(key(KeyAction.CTRL), connection, info)
            assertTrue(controller.handle(text("y"), connection, info))
            assertEquals("前合成文本後", editor.text.toString())
            assertTrue(controller.handle(key(KeyAction.UNDO), connection, info))
            assertEquals("前後", editor.text.toString())
            assertTrue(controller.handle(key(KeyAction.REDO), connection, info))
            assertEquals("前合成文本後", editor.text.toString())
        }
    }

    @Test fun singleShiftCapitalizesOneKeyAndTurnsOff() = withRecordingConnection { controller, connection ->
        val previousLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("tr"))
            assertEquals(ShiftState.OFF, controller.shiftState)
            assertTrue(controller.handle(key(KeyAction.SHIFT), connection, null))
            assertEquals(ShiftState.SINGLE, controller.shiftState)
            assertTrue(controller.shiftEnabled)
            controller.handle(text("iɐß"), connection, null)
            assertEquals("IⱯSS", connection.committed.last())
            assertEquals(ShiftState.OFF, controller.shiftState)
            assertFalse(controller.shiftEnabled)
            controller.handle(text("a"), connection, null)
            assertEquals("a", connection.committed.last())
        } finally {
            Locale.setDefault(previousLocale)
        }
    }

    @Test fun doubleShiftActivatesCapsLockUntilTappedThirdTime() = withRecordingConnection { controller, connection ->
        assertTrue(controller.handle(key(KeyAction.SHIFT), connection, null))
        assertEquals(ShiftState.SINGLE, controller.shiftState)
        assertTrue(controller.handle(key(KeyAction.SHIFT), connection, null))
        assertEquals(ShiftState.CAPS_LOCK, controller.shiftState)
        assertTrue(controller.shiftEnabled)
        controller.handle(text("iɐß"), connection, null)
        controller.handle(text("a"), connection, null)
        assertEquals(listOf("IⱯSS", "A"), connection.committed)
        assertEquals(ShiftState.CAPS_LOCK, controller.shiftState)
        assertTrue(controller.shiftEnabled)
        controller.handle(key(KeyAction.SHIFT), connection, null)
        assertEquals(ShiftState.OFF, controller.shiftState)
        assertFalse(controller.shiftEnabled)
        controller.handle(text("b"), connection, null)
        assertEquals("b", connection.committed.last())
    }

    @Test fun unconfiguredCtrlFallsBackToRawShortcutAndClearsLatch() = withRecordingConnection { controller, connection ->
        connection.selectedText = "selected text"
        controller.handle(key(KeyAction.CTRL), connection, null)
        assertTrue(controller.handle(text("a"), connection, null))
        assertFalse(controller.ctrlEnabled)
        assertEquals(R.id.selectAll, connection.contextActions.last())

        controller.handle(text("z"), connection, null)
        assertEquals(listOf("z"), connection.committed)
    }

    @Test fun ctrlSendsHardwareKeyEventForTerminalAndCommandLineControl() = withRecordingConnection { controller, connection ->
        connection.selectedText = null
        for ((character, keyCode) in listOf("c" to KeyEvent.KEYCODE_C, "d" to KeyEvent.KEYCODE_D, "z" to KeyEvent.KEYCODE_Z, "l" to KeyEvent.KEYCODE_L)) {
            connection.events.clear()
            controller.handle(key(KeyAction.CTRL), connection, null)
            assertTrue(controller.handle(text(character), connection, null))
            assertKeyPair(connection.events, keyCode, KeyEvent.META_CTRL_ON)
            assertFalse(controller.ctrlEnabled)
        }
    }

    @Test fun configuredCtrlExecutesBoundActionAndClearsLatch() = withRecordingConnection { controller, connection ->
        connection.selectedText = "selected text"
        controller.ctrlShortcuts = mapOf(
            "a" to KeyAction.SELECT_ALL,
            "c" to KeyAction.COPY,
            "x" to KeyAction.CUT,
            "v" to KeyAction.PASTE
        )
        val actions = listOf("a" to R.id.selectAll, "c" to R.id.copy,
            "x" to R.id.cut, "v" to R.id.paste)
        for ((character, action) in actions) {
            controller.handle(key(KeyAction.CTRL), connection, null)
            assertTrue(controller.handle(text(character), connection, null))
            assertFalse(controller.ctrlEnabled)
            assertEquals(action, connection.contextActions.last())
        }
        controller.handle(text("z"), connection, null)
        assertEquals(listOf("z"), connection.committed)
    }

    @Test fun configuredShiftExecutesBoundActionOrFallsBackToUppercase() = withRecordingConnection { controller, connection ->
        controller.shiftShortcuts = mapOf("h" to KeyAction.HOME)
        controller.handle(key(KeyAction.SHIFT), connection, null)
        assertTrue(controller.handle(text("h"), connection, null))
        assertKeyPair(connection.events, KeyEvent.KEYCODE_MOVE_HOME, KeyEvent.META_SHIFT_ON)

        controller.handle(key(KeyAction.SHIFT), connection, null)
        assertTrue(controller.handle(text("a"), connection, null))
        assertEquals("A", connection.committed.last())
    }

    @Test fun modifiersCanBeCancelledAndResetEvenWithoutInputConnection() = withRecordingConnection { controller, connection ->
        controller.handle(key(KeyAction.CTRL), null, null)
        controller.handle(key(KeyAction.CTRL), null, null)
        assertFalse(controller.ctrlEnabled)
        controller.handle(key(KeyAction.CTRL), null, null)
        assertFalse(controller.handle(text("a"), null, null))
        assertFalse(controller.ctrlEnabled)
        controller.handle(key(KeyAction.SHIFT), connection, null)
        controller.handle(key(KeyAction.CTRL), connection, null)
        controller.reset()
        assertFalse(controller.shiftEnabled)
        assertFalse(controller.ctrlEnabled)
    }

    @Test fun navigationAndTabCarryModifiersWithoutLeavingKeysPressed() = withRecordingConnection { controller, connection ->
        val mappings = listOf(KeyAction.LEFT to KeyEvent.KEYCODE_DPAD_LEFT,
            KeyAction.RIGHT to KeyEvent.KEYCODE_DPAD_RIGHT, KeyAction.UP to KeyEvent.KEYCODE_DPAD_UP,
            KeyAction.DOWN to KeyEvent.KEYCODE_DPAD_DOWN, KeyAction.HOME to KeyEvent.KEYCODE_MOVE_HOME,
            KeyAction.END to KeyEvent.KEYCODE_MOVE_END, KeyAction.TAB to KeyEvent.KEYCODE_TAB)
        controller.handle(key(KeyAction.SHIFT), connection, null)
        controller.handle(key(KeyAction.SHIFT), connection, null)
        for ((action, code) in mappings) {
            connection.events.clear()
            controller.handle(key(KeyAction.CTRL), connection, null)
            assertTrue(controller.handle(key(action), connection, null))
            assertKeyPair(connection.events, code, KeyEvent.META_SHIFT_ON or KeyEvent.META_CTRL_ON)
            assertFalse(controller.ctrlEnabled)
            assertTrue(controller.shiftEnabled)
        }
    }



    @Test fun keyUpIsSentEvenIfEditorRejectsKeyDown() = withRecordingConnection { controller, connection ->
        connection.acceptEvents = false
        assertFalse(controller.handle(key(KeyAction.LEFT), connection, null))
        assertKeyPair(connection.events, KeyEvent.KEYCODE_DPAD_LEFT, 0)
    }

    @Test fun backspaceRemovesSelectionEmojiAndCombiningMarkInRealEditor() {
        instrumentation.runOnMainSync {
            val editor = EditText(instrumentation.targetContext)
            editor.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            val info = EditorInfo()
            val connection = requireNotNull(editor.onCreateInputConnection(info))
            val controller = KeyboardInputController()
            editor.setText("a😀b")
            editor.setSelection(3)
            assertTrue(controller.handle(key(KeyAction.BACKSPACE), connection, info))
            assertEquals("ab", editor.text.toString())
            assertEquals(1, editor.selectionStart)
            editor.setText("a😀b")
            editor.setSelection(1, 3)
            controller.handle(key(KeyAction.BACKSPACE), connection, info)
            assertEquals("ab", editor.text.toString())
            editor.setText("ã")
            editor.setSelection(editor.length())
            controller.handle(key(KeyAction.BACKSPACE), connection, info)
            assertEquals("a", editor.text.toString())
            editor.setSelection(0)
            controller.handle(key(KeyAction.BACKSPACE), connection, info)
            assertEquals("a", editor.text.toString())
        }
    }

    @Test fun backspaceFallbackDeletesCompleteSurrogatePairs() = withRecordingConnection { controller, connection ->
        connection.acceptCodePointDeletion = false
        connection.beforeCursor = "😀"
        assertTrue(controller.handle(key(KeyAction.BACKSPACE), connection, null))
        assertEquals(2 to 0, connection.surroundingDeletions.last())
        connection.beforeCursor = "\uD83D"
        connection.afterCursor = "\uDE00"
        assertTrue(controller.handle(key(KeyAction.BACKSPACE), connection, null))
        assertEquals(1 to 1, connection.surroundingDeletions.last())
        connection.beforeCursor = "ã"
        connection.afterCursor = ""
        assertTrue(controller.handle(key(KeyAction.BACKSPACE), connection, null))
        assertEquals(1 to 0, connection.surroundingDeletions.last())
    }

    @Test fun backspaceSendsDelKeyEventWhenBeforeCursorIsEmptyOrNull() = withRecordingConnection { controller, connection ->
        connection.beforeCursor = ""
        connection.events.clear()
        assertTrue(controller.handle(key(KeyAction.BACKSPACE), connection, null))
        assertKeyPair(connection.events, KeyEvent.KEYCODE_DEL, 0)

        connection.beforeCursor = null
        connection.events.clear()
        assertTrue(controller.handle(key(KeyAction.BACKSPACE), connection, null))
        assertKeyPair(connection.events, KeyEvent.KEYCODE_DEL, 0)
    }

    @Test fun backspaceFallsBackToDelKeyEventWhenDeleteSurroundingTextFails() = withRecordingConnection { controller, connection ->
        connection.acceptCodePointDeletion = false
        connection.acceptSurroundingDeletion = false
        connection.beforeCursor = "a"
        connection.events.clear()
        assertTrue(controller.handle(key(KeyAction.BACKSPACE), connection, null))
        assertKeyPair(connection.events, KeyEvent.KEYCODE_DEL, 0)
    }

    @Test fun ctrlBackspaceUsesUnmodifiedDeleteAtTheCursorBoundaryAndConsumesTheLatch() = withRecordingConnection { controller, connection ->
        connection.beforeCursor = ""
        controller.handle(key(KeyAction.CTRL), connection, null)
        assertTrue(controller.handle(key(KeyAction.BACKSPACE), connection, null))
        assertFalse(controller.ctrlEnabled)
        assertKeyPair(connection.events, KeyEvent.KEYCODE_DEL, 0)
        assertTrue(connection.codePointDeletions.isEmpty())
        assertTrue(connection.surroundingDeletions.isEmpty())
    }

    @Test fun ctrlContinuousBackspaceDeletesOneUnicodeCodePointAndConsumesTheLatch() = withRecordingConnection { controller, connection ->
        connection.beforeCursor = "previous😀"
        controller.handle(key(KeyAction.CTRL), connection, null)
        assertTrue(controller.handle(key(KeyAction.REPEAT_BACKSPACE), connection, null))
        assertFalse(controller.ctrlEnabled)
        assertEquals(listOf(1 to 0), connection.codePointDeletions)
        assertTrue(connection.events.isEmpty())
        assertTrue(connection.surroundingDeletions.isEmpty())
    }

    @Test fun ctrlBindingsToBackspaceActionsUseOrdinaryUnicodeDeletionAndConsumeTheLatch() = withRecordingConnection { controller, connection ->
        connection.beforeCursor = "previous😀"
        controller.ctrlShortcuts = mapOf("b" to KeyAction.BACKSPACE, "r" to KeyAction.REPEAT_BACKSPACE)
        for (character in listOf("b", "r")) {
            connection.events.clear()
            connection.codePointDeletions.clear()
            connection.surroundingDeletions.clear()
            controller.handle(key(KeyAction.CTRL), connection, null)
            assertTrue(controller.handle(text(character), connection, null))
            assertFalse(controller.ctrlEnabled)
            assertEquals(listOf(1 to 0), connection.codePointDeletions)
            assertTrue(connection.events.isEmpty())
            assertTrue(connection.surroundingDeletions.isEmpty())
            assertTrue(connection.committed.isEmpty())
        }
    }

    @Test fun continuousCursorDispatchesReuseDirectionEventsAndNeverDeleteOrCommitText() = withRecordingConnection { controller, connection ->
        val mappings = listOf(KeyAction.REPEAT_LEFT to KeyEvent.KEYCODE_DPAD_LEFT,
            KeyAction.REPEAT_RIGHT to KeyEvent.KEYCODE_DPAD_RIGHT, KeyAction.REPEAT_UP to KeyEvent.KEYCODE_DPAD_UP,
            KeyAction.REPEAT_DOWN to KeyEvent.KEYCODE_DPAD_DOWN)
        controller.handle(key(KeyAction.SHIFT), connection, null)
        controller.handle(key(KeyAction.SHIFT), connection, null)
        for ((action, code) in mappings) {
            connection.events.clear()
            repeat(3) { assertTrue(controller.handle(key(action), connection, null)) }
            assertEquals(6, connection.events.size)
            connection.events.chunked(2).forEach { assertKeyPair(it, code, KeyEvent.META_SHIFT_ON) }
            assertTrue(controller.shiftEnabled)
            connection.events.clear()
            assertTrue(controller.executeAction(action, connection, null, KeyEvent.META_CTRL_ON))
            assertKeyPair(connection.events, code, KeyEvent.META_CTRL_ON)
        }
        assertTrue(connection.committed.isEmpty())
        assertTrue(connection.codePointDeletions.isEmpty())
        assertTrue(connection.surroundingDeletions.isEmpty())
        connection.acceptEvents = false
        assertFalse(controller.handle(key(KeyAction.REPEAT_LEFT), connection, null))
    }

    @Test fun repeatBackspaceDeletesCharactersLikeBackspace() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val editor = EditText(instrumentation.targetContext)
            editor.inputType = InputType.TYPE_CLASS_TEXT
            val info = EditorInfo()
            val connection = requireNotNull(editor.onCreateInputConnection(info))
            val controller = KeyboardInputController()
            editor.setText("hello")
            editor.setSelection(5)
            assertTrue(controller.handle(key(KeyAction.REPEAT_BACKSPACE), connection, info))
            assertEquals("hell", editor.text.toString())
        }
    }

    @Test fun enterHonorsEditorActionAndMultilineNewline() = withRecordingConnection { controller, connection ->
        val info = EditorInfo().apply {
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEARCH
        }
        controller.handle(key(KeyAction.ENTER), connection, info)
        assertEquals(listOf(EditorInfo.IME_ACTION_SEARCH), connection.editorActions)
        info.actionLabel = "Custom"
        info.actionId = 42
        controller.handle(key(KeyAction.ENTER), connection, info)
        assertEquals(42, connection.editorActions.last())
        info.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        info.imeOptions = EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_ENTER_ACTION
        controller.handle(key(KeyAction.ENTER), connection, info)
        assertEquals(listOf("\n"), connection.committed)
        assertEquals(2, connection.editorActions.size)
        controller.handle(key(KeyAction.CTRL), connection, info)
        controller.handle(key(KeyAction.ENTER), connection, info)
        assertKeyPair(connection.events, KeyEvent.KEYCODE_ENTER, KeyEvent.META_CTRL_ON)
    }

    @Test fun oneShotEnterMatchesUnshiftedGoInBrowserAddressField() = withRecordingConnection { controller, connection ->
        // DuckDuckGo 5.299.0 on API 35 requests GO even when the field is used for searches.
        val info = EditorInfo().apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI or
                EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        }
        assertTrue(controller.handle(key(KeyAction.ENTER), connection, info))
        assertEquals(listOf(EditorInfo.IME_ACTION_GO), connection.editorActions)
        connection.editorActions.clear()
        controller.handle(key(KeyAction.SHIFT), connection, info)
        assertTrue(controller.handle(key(KeyAction.ENTER), connection, info))
        assertEquals(listOf(EditorInfo.IME_ACTION_GO), connection.editorActions)
        assertEquals(ShiftState.OFF, controller.shiftState)
        assertTrue(connection.events.isEmpty())
        assertTrue(connection.committed.isEmpty())
    }

    @Test fun oneShotShiftEnterPerformsOneEditorActionAndRestoresLowercase() = withRecordingConnection { controller, connection ->
        val info = EditorInfo().apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            imeOptions = EditorInfo.IME_ACTION_SEARCH
        }
        controller.handle(key(KeyAction.SHIFT), connection, info)
        assertTrue(controller.handle(key(KeyAction.ENTER), connection, info))
        assertEquals(ShiftState.OFF, controller.shiftState)
        assertTrue(controller.handle(text("a"), connection, info))
        info.actionLabel = "Custom"
        info.actionId = 42
        controller.handle(key(KeyAction.SHIFT), connection, info)
        assertTrue(controller.handle(key(KeyAction.ENTER), connection, info))
        assertEquals(ShiftState.OFF, controller.shiftState)
        assertEquals(listOf(EditorInfo.IME_ACTION_SEARCH, 42), connection.editorActions)
        assertEquals(listOf("a"), connection.committed)
        assertTrue(connection.events.isEmpty())
    }

    @Test fun oneShotShiftEnterPreservesNewlineAndPlainKeyFallback() = withRecordingConnection { controller, connection ->
        val info = EditorInfo().apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_ENTER_ACTION
        }
        controller.handle(key(KeyAction.SHIFT), connection, info)
        assertTrue(controller.handle(key(KeyAction.ENTER), connection, info))
        assertEquals(ShiftState.OFF, controller.shiftState)
        controller.handle(key(KeyAction.SHIFT), connection, null)
        assertTrue(controller.handle(key(KeyAction.ENTER), connection, null))
        assertEquals(ShiftState.OFF, controller.shiftState)
        assertEquals(listOf("\n"), connection.committed)
        assertTrue(connection.editorActions.isEmpty())
        assertKeyPair(connection.events, KeyEvent.KEYCODE_ENTER, 0)
    }

    @Test fun rejectedSearchDoesNotRetryOrConsumeShift() = withRecordingConnection { controller, connection ->
        val info = EditorInfo().apply { imeOptions = EditorInfo.IME_ACTION_SEARCH }
        connection.acceptEditorActions = false
        controller.handle(key(KeyAction.SHIFT), connection, info)
        assertFalse(controller.handle(key(KeyAction.ENTER), connection, info))
        assertEquals(ShiftState.SINGLE, controller.shiftState)
        assertEquals(listOf(EditorInfo.IME_ACTION_SEARCH), connection.editorActions)
        assertTrue(connection.events.isEmpty())
        assertTrue(connection.committed.isEmpty())
    }

    @Test fun lockedShiftCtrlAndExplicitEnterShortcutsKeepModifiers() = withRecordingConnection { controller, connection ->
        val info = EditorInfo().apply { imeOptions = EditorInfo.IME_ACTION_SEARCH }
        repeat(2) { controller.handle(key(KeyAction.SHIFT), connection, info) }
        assertTrue(controller.handle(key(KeyAction.ENTER), connection, info))
        assertKeyPair(connection.events, KeyEvent.KEYCODE_ENTER, KeyEvent.META_SHIFT_ON)
        assertEquals(ShiftState.CAPS_LOCK, controller.shiftState)

        controller.reset()
        connection.events.clear()
        controller.handle(key(KeyAction.SHIFT), connection, info)
        controller.handle(key(KeyAction.CTRL), connection, info)
        assertTrue(controller.handle(key(KeyAction.ENTER), connection, info))
        assertKeyPair(connection.events, KeyEvent.KEYCODE_ENTER, KeyEvent.META_CTRL_ON or KeyEvent.META_SHIFT_ON)
        assertEquals(ShiftState.SINGLE, controller.shiftState)

        connection.events.clear()
        controller.shiftShortcuts = mapOf("e" to KeyAction.ENTER)
        assertTrue(controller.handle(text("e"), connection, info))
        assertKeyPair(connection.events, KeyEvent.KEYCODE_ENTER, KeyEvent.META_SHIFT_ON)
        assertEquals(ShiftState.OFF, controller.shiftState)
        assertTrue(connection.editorActions.isEmpty())
        assertTrue(connection.committed.isEmpty())
    }

    private fun assertKeyPair(events: List<KeyEvent>, keyCode: Int, metaState: Int) {
        assertEquals(2, events.size)
        assertEquals(KeyEvent.ACTION_DOWN, events[0].action)
        assertEquals(KeyEvent.ACTION_UP, events[1].action)
        for (event in events) {
            assertEquals(keyCode, event.keyCode)
            assertEquals(metaState, event.metaState)
            assertEquals(KeyCharacterMap.VIRTUAL_KEYBOARD, event.deviceId)
            assertEquals(InputDevice.SOURCE_KEYBOARD, event.source)
            assertEquals(KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE, event.flags)
            assertEquals(events[0].downTime, event.downTime)
        }
    }

    private class RecordingConnection(context: Context) : BaseInputConnection(View(context), true) {
        val committed = mutableListOf<String>()
        val events = mutableListOf<KeyEvent>()
        val contextActions = mutableListOf<Int>()
        val editorActions = mutableListOf<Int>()
        val codePointDeletions = mutableListOf<Pair<Int, Int>>()
        val surroundingDeletions = mutableListOf<Pair<Int, Int>>()
        var acceptContextActions = true
        var acceptEditorActions = true
        var acceptEvents = true
        var acceptCodePointDeletion = true
        var acceptSurroundingDeletion = true
        var beforeCursor: CharSequence? = ""
        var afterCursor: CharSequence? = ""
        var selectedText: CharSequence? = null

        override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
            committed += text.toString()
            return true
        }
        override fun sendKeyEvent(event: KeyEvent): Boolean {
            events += event
            return acceptEvents
        }
        override fun performContextMenuAction(id: Int): Boolean {
            contextActions += id
            return acceptContextActions
        }
        override fun performEditorAction(editorAction: Int): Boolean {
            editorActions += editorAction
            return acceptEditorActions
        }
        override fun getSelectedText(flags: Int): CharSequence? = selectedText
        override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence? = beforeCursor
        override fun getTextAfterCursor(n: Int, flags: Int): CharSequence? = afterCursor
        override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean {
            codePointDeletions += beforeLength to afterLength
            return acceptCodePointDeletion
        }
        override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
            surroundingDeletions += beforeLength to afterLength
            return acceptSurroundingDeletion
        }
    }
}
