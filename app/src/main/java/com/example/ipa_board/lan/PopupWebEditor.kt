package com.example.ipa_board.lan

import android.content.Context
import com.example.ipa_board.KeyboardLayout
import com.example.ipa_board.LayoutFileManager
import com.example.ipa_board.MultifunctionMode
import com.example.ipa_board.PopupConfiguration
import com.example.ipa_board.PopupGeometry
import com.example.ipa_board.PopupPoint
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.security.MessageDigest

/** Edits geometry of existing Popup items. Android's keyboard page remains the source of truth. */
internal class PopupWebEditor(private val context: Context) {
    val routes = listOf("pages", "page", "save").associate { action ->
        "/api/popup/$action" to { bytes: ByteArray -> request(action, bytes) }
    }

    private fun request(action: String, bytes: ByteArray): LanEditorServer.Response = try {
        val text = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
        LayoutFileManager.requireJsonStructure(text)
        val request = JSONObject(text)
        synchronized(LayoutFileManager) {
            when (action) {
                "pages" -> json(JSONObject().put("pages", JSONArray().apply {
                    LayoutFileManager.getLayoutOrder(context).forEach { filename ->
                        LayoutFileManager.loadLayout(context, filename)?.let { page ->
                            put(JSONObject().put("id", filename).put("name", page.name))
                        }
                    }
                }))
                "page", "save" -> editPage(action, request)
                else -> error(404, "Not found.")
            }
        }
    } catch (_: IllegalArgumentException) {
        error(400, "Invalid Popup geometry or request.")
    } catch (_: JSONException) {
        error(400, "Invalid request.")
    } catch (_: CharacterCodingException) {
        error(400, "Invalid text encoding.")
    } catch (_: IOException) {
        error(500, "Could not read or save the keyboard page.")
    }

    private fun editPage(action: String, request: JSONObject): LanEditorServer.Response {
        val filename = request.getString("id")
        if (!filename.endsWith(".json", ignoreCase = true)) return error(404, "Keyboard page not found.")
        LayoutFileManager.layoutFile(context, filename) // Reject traversal or a file outside the layouts directory.
        val page = LayoutFileManager.loadLayout(context, filename) ?: return error(404, "Keyboard page not found.")
        if (action == "page") return json(pageData(page))
        if (request.getString("revision") != revision(page)) {
            return error(409, "This keyboard page changed. Reload the page before saving again.")
        }

        val rowIndex = request.getInt("row")
        val keyIndex = request.getInt("key")
        val row = page.rows.getOrNull(rowIndex) ?: return error(404, "Key not found.")
        val key = row.slots.getOrNull(keyIndex)?.takeIf { it.multifunctionMode == MultifunctionMode.POPUP }
            ?: return error(404, "Popup key not found.")
        val popup = key.popupConfiguration ?: return error(404, "Popup not found.")
        val geometry = request.getJSONArray("items")
        require(geometry.length() == popup.items.size)
        val items = popup.items.mapIndexed { index, item ->
            val value = geometry.getJSONObject(index)
            item.copy(center = PopupPoint(number(value, "x"), number(value, "y")), radius = number(value, "radius"))
        }
        val updated = popup.copy(items = items)
        items.forEachIndexed { index, item ->
            if (item != popup.items[index] && !PopupGeometry.circleOverlaps(updated, item)) {
                return error(400, "Item ${index + 1} must overlap the Popup outline.")
            }
        }
        val updatedSlots = row.slots.toMutableList().apply { this[keyIndex] = key.copy(popupConfiguration = updated) }
        val updatedRows = page.rows.toMutableList().apply { this[rowIndex] = row.copy(slots = updatedSlots) }
        val next = page.copy(rows = updatedRows)
        LayoutFileManager.saveLayout(context, filename, next)
        return json(pageData(next))
    }

    private fun pageData(page: KeyboardLayout) = JSONObject()
        .put("revision", revision(page))
        .put("rows", JSONArray().apply {
            page.rows.forEach { row ->
                put(JSONArray().apply {
                    row.slots.forEach { key ->
                        val popup = key.popupConfiguration?.takeIf { key.multifunctionMode == MultifunctionMode.POPUP }
                        put(JSONObject().put("label", key.displayText()).put("weight", key.widthWeight.toDouble())
                            .put("popup", popup?.let(::popupData) ?: JSONObject.NULL))
                    }
                })
            }
        })

    private fun popupData(popup: PopupConfiguration) = JSONObject()
        .put("anchor", popup.anchor.toJsonObject())
        .put("vertices", JSONArray(popup.vertices.map(PopupPoint::toJsonObject)))
        .put("items", JSONArray(popup.items.map { item ->
            JSONObject().put("x", item.center.x.toDouble()).put("y", item.center.y.toDouble())
                .put("radius", item.radius.toDouble()).put("label", item.binding.previewText())
        }))

    private fun number(value: JSONObject, key: String): Float {
        val input = value.get(key) as? Number ?: throw IllegalArgumentException("Expected a number")
        return input.toFloat().also { require(it.isFinite()) }
    }

    private fun revision(page: KeyboardLayout) =
        MessageDigest.getInstance("SHA-256").digest(page.toJson().toByteArray()).joinToString("") {
            "%02x".format(it.toInt() and 0xff)
        }

    private fun json(body: JSONObject) = LanEditorServer.Response(200, "application/json; charset=utf-8",
        LayoutFileManager.jsonBytes(body))

    private fun error(status: Int, message: String) = LanEditorServer.Response.text(status, message)
}
