package com.example.ipa_board

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.ipa_board.lan.PopupWebEditor
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** JSON and isolated page persistence contracts. */
@RunWith(AndroidJUnit4::class)
class PopupConfigurationPersistenceTest {
    @Test fun webEditorSavesOnlyPopupGeometryAndRejectsConflictingPageChanges() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val groupState = PageGroupTestState(context)
        val popup = PopupConfiguration.default().copy(items = listOf(
            PopupItem(PopupPoint(15f, 15f), 8f, LongPressItem("ə")),
            PopupItem(PopupPoint(35f, 35f), 12f, LongPressItem(action = KeyAction.REPEAT_BACKSPACE))))
        val key = KeySlot(1f, "a", longPressText = "classic", multifunctionMode = MultifunctionMode.POPUP,
            popupConfiguration = popup)
        val layout = KeyboardLayout("Web fixture",
            listOf(RowLayout(1f, listOf(key, KeySlot(1f, "b")))), split = SplitLayoutConfig(enabled = true))
        val file = LayoutFileManager.createLayout(context, "web-popup-${java.util.UUID.randomUUID()}", layout)
        try {
            val editor = PopupWebEditor(context)
            fun request(path: String, body: JSONObject) = editor.routes.getValue("/api/popup/$path")(body.toString().toByteArray())
            val id = JSONObject().put("id", file)
            val data = JSONObject(request("page", id).body.decodeToString())
            val revision = data.getString("revision")
            val geometry = JSONArray().put(JSONObject().put("x", 20).put("y", 25).put("radius", 10))
                .put(JSONObject().put("x", 35).put("y", 35).put("radius", 12))
            val save = JSONObject().put("id", file).put("revision", revision)
                .put("row", 0).put("key", 0).put("items", geometry)
            geometry.getJSONObject(0).put("radius", 0)
            assertEquals(400, request("save", save).status)
            geometry.getJSONObject(0).put("radius", 10).put("x", 100)
            assertEquals(400, request("save", save).status)

            geometry.getJSONObject(0).put("x", 20)
            assertEquals(200, request("save", save).status)
            val updated = LayoutFileManager.loadLayout(context, file)!!
            assertEquals(layout.copy(rows = listOf(RowLayout(1f, listOf(
                key.copy(popupConfiguration = popup.copy(items = listOf(
                    popup.items[0].copy(center = PopupPoint(20f, 25f), radius = 10f), popup.items[1]))),
                KeySlot(1f, "b"))))), updated)
            assertEquals(409, request("save", save).status)
            assertEquals(updated, LayoutFileManager.loadLayout(context, file))
        } finally {
            try { LayoutFileManager.deleteLayout(context, file) } finally { groupState.close() }
        }
    }

    @Test fun completeAndInactivePopupSettingsRoundTripTogetherWithClassicBindings() {
        val popup = PopupConfiguration(
            vertices = listOf(PopupPoint(-10f, 2f), PopupPoint(5f, 40f), PopupPoint(-20f, 40f), PopupPoint(5f, 2f)),
            anchor = PopupPoint(200f, -50f),
            items = listOf(PopupItem(PopupPoint(0f, 4f), 12f, LongPressItem("t͡ʃ,😀")),
                PopupItem(PopupPoint(2f, 5f), 20f, LongPressItem(action = KeyAction.REPEAT_BACKSPACE))),
            shapeMode = PopupShapeMode.DISTORT
        )
        val key = KeySlot(2f, "ㄋ", textBehavior = TextBehavior.AUTO,
            longPressItems = listOf(LongPressItem(","), LongPressItem(action = KeyAction.CUT)),
            swipeLeftText = "←", swipeRightAction = KeyAction.NEXT_PAGE,
            multifunctionMode = MultifunctionMode.POPUP, popupConfiguration = popup)
        for (mode in MultifunctionMode.entries) {
            val layout = KeyboardLayout("Retained configuration", listOf(RowLayout(1f, listOf(key.copy(multifunctionMode = mode)))))
            assertEquals(layout, KeyboardLayout.fromJson(layout.toJson()))
            val jsonKey = JSONObject(layout.toJson()).getJSONArray("rows").getJSONObject(0)
                .getJSONArray("slots").getJSONObject(0)
            assertEquals(mode.wireValue, jsonKey.getString("multifunctionMode"))
            assertEquals("distort", jsonKey.getJSONObject("popupConfiguration").getString("shapeMode"))
        }
    }

    @Test fun legacyLayoutsAndUninitializedPopupModeKeepTheirDefaults() {
        val legacy = """{"name":"Legacy","rows":[{"heightWeight":1,"slots":[{"widthWeight":1,"text":"a","longPressText":","}]}]}"""
        val old = KeyboardLayout.fromJson(legacy).rows.single().slots.single()
        assertEquals(MultifunctionMode.CLASSIC, old.multifunctionMode)
        assertNull(old.popupConfiguration)
        assertEquals(",", old.longPressText)
        val pending = old.copy(multifunctionMode = MultifunctionMode.POPUP)
        assertEquals(pending, KeySlot.fromJsonObject(pending.toJsonObject()))
        assertNull(KeySlot.fromJsonObject(pending.toJsonObject()).popupConfiguration)
        assertTrue(pending.hasLongPress)
    }

    @Test fun mixedClassicDefaultAndExplicitEmptyQueuesSurviveJson() {
        val base = KeySlot(1f, "tap", longPressText = "legacy", swipeRightAction = KeyAction.PASTE,
            popupConfiguration = PopupConfiguration.default())
        val bindings = listOf(LongPressItem(","), LongPressItem(action = KeyAction.REPEAT_LEFT), LongPressItem("β😀"))
        val edited = base.withLongPressQueue(bindings, 1)
        val restored = KeySlot.fromJsonObject(edited.toJsonObject())
        assertEquals(edited, restored)
        assertEquals(bindings[1], restored.defaultLongPressItem)
        val cleared = edited.copy(action = KeyAction.REPEAT_BACKSPACE).withLongPressQueue(emptyList(), 0)
        assertEquals(cleared, KeySlot.fromJsonObject(cleared.toJsonObject()))
        assertFalse(KeySlot.fromJsonObject(cleared.toJsonObject()).hasLongPress)
        val legacy = KeySlot.fromJsonObject(JSONObject("""{"widthWeight":1,"longPressText":"ɑ, β"}"""))
        assertEquals(LongPressItem("ɑ"), legacy.defaultLongPressItem)
        assertEquals(listOf(LongPressItem("ɑ"), LongPressItem("β")), legacy.effectiveLongPressItems)
        val invalid = edited.toJsonObject().put("longPressDefaultIndex", 999)
        assertEquals(bindings.first(), KeySlot.fromJsonObject(invalid).defaultLongPressItem)
    }

    @Test fun malformedImportedPopupCannotEnterTheLayoutModel() {
        val original = KeySlot(1f, popupConfiguration = PopupConfiguration.default().copy(
            items = listOf(PopupItem(PopupPoint(10f, 10f), 8f, LongPressItem("a")))
        )).toJsonObject().toString()
        fun rejected(change: (JSONObject) -> Unit) {
            val obj = JSONObject(original)
            change(obj)
            assertThrows(Exception::class.java) { KeySlot.fromJsonObject(obj) }
        }
        rejected { it.put("multifunctionMode", "future_mode") }
        rejected { it.getJSONObject("popupConfiguration").put("shapeMode", "future_shape") }
        rejected { it.getJSONObject("popupConfiguration").getJSONArray("vertices").remove(0) }
        rejected { it.getJSONObject("popupConfiguration").getJSONObject("anchor").put("x", "NaN") }
        rejected { it.getJSONObject("popupConfiguration").getJSONObject("anchor").put("x", 1e100) }
        rejected { it.getJSONObject("popupConfiguration").getJSONArray("items").getJSONObject(0).put("radius", 0) }
        rejected { it.getJSONObject("popupConfiguration").getJSONArray("items").getJSONObject(0).put("radius", "Infinity") }
        rejected { it.getJSONObject("popupConfiguration").getJSONArray("items").getJSONObject(0)
            .getJSONObject("binding").put("text", "x".repeat(1001)) }
        rejected { it.getJSONObject("popupConfiguration").getJSONArray("items").getJSONObject(0)
            .getJSONObject("binding").put("action", "future_action") }
        assertEquals(original, KeySlot.fromJsonObject(JSONObject(original)).toJsonObject().toString())
    }
}
