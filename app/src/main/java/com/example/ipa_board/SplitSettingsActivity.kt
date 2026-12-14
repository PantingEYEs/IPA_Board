package com.example.ipa_board

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.graphics.toColorInt
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import org.json.JSONObject
import kotlin.math.roundToInt

class SplitSettingsActivity : Activity() {
    companion object {
        private const val FILE = "page"
        private const val EDIT_LAYER = 1
        fun intent(context: Context, filename: String) =
            Intent(context, SplitSettingsActivity::class.java).putExtra(FILE, filename)
    }

    private lateinit var filename: String
    private lateinit var page: KeyboardLayout
    private lateinit var draft: SplitLayoutConfig
    private lateinit var threshold: EditText
    private lateinit var layers: LinearLayout
    private lateinit var preview: LinearLayout
    private val referenceWidth get() = with(resources.configuration) {
        maxOf(screenWidthDp, screenHeightDp, 1).toFloat()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        filename = intent.getStringExtra(FILE).orEmpty()
        page = LayoutFileManager.loadLayout(this, filename) ?: run {
            Toast.makeText(this, R.string.split_load_error, Toast.LENGTH_LONG).show()
            finish()
            return
        }
        draft = savedInstanceState?.getString("draft")?.let { SplitLayoutConfig.fromJson(JSONObject(it)) }
            ?: page.split
        setContentView(R.layout.activity_split_settings)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.split_root)) { view, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
            insets
        }
        findViewById<TextView>(R.id.split_page_title).text = getString(R.string.split_title, page.name)
        layers = findViewById(R.id.split_layer_list)
        preview = findViewById(R.id.split_preview_container)
        findViewById<TextView>(R.id.split_preview_title).text = getString(R.string.split_preview, referenceWidth.roundToInt())
        preview.addOnLayoutChangeListener { _, l, _, r, _, oldL, _, oldR, _ ->
            if (r - l != oldR - oldL) preview.post { renderPreview() }
        }
        threshold = findViewById(R.id.split_threshold_value)
        threshold.setText(draft.thresholdDp.toBigDecimal().stripTrailingZeros().toPlainString())
        threshold.doAfterTextChanged {
            val value = validThreshold() ?: return@doAfterTextChanged
            if (value != draft.thresholdDp) {
                draft = draft.copy(thresholdDp = value)
                renderPreview()
            }
        }
        findViewById<CheckBox>(R.id.split_enabled).apply {
            isChecked = draft.enabled
            setOnCheckedChangeListener { _, value ->
                draft = draft.copy(enabled = value)
                renderPreview()
            }
        }
        findViewById<CheckBox>(R.id.split_blank_area_gestures).apply {
            isChecked = draft.allowBlankAreaGestures
            setOnCheckedChangeListener { _, value -> draft = draft.copy(allowBlankAreaGestures = value) }
        }
        findViewById<Button>(R.id.split_add_keyboard).setOnClickListener { update(draft.addLayer()) }
        findViewById<Button>(R.id.split_save_page).setOnClickListener { save() }
        findViewById<Button>(R.id.split_cancel).setOnClickListener { finish() }
        showLayers()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!::preview.isInitialized) return
        findViewById<TextView>(R.id.split_preview_title).text = getString(R.string.split_preview, referenceWidth.roundToInt())
        showLayers()
        renderPreview()
    }

    private fun validThreshold() = threshold.text.toString().toDoubleOrNull()
        ?.takeIf { it > 0 && it <= Float.MAX_VALUE.toDouble() }

    private fun save() {
        if (validThreshold() == null) {
            threshold.error = getString(R.string.split_threshold_error)
            threshold.requestFocus()
            return
        }
        try {
            synchronized(LayoutFileManager) {
                val current = requireNotNull(LayoutFileManager.loadLayout(this, filename))
                LayoutFileManager.saveLayout(this, filename, current.copy(split = draft))
            }
            finish()
        } catch (_: Exception) {
            Toast.makeText(this, R.string.split_save_error, Toast.LENGTH_LONG).show()
        }
    }

    private fun update(value: SplitLayoutConfig) {
        draft = value
        showLayers()
        renderPreview()
    }

    private fun renderPreview() {
        if (preview.width <= 0 || isFinishing || isDestroyed) return
        val appearance = PageGroupManager.active(this).appearance
        val scale = preview.width / referenceWidth
        val height = (appearance.heightDp * scale).roundToInt().coerceAtLeast(1)
        if (preview.layoutParams.height != height) {
            preview.layoutParams = preview.layoutParams.apply { this.height = height }
        }
        preview.setBackgroundColor(appearance.backgroundColor.toColorInt())
        KeyboardRenderer.render(this, preview, page.copy(split = draft), height,
            appearance.symbolColor.toColorInt(), fontSizeSp = appearance.fontSizeSp,
            showGrid = appearance.showGrid, splitReferenceWidthDp = referenceWidth)
    }

    private fun showLayers() {
        layers.removeAllViews()
        val positions = resources.getStringArray(R.array.split_positions)
        val all = listOf(draft.background) + draft.layers
        for ((index, layer) in all.withIndex()) {
            val name = if (index == 0) getString(R.string.split_background) else getString(R.string.split_keyboard, index)
            layers.addView(TextView(this).apply {
                text = name
                textSize = 18f
                setPadding(0, (12 * resources.displayMetrics.density).roundToInt(), 0, 0)
            })
            val sourceWidth = layer.widthDp ?: if (index == 0) referenceWidth.toDouble() else SplitPortraitWidth.resolve(this).toDouble()
            val widthLabel = layer.widthDp?.let { getString(R.string.split_custom_width, it) }
                ?: getString(if (index == 0) R.string.split_auto_background_width else R.string.split_auto_page_width)
            val crop = layer.cropRange(sourceWidth)
            layers.addView(TextView(this).apply {
                text = if (layer.crop == null) getString(R.string.split_full_width, widthLabel)
                    else getString(R.string.split_kept_width, widthLabel, crop.left, crop.right)
                setTextColor(getColor(R.color.management_text_secondary))
            })
            val alignment = getString(R.string.split_position, positions[layer.position.ordinal])
            row().control(alignment, name) {
                AlertDialog.Builder(this).setTitle(name).setSingleChoiceItems(positions, layer.position.ordinal) { dialog, which ->
                    val aligned = try {
                        layer.withPosition(SplitPosition.entries[which], sourceWidth)
                    } catch (_: IllegalArgumentException) {
                        Toast.makeText(this, R.string.split_alignment_error, Toast.LENGTH_LONG).show()
                        dialog.dismiss()
                        return@setSingleChoiceItems
                    }
                    update(if (index == 0) draft.copy(background = aligned) else draft.copy(
                        layers = draft.layers.mapIndexed { i, existing -> if (i + 1 == index) aligned else existing }))
                    dialog.dismiss()
                }.show()
            }
            row().apply {
                control(getString(R.string.split_width_button), name) { edit(index, true) }
                control(getString(R.string.split_crop_button), name) { edit(index, false) }
            }
            row().apply {
                control(getString(R.string.split_move_down), name, index > 1) { swap(index - 1, index - 2) }
                control(getString(R.string.split_move_up), name, index in 1 until draft.layers.size) { swap(index - 1, index) }
                if (index > 0) control(getString(R.string.split_remove), name) {
                    update(draft.copy(layers = draft.layers.filterIndexed { i, _ -> i != index - 1 }))
                }
            }
        }
        findViewById<Button>(R.id.split_add_keyboard).apply {
            isEnabled = draft.layers.size < 2
            visibility = if (isEnabled) View.VISIBLE else View.GONE
        }
    }

    private fun swap(first: Int, second: Int) {
        val reordered = draft.layers.toMutableList()
        java.util.Collections.swap(reordered, first, second)
        update(draft.copy(layers = reordered))
    }

    private fun row() = LinearLayout(this).also { layers.addView(it) }

    private fun LinearLayout.control(label: String, layerName: String, enabled: Boolean = true, action: () -> Unit) {
        addView(Button(this@SplitSettingsActivity).apply {
            text = label
            contentDescription = "$layerName · $label"
            isEnabled = enabled
            setOnClickListener { action() }
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
    }

    private fun edit(index: Int, width: Boolean) {
        startActivityForResult(SplitLayerEditorActivity.intent(this, filename, draft, index,
            SplitPortraitWidth.resolve(this), width), EDIT_LAYER)
    }

    @Deprecated("Activity result callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == EDIT_LAYER && resultCode == RESULT_OK) {
            SplitLayerEditorActivity.result(data)?.let(::update)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::draft.isInitialized) outState.putString("draft", draft.toJson().toString())
    }
}
