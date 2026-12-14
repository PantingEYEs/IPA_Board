package com.example.ipa_board

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.core.graphics.ColorUtils
import com.example.ipa_board.ime.EngineCatalog
import com.example.ipa_board.ime.EngineSettings
import com.example.ipa_board.ime.PageEngineBinding
import org.json.JSONObject

import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.tabs.TabLayout
import com.google.android.material.tabs.TabLayoutMediator

class KeyboardPageActivity : Activity() {

    private lateinit var previewContainer: ViewGroup
    private lateinit var tvHeightValue: TextView
    private lateinit var sbHeight: SeekBar
    private lateinit var sbLongPressTime: SeekBar
    private lateinit var tvLongPressTimeValue: TextView
    private lateinit var spLayouts: Spinner
    private lateinit var spGroups: Spinner
    private lateinit var allPages: CheckBox
    private lateinit var showGrid: CheckBox
    private lateinit var showPointerLocation: CheckBox
    private lateinit var usePointerDifferenceBlend: CheckBox
    private var editingFilename: String? = null
    private var displayedGroupId: String? = null

    private lateinit var spColorTarget: Spinner
    private lateinit var sbHue: SeekBar
    private lateinit var sbSaturation: SeekBar
    private lateinit var sbLightness: SeekBar
    private lateinit var tvHueLabel: TextView
    private lateinit var tvSaturationLabel: TextView
    private lateinit var tvLightnessLabel: TextView

    private lateinit var tabLayout: TabLayout
    private lateinit var viewPager: ViewPager2
    private lateinit var groupSettingsView: View
    private lateinit var pageSettingsView: View

    override fun <T : View?> findViewById(id: Int): T {
        val view = super.findViewById<T>(id)
        if (view != null) return view
        if (::groupSettingsView.isInitialized) {
            val v = groupSettingsView.findViewById<T>(id)
            if (v != null) return v
        }
        if (::pageSettingsView.isInitialized) {
            val v = pageSettingsView.findViewById<T>(id)
            if (v != null) return v
        }
        return view
    }

    private val MIN_HEIGHT_DP = 150
    private val IMPORT_REQUEST_CODE = 123
    private val EXPORT_REQUEST_CODE = 124
    private val GROUP_IMPORT_REQUEST_CODE = 125
    private val GROUP_EXPORT_REQUEST_CODE = 126
    private var pendingExport: String? = null
    private var pagePickerPending = false
    private data class ClearedLayout(val filename: String, val original: KeyboardLayout)
    private var clearedLayout: ClearedLayout? = null
    private data class RetainedState(val cleared: ClearedLayout?, val transfer: PageGroupTransferController)
    private lateinit var groupTransfer: PageGroupTransferController
    private var transferDialog: AlertDialog? = null
    private var transferDialogPhase: PageGroupTransferController.Phase? = null
    internal val groupTransferState get() = groupTransfer.state

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingExport = savedInstanceState?.getString("pending_export")
        editingFilename = savedInstanceState?.getString("editing_filename")
        val retained = lastNonConfigurationInstance as? RetainedState
        clearedLayout = retained?.cleared
        groupTransfer = retained?.transfer ?: PageGroupTransferController(this, savedInstanceState?.getString("group_transfer_phase"))
        pagePickerPending = savedInstanceState?.getBoolean("page_picker_pending") ?: false
        setContentView(R.layout.activity_keyboard_page)

        val rootLayout = findViewById<View>(R.id.root_layout)
        rootLayout.setOnApplyWindowInsetsListener { view, windowInsets ->
            val insets = windowInsets.getInsets(
                android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout()
            )
            view.setPadding(insets.left, insets.top, insets.right, insets.bottom)
            windowInsets
        }
        rootLayout.requestApplyInsets()

        LayoutFileManager.initDefaultLayout(this)

        findViewById<ImageButton>(R.id.btn_back).setOnClickListener { finish() }

        previewContainer = findViewById(R.id.keyboard_container)
        tabLayout = findViewById(R.id.tab_layout)
        viewPager = findViewById(R.id.view_pager)

        groupSettingsView = layoutInflater.inflate(R.layout.layout_group_settings, null)
        pageSettingsView = layoutInflater.inflate(R.layout.layout_page_settings, null)

        viewPager.adapter = SettingsPagerAdapter(listOf(groupSettingsView, pageSettingsView))
        TabLayoutMediator(tabLayout, viewPager) { tab, position ->
            tab.text = if (position == 0) "Group Settings" else "Page Settings"
        }.attach()

        spLayouts = pageSettingsView.findViewById(R.id.sp_layouts)
        spGroups = groupSettingsView.findViewById(R.id.sp_page_groups)
        spGroups.isSaveEnabled = false
        spLayouts.isSaveEnabled = false
        showGrid = groupSettingsView.findViewById(R.id.cb_show_grid)
        showGrid.isSaveEnabled = false
        showPointerLocation = groupSettingsView.findViewById(R.id.cb_show_pointer_location)
        showPointerLocation.isSaveEnabled = false
        usePointerDifferenceBlend = groupSettingsView.findViewById(R.id.cb_use_pointer_difference_blend)
        usePointerDifferenceBlend.isSaveEnabled = false
        allPages = groupSettingsView.findViewById(R.id.cb_all_pages)
        allPages.isChecked = savedInstanceState?.getBoolean("all_pages") ?: false
        allPages.setOnCheckedChangeListener { _, _ -> updateLayoutSpinner(); refreshPreview() }
        tvHeightValue = groupSettingsView.findViewById(R.id.tv_height_value)
        sbHeight = groupSettingsView.findViewById(R.id.sb_height)

        spColorTarget = groupSettingsView.findViewById(R.id.sp_color_target)
        spColorTarget.isSaveEnabled = false
        sbHue = groupSettingsView.findViewById(R.id.sb_hue)
        sbSaturation = groupSettingsView.findViewById(R.id.sb_saturation)
        sbLightness = groupSettingsView.findViewById(R.id.sb_lightness)
        tvHueLabel = groupSettingsView.findViewById(R.id.tv_hue_label)
        tvSaturationLabel = groupSettingsView.findViewById(R.id.tv_saturation_label)
        tvLightnessLabel = groupSettingsView.findViewById(R.id.tv_lightness_label)

        val btnImport = pageSettingsView.findViewById<Button>(R.id.btn_import)
        val btnExport = pageSettingsView.findViewById<Button>(R.id.btn_export)

        // 1. Color Setup (HSL)
        setupColorControls()

        // 2. Height Setup
        val currentHeightDp = PageGroupManager.active(this).appearance.heightDp
        sbHeight.progress = currentHeightDp - MIN_HEIGHT_DP
        tvHeightValue.text = "${currentHeightDp}dp"
        sbHeight.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val newHeightDp = progress + MIN_HEIGHT_DP
                tvHeightValue.text = "${newHeightDp}dp"
                if (fromUser) {
                    updateAppearance { it.copy(heightDp = newHeightDp) }
                    refreshPreview()
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        val fontSizeSlider = groupSettingsView.findViewById<SeekBar>(R.id.sb_font_size)
        val fontSizeValue = groupSettingsView.findViewById<TextView>(R.id.tv_font_size_value)
        val currentFontSize = PageGroupManager.active(this).appearance.fontSizeSp
        fontSizeSlider.max = SettingsConstants.MAX_KEYBOARD_FONT_SIZE - SettingsConstants.MIN_KEYBOARD_FONT_SIZE
        fontSizeSlider.progress = currentFontSize - SettingsConstants.MIN_KEYBOARD_FONT_SIZE
        fontSizeValue.text = "${currentFontSize}sp"
        fontSizeSlider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val size = progress + SettingsConstants.MIN_KEYBOARD_FONT_SIZE
                fontSizeValue.text = "${size}sp"
                if (fromUser) {
                    updateAppearance { it.copy(fontSizeSp = size) }
                    refreshPreview()
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        setupLongPressControls()

        // 3. Layout Setup
        refreshGroupUi()

        // 4. Action Buttons
        btnImport.setOnClickListener { startImport() }
        btnExport.setOnClickListener { startExport() }
        pageSettingsView.findViewById<Button>(R.id.btn_page_split).setOnClickListener {
            editingFilename?.let { startActivity(SplitSettingsActivity.intent(this, it)) }
        }
        pageSettingsView.findViewById<Button>(R.id.btn_choose_engines).setOnClickListener { showPageEnginesDialog() }
        pageSettingsView.findViewById<Button>(R.id.btn_rename_layout).setOnClickListener { showRenameLayoutDialog() }
        pageSettingsView.findViewById<Button>(R.id.btn_reorder_pages).setOnClickListener { showReorderPagesDialog() }
        pageSettingsView.findViewById<Button>(R.id.btn_new_layout).setOnClickListener { showNewLayoutDialog() }
        pageSettingsView.findViewById<Button>(R.id.btn_delete_layout).setOnClickListener { deleteCurrentLayout() }
        pageSettingsView.findViewById<Button>(R.id.btn_clear_layout).setOnClickListener { clearCurrentLayout() }
        pageSettingsView.findViewById<Button>(R.id.btn_undo_clear).setOnClickListener { undoClear() }
        groupSettingsView.findViewById<Button>(R.id.btn_new_group).setOnClickListener { showGroupNameDialog(false) }
        groupSettingsView.findViewById<Button>(R.id.btn_rename_group).setOnClickListener { showGroupNameDialog(true) }
        groupSettingsView.findViewById<Button>(R.id.btn_delete_group).setOnClickListener {
            val group = PageGroupManager.active(this)
            AlertDialog.Builder(this).setTitle(R.string.delete_page_group)
                .setMessage(getString(R.string.delete_group_message, PageGroupManager.label(this, group)))
                .setNegativeButton("Cancel", null).setPositiveButton("Delete") { _, _ ->
                    PageGroupManager.delete(this, group.id)
                    editingFilename = null
                    refreshGroupUi()
                }.show()
        }
        groupSettingsView.findViewById<Button>(R.id.btn_reorder_groups).setOnClickListener { showReorderGroupsDialog() }
        groupSettingsView.findViewById<Button>(R.id.btn_group_pages).setOnClickListener { showGroupPagesDialog() }
        groupSettingsView.findViewById<Button>(R.id.btn_import_group).setOnClickListener { launchGroupImport() }
        groupSettingsView.findViewById<Button>(R.id.btn_export_group).setOnClickListener { launchGroupExport() }
        refreshPreview()
        groupTransfer.attach(this) { renderGroupTransfer() }
    }

    override fun onPostCreate(savedInstanceState: Bundle?) {
        super.onPostCreate(savedInstanceState)
        // Group values are authoritative after Android restores the view hierarchy.
        refreshGroupUi()
        refreshLongPressControls()
    }

    override fun onResume() {
        super.onResume()
        if (::spGroups.isInitialized) refreshGroupUi()
        if (::sbLongPressTime.isInitialized) refreshLongPressControls()
    }

    private fun setupLongPressControls() {
        sbLongPressTime = findViewById(R.id.sb_long_press_time)
        tvLongPressTimeValue = findViewById(R.id.tv_long_press_time_value)
        sbLongPressTime.isSaveEnabled = false
        sbLongPressTime.max = (SettingsConstants.MAX_LONG_PRESS_TIMEOUT_MS - SettingsConstants.MIN_LONG_PRESS_TIMEOUT_MS) /
            SettingsConstants.LONG_PRESS_TIMEOUT_STEP_MS
        sbLongPressTime.keyProgressIncrement = 1
        refreshLongPressControls()
        sbLongPressTime.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val timeout = SettingsConstants.MIN_LONG_PRESS_TIMEOUT_MS + progress * SettingsConstants.LONG_PRESS_TIMEOUT_STEP_MS
                KeyboardGestureSettings.setLongPressTimeoutMs(this@KeyboardPageActivity, timeout)
                tvLongPressTimeValue.text = getString(R.string.keyboard_long_press_time_value, timeout)
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })
    }

    private fun refreshLongPressControls() {
        val timeout = KeyboardGestureSettings.longPressTimeoutMs(this)
        sbLongPressTime.progress = Math.round((timeout - SettingsConstants.MIN_LONG_PRESS_TIMEOUT_MS).toFloat() /
            SettingsConstants.LONG_PRESS_TIMEOUT_STEP_MS)
        tvLongPressTimeValue.text = getString(R.string.keyboard_long_press_time_value, timeout)
    }

    private fun updateAppearance(transform: (GroupAppearance) -> GroupAppearance) {
        val group = PageGroupManager.active(this)
        PageGroupManager.setAppearance(this, group.id, transform(group.appearance))
    }

    private fun refreshColorSliders() {
        val appearance = PageGroupManager.active(this).appearance
        val hex = when (spColorTarget.selectedItemPosition) {
            0 -> appearance.backgroundColor
            1 -> appearance.symbolColor
            2 -> appearance.popupBackgroundColor
            3 -> appearance.popupSymbolColor
            4 -> appearance.pointerPathColor
            5 -> appearance.pointerAxisColor
            6 -> appearance.pointerCrosshairColor
            else -> appearance.backgroundColor
        }
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(Color.parseColor(hex), hsl)
        sbHue.progress = hsl[0].toInt()
        sbSaturation.progress = (hsl[1] * 100).toInt()
        sbLightness.progress = (hsl[2] * 100).toInt()
        updateLabels(hsl[0], hsl[1], hsl[2])
    }

    private fun refreshGroupUi() {
        val state = PageGroupManager.state(this)
        if (displayedGroupId != null && displayedGroupId != state.activeGroupId) editingFilename = null
        displayedGroupId = state.activeGroupId
        spGroups.onItemSelectedListener = null
        spGroups.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item,
            state.groups.mapIndexed { index, group -> "$index · ${group.name}" })
        spGroups.setSelection(state.groups.indexOfFirst { it.id == state.activeGroupId })
        spGroups.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val selected = state.groups.getOrNull(position) ?: return
                if (selected.id == PageGroupManager.active(this@KeyboardPageActivity).id) return
                PageGroupManager.select(this@KeyboardPageActivity, selected.id)
                editingFilename = null
                refreshGroupUi()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        findViewById<Button>(R.id.btn_delete_group).isEnabled = state.groups.size > 1
        findViewById<Button>(R.id.btn_reorder_groups).isEnabled = state.groups.size > 1
        val members = PageGroupManager.pages(this, state.active)
        findViewById<TextView>(R.id.tv_group_summary).text = getString(R.string.group_page_count, members.size)
        findViewById<TextView>(R.id.tv_group_appearance).text = getString(R.string.group_appearance)
        sbHeight.progress = state.active.appearance.heightDp - MIN_HEIGHT_DP
        tvHeightValue.text = "${state.active.appearance.heightDp}dp"
        findViewById<SeekBar>(R.id.sb_font_size).progress = state.active.appearance.fontSizeSp - SettingsConstants.MIN_KEYBOARD_FONT_SIZE
        findViewById<TextView>(R.id.tv_font_size_value).text = "${state.active.appearance.fontSizeSp}sp"
        showGrid.setOnCheckedChangeListener(null)
        showGrid.isChecked = state.active.appearance.showGrid
        showGrid.setOnCheckedChangeListener { _, checked ->
            updateAppearance { it.copy(showGrid = checked) }
            refreshPreview()
        }
        showPointerLocation.setOnCheckedChangeListener(null)
        showPointerLocation.isChecked = state.active.appearance.showPointerLocation
        showPointerLocation.setOnCheckedChangeListener { _, checked ->
            updateAppearance { it.copy(showPointerLocation = checked) }
            refreshPreview()
        }
        usePointerDifferenceBlend.setOnCheckedChangeListener(null)
        usePointerDifferenceBlend.isChecked = state.active.appearance.usePointerDifferenceBlend
        usePointerDifferenceBlend.setOnCheckedChangeListener { _, checked ->
            updateAppearance { it.copy(usePointerDifferenceBlend = checked) }
            refreshPreview()
        }
        refreshColorSliders()
        updateLayoutSpinner()
        refreshPreview()
    }

    private fun showGroupNameDialog(rename: Boolean) {
        val group = PageGroupManager.active(this)
        val input = EditText(this).apply {
            hint = getString(R.string.page_group_name)
            if (rename) { setText(group.name); selectAll() }
        }
        val dialog = AlertDialog.Builder(this).setTitle(if (rename) R.string.rename_page_group else R.string.new_page_group)
            .setView(input).setNegativeButton("Cancel", null).setPositiveButton("Save", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                try {
                    if (rename) PageGroupManager.rename(this, group.id, input.text.toString())
                    else { PageGroupManager.create(this, input.text.toString()); editingFilename = null }
                    refreshGroupUi()
                    dialog.dismiss()
                } catch (e: IllegalArgumentException) { input.error = e.message }
            }
        }
        dialog.show()
    }

    private fun showPageEnginesDialog() {
        val filename = editingFilename ?: return
        val layout = LayoutFileManager.loadLayout(this, filename) ?: return
        val engines = EngineCatalog.configurable()
        val selected = engines.map { info ->
            val feature = requireNotNull(info.feature)
            layout.engineBinding?.states?.get(feature.key) ?: EngineSettings.enabled(this, feature)
        }.toBooleanArray()
        val builder = AlertDialog.Builder(this).setTitle(R.string.choose_engines)
            .setMultiChoiceItems(engines.map { it.name }.toTypedArray(), selected) { _, index, checked -> selected[index] = checked }
            .setNegativeButton("Cancel", null).setPositiveButton("Save", null)
        if (layout.engineBinding != null) builder.setNeutralButton(R.string.clear_engine_binding, null)
        val dialog = builder.create()
        dialog.setOnShowListener {
            fun save(binding: PageEngineBinding?) {
                try {
                    // Reload to preserve edits made elsewhere while the dialog was open.
                    val current = requireNotNull(LayoutFileManager.loadLayout(this, filename))
                    LayoutFileManager.saveLayout(this, filename, current.copy(engineBinding = binding))
                    dialog.dismiss()
                } catch (_: Exception) {
                    Toast.makeText(this, R.string.page_engines_storage_failed, Toast.LENGTH_SHORT).show()
                }
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val states = layout.engineBinding?.states.orEmpty().toMutableMap()
                engines.forEachIndexed { index, info -> states[requireNotNull(info.feature).key] = selected[index] }
                val binding = try { PageEngineBinding(states) } catch (_: IllegalArgumentException) {
                    Toast.makeText(this, R.string.page_engines_storage_failed, Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                save(binding)
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener { save(null) }
        }
        dialog.show()
    }

    private fun showGroupPagesDialog() {
        val group = PageGroupManager.active(this)
        val files = LayoutFileManager.getLayoutOrder(this)
        val selected = files.map { it in group.pages }.toBooleanArray()
        AlertDialog.Builder(this).setTitle(R.string.page_group_members)
            .setMultiChoiceItems(files.map { it.removeSuffix(".json") }.toTypedArray(), selected) { _, index, checked -> selected[index] = checked }
            .setNegativeButton("Cancel", null).setPositiveButton("Save") { _, _ ->
                val checked = files.filterIndexed { index, _ -> selected[index] }
                PageGroupManager.setPages(this, group.id, group.pages.filter { it in checked } + checked.filter { it !in group.pages })
                refreshGroupUi()
            }.show()
    }

    private fun showReorderGroupsDialog() {
        val groups = PageGroupManager.state(this).groups.toMutableList()
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun refresh() {
            container.removeAllViews()
            groups.forEachIndexed { index, group ->
                val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
                row.addView(TextView(this).apply { text = "$index · ${group.name}"; setTextColor(Color.WHITE) },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                listOf(-1 to "▲", 1 to "▼").forEach { (delta, label) ->
                    row.addView(Button(this).apply {
                        text = label
                        isEnabled = index + delta in groups.indices
                        setOnClickListener { java.util.Collections.swap(groups, index, index + delta); refresh() }
                    })
                }
                container.addView(row)
            }
        }
        refresh()
        AlertDialog.Builder(this).setTitle(R.string.reorder_page_groups)
            .setView(ScrollView(this).apply { addView(container) })
            .setNegativeButton("Cancel", null).setPositiveButton("Save") { _, _ ->
                PageGroupManager.reorder(this, groups.map { it.id })
                refreshGroupUi()
            }.show()
    }

    private fun setupColorControls() {
        val targets = listOf(
            getString(R.string.color_target_keyboard_bg),
            getString(R.string.color_target_keyboard_symbol),
            getString(R.string.color_target_popup_bg),
            getString(R.string.color_target_popup_symbol),
            getString(R.string.color_target_pointer_path),
            getString(R.string.color_target_pointer_axis),
            getString(R.string.color_target_pointer_crosshair)
        )
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, targets)
        spColorTarget.adapter = adapter
        spColorTarget.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                refreshColorSliders()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        val hslListener = object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    val h = sbHue.progress.toFloat()
                    val s = sbSaturation.progress.toFloat() / 100f
                    val l = sbLightness.progress.toFloat() / 100f
                    
                    val color = ColorUtils.HSLToColor(floatArrayOf(h, s, l))
                    val hex = String.format("#%06X", 0xFFFFFF and color)
                    
                    updateAppearance {
                        when (spColorTarget.selectedItemPosition) {
                            0 -> it.copy(backgroundColor = hex)
                            1 -> it.copy(symbolColor = hex)
                            2 -> it.copy(popupBackgroundColor = hex)
                            3 -> it.copy(popupSymbolColor = hex)
                            4 -> it.copy(pointerPathColor = hex)
                            5 -> it.copy(pointerAxisColor = hex)
                            6 -> it.copy(pointerCrosshairColor = hex)
                            else -> it
                        }
                    }
                    
                    updateLabels(h, s, l)
                    refreshPreview()
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        }

        sbHue.setOnSeekBarChangeListener(hslListener)
        sbSaturation.setOnSeekBarChangeListener(hslListener)
        sbLightness.setOnSeekBarChangeListener(hslListener)
        
        refreshColorSliders()
    }

    private fun updateLabels(h: Float, s: Float, l: Float) {
        tvHueLabel.text = "Hue: ${h.toInt()}°"
        tvSaturationLabel.text = "Saturation: ${(s * 100).toInt()}%"
        tvLightnessLabel.text = "Lightness: ${(l * 100).toInt()}%"
    }

    private fun updateLayoutSpinner() {
        val files = if (allPages.isChecked) LayoutFileManager.getLayoutOrder(this) else PageGroupManager.pages(this)
        val displayNames = files.map { filename ->
            val displayName = filename.removeSuffix(".json")
            if (filename !in PageGroupManager.pages(this)) {
                getString(R.string.ungrouped_preview, displayName)
            } else {
                displayName
            }
        }
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, displayNames)
        spLayouts.onItemSelectedListener = null
        spLayouts.adapter = adapter

        editingFilename = editingFilename?.takeIf { it in files } ?: PageGroupManager.activeFilename(this)?.takeIf { it in files } ?: files.firstOrNull()
        val index = files.indexOf(editingFilename)
        if (index >= 0) spLayouts.setSelection(index)
        spLayouts.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (position in files.indices) {
                    val selectedFile = files[position]
                    editingFilename = selectedFile
                    if (selectedFile in PageGroupManager.pages(this@KeyboardPageActivity) &&
                        selectedFile != PageGroupManager.activeFilename(this@KeyboardPageActivity))
                        PageGroupManager.selectPage(this@KeyboardPageActivity, selectedFile)
                    refreshPreview()
                }
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
    }

    private fun showReorderPagesDialog() {
        val group = PageGroupManager.active(this)
        val showAll = allPages.isChecked
        val currentOrder = (if (showAll) LayoutFileManager.getLayoutOrder(this) else PageGroupManager.pages(this, group)).toMutableList()
        val scroll = ScrollView(this)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 24, 32, 24)
        }
        scroll.addView(container)

        fun refreshContainer(dialogView: LinearLayout) {
            dialogView.removeAllViews()
            currentOrder.forEachIndexed { index, filename ->
                val displayName = filename.removeSuffix(".json")
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, 8, 0, 8)
                }
                val title = TextView(this).apply {
                    text = "${index + 1}. $displayName"
                    setTextColor(Color.WHITE)
                    textSize = 16f
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
                val btnUp = Button(this).apply {
                    text = "▲"
                    textSize = 14f
                    isEnabled = index > 0
                    setOnClickListener {
                        val temp = currentOrder[index]
                        currentOrder[index] = currentOrder[index - 1]
                        currentOrder[index - 1] = temp
                        refreshContainer(dialogView)
                    }
                }
                val btnDown = Button(this).apply {
                    text = "▼"
                    textSize = 14f
                    isEnabled = index < currentOrder.size - 1
                    setOnClickListener {
                        val temp = currentOrder[index]
                        currentOrder[index] = currentOrder[index + 1]
                        currentOrder[index + 1] = temp
                        refreshContainer(dialogView)
                    }
                }
                row.addView(title)
                row.addView(btnUp, LinearLayout.LayoutParams((48 * resources.displayMetrics.density).toInt(), (40 * resources.displayMetrics.density).toInt()))
                row.addView(btnDown, LinearLayout.LayoutParams((48 * resources.displayMetrics.density).toInt(), (40 * resources.displayMetrics.density).toInt()))
                dialogView.addView(row)
            }
        }

        refreshContainer(container)

        AlertDialog.Builder(this)
            .setTitle(R.string.reorder_pages_title)
            .setView(scroll)
            .setPositiveButton("Save") { _, _ ->
                if (showAll) LayoutFileManager.saveLayoutOrder(this, currentOrder)
                else PageGroupManager.setPages(this, group.id, currentOrder)
                updateLayoutSpinner()
                refreshPreview()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun refreshPreview() {
        val appearance = PageGroupManager.active(this).appearance
        val bgColorHex = appearance.backgroundColor
        val symbolColorHex = appearance.symbolColor
        val heightDp = appearance.heightDp
        val layoutFile = editingFilename
        val hasPage = layoutFile != null && LayoutFileManager.loadLayout(this, layoutFile) != null
        previewContainer.visibility = if (hasPage) View.VISIBLE else View.GONE
        listOf(R.id.btn_delete_layout, R.id.btn_rename_layout, R.id.btn_clear_layout, R.id.btn_export, R.id.btn_choose_engines, R.id.btn_page_split).forEach {
            findViewById<Button>(it).isEnabled = hasPage
        }
        val density = resources.displayMetrics.density
        val heightPx = (heightDp * density).toInt()

        previewContainer.layoutParams.height = heightPx
        previewContainer.requestLayout()

        val bgColor = try { Color.parseColor(bgColorHex) } catch (e: Exception) { Color.BLACK }
        val symbolColor = try { Color.parseColor(symbolColorHex) } catch (e: Exception) { Color.WHITE }
        val popupBgColor = try { Color.parseColor(appearance.popupBackgroundColor) } catch (e: Exception) { Color.WHITE }
        val popupSymbolColor = try { Color.parseColor(appearance.popupSymbolColor) } catch (e: Exception) { Color.BLACK }
        
        previewContainer.setBackgroundColor(bgColor)

        val layout = layoutFile?.let { LayoutFileManager.loadLayout(this, it) } ?: SettingsConstants.DEFAULT_LAYOUT
        if (clearedLayout?.filename != layoutFile) clearedLayout = null
        findViewById<Button>(R.id.btn_undo_clear).visibility = if (clearedLayout != null) View.VISIBLE else View.GONE
        KeyboardRenderer.render(this, previewContainer, layout, heightPx, symbolColor,
            popupBgColor = popupBgColor,
            popupSymbolColor = popupSymbolColor,
            showKeyPreview = true,
            fontSizeSp = appearance.fontSizeSp,
            showGrid = appearance.showGrid,
            useSplit = false,
            showUnassignedPlaceholders = true) { row, column, _ ->
            showKeyEditor(row, column)
        }
    }

    private fun showKeyEditor(row: Int, column: Int, restoredDraft: KeySlot? = null) {
        val filename = editingFilename ?: return
        val layout = LayoutFileManager.loadLayout(this, filename) ?: return
        val originalSlot = layout.rows[row].slots[column]
        val slot = restoredDraft ?: originalSlot
        val editorView = layoutInflater.inflate(R.layout.dialog_key_editor, null)
        val input = editorView.findViewById<EditText>(R.id.et_key_text)
        val queueButton = editorView.findViewById<Button>(R.id.btn_long_press_queue)
        val queueSummary = editorView.findViewById<TextView>(R.id.tv_long_press_queue)
        var editedQueue: Pair<List<LongPressItem>, Int>? = null
        val swipeLeftTypes = editorView.findViewById<Spinner>(R.id.sp_swipe_left_type)
        val swipeLeftInput = editorView.findViewById<EditText>(R.id.et_swipe_left_text)
        val swipeRightTypes = editorView.findViewById<Spinner>(R.id.sp_swipe_right_type)
        val swipeRightInput = editorView.findViewById<EditText>(R.id.et_swipe_right_text)

        swipeLeftInput.setText(slot.swipeLeftText)
        swipeRightInput.setText(slot.swipeRightText)

        val mode = editorView.findViewById<Spinner>(R.id.sp_multifunction_mode)
        mode.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, listOf("Classic", "Popup"))
        mode.setSelection(MultifunctionMode.entries.indexOf(slot.multifunctionMode))
        val classicEditor = editorView.findViewById<View>(R.id.classic_multifunction_editor)
        val popupHost = editorView.findViewById<android.widget.FrameLayout>(R.id.popup_multifunction_editor)
        var popupEditor: PopupActionEditorView? = null
        val keyView = (previewContainer.getChildAt(row) as? ViewGroup)?.getChildAt(column)
        val keyHeight = keyView?.height?.takeIf { it > 0 } ?: (48 * resources.displayMetrics.density).toInt()
        val defaultPopup = KeyPreviewMetrics.initialPopup(this, keyHeight,
            slot.defaultLongPressItem?.previewText() ?: slot.displayText())
        fun updateMode() {
            val popup = MultifunctionMode.entries[mode.selectedItemPosition] == MultifunctionMode.POPUP
            if (popup && popupEditor == null) {
                val appearance = PageGroupManager.active(this).appearance
                popupEditor = PopupActionEditorView(this, slot.popupConfiguration ?: defaultPopup).also {
                    it.resetConfiguration = defaultPopup
                    it.setPopupColors(Color.parseColor(appearance.popupBackgroundColor), Color.parseColor(appearance.popupSymbolColor))
                    it.setPointerColors(Color.parseColor(appearance.pointerAxisColor), Color.parseColor(appearance.pointerCrosshairColor), appearance.usePointerDifferenceBlend)
                    popupHost.addView(it)
                }
            }
            classicEditor.visibility = if (popup) View.GONE else View.VISIBLE
            popupHost.visibility = if (popup) View.VISIBLE else View.GONE
        }
        mode.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) = updateMode()
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        updateMode()

        val types = editorView.findViewById<Spinner>(R.id.sp_key_type)
        val behavior = editorView.findViewById<Spinner>(R.id.sp_text_behavior)
        behavior.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, TextBehavior.entries.map { it.title })
        behavior.setSelection(TextBehavior.entries.indexOf(slot.textBehavior))
        val help = editorView.findViewById<TextView>(R.id.tv_key_help)
        val error = editorView.findViewById<TextView>(R.id.tv_key_error)
        val actions = KeyAction.entries
        input.setText(slot.text)
        input.setSelection(input.text.length)
        types.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, actions.map { it.title }).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        swipeLeftTypes.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, actions.map { it.title }).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        swipeLeftTypes.setSelection(actions.indexOf(slot.swipeLeftAction))

        swipeRightTypes.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, actions.map { it.title }).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        swipeRightTypes.setSelection(actions.indexOf(slot.swipeRightAction))

        fun queueSource() = slot.copy(action = actions.getOrNull(types.selectedItemPosition) ?: slot.action)
        fun refreshQueueSummary() {
            val source = queueSource()
            val items = editedQueue?.first ?: source.effectiveLongPressItems
            val index = editedQueue?.second ?: source.effectiveLongPressDefaultIndex
            queueSummary.text = if (items.isEmpty()) getString(R.string.classic_queue_empty)
                else getString(R.string.classic_queue_summary, items.size, items.getOrNull(index)?.description().orEmpty())
        }
        queueButton.setOnClickListener {
            val source = queueSource()
            ClassicLongPressEditor.show(this, editedQueue?.first ?: source.effectiveLongPressItems,
                editedQueue?.second ?: source.effectiveLongPressDefaultIndex) { items, index ->
                editedQueue = items to index
                refreshQueueSummary()
            }
        }
        fun updateEditor() {
            val action = actions[types.selectedItemPosition]
            input.visibility = if (action == KeyAction.TEXT) View.VISIBLE else View.GONE
            behavior.visibility = View.GONE
            help.text = action.help
            error.visibility = View.GONE
            refreshQueueSummary()
        }
        fun updateSwipeEditors() {
            val slAction = actions[swipeLeftTypes.selectedItemPosition]
            swipeLeftInput.visibility = if (slAction == KeyAction.TEXT) View.VISIBLE else View.GONE

            val srAction = actions[swipeRightTypes.selectedItemPosition]
            swipeRightInput.visibility = if (srAction == KeyAction.TEXT) View.VISIBLE else View.GONE
        }

        types.setSelection(actions.indexOf(slot.action))
        types.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) = updateEditor()
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        swipeLeftTypes.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) = updateSwipeEditors()
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        swipeRightTypes.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) = updateSwipeEditors()
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }

        updateEditor()
        updateSwipeEditors()
        fun currentDraft(): KeySlot {
            val action = actions[types.selectedItemPosition]
            val slAction = actions[swipeLeftTypes.selectedItemPosition]
            val srAction = actions[swipeRightTypes.selectedItemPosition]
            val draft = slot.copy(
                action = action, text = if (action == slot.action && input.text.toString() == slot.text) slot.text else if (action == KeyAction.TEXT) input.text.toString() else "",
                textBehavior = TextBehavior.entries[behavior.selectedItemPosition],
                swipeLeftAction = slAction,
                swipeLeftText = if (slAction == slot.swipeLeftAction && swipeLeftInput.text.toString() == slot.swipeLeftText) slot.swipeLeftText else if (slAction == KeyAction.TEXT) swipeLeftInput.text.toString() else "",
                swipeRightAction = srAction,
                swipeRightText = if (srAction == slot.swipeRightAction && swipeRightInput.text.toString() == slot.swipeRightText) slot.swipeRightText else if (srAction == KeyAction.TEXT) swipeRightInput.text.toString() else "",
                multifunctionMode = MultifunctionMode.entries[mode.selectedItemPosition],
                popupConfiguration = popupEditor?.configuration ?: slot.popupConfiguration)
            return editedQueue?.let { draft.withLongPressQueue(it.first, it.second) } ?: draft
        }
        fun showOperationUndo(message: Int, undo: () -> Unit) {
            com.google.android.material.snackbar.Snackbar.make(findViewById(android.R.id.content), message,
                com.google.android.material.snackbar.Snackbar.LENGTH_LONG)
                .setAction(R.string.popup_edit_undo) { undo() }.show()
        }
        var completed = false
        fun cancelEditing() {
            if (completed) return
            completed = true
            if (popupEditor != null || slot.multifunctionMode == MultifunctionMode.POPUP) {
                val draft = currentDraft()
                showOperationUndo(R.string.popup_edit_cancelled) {
                    val current = LayoutFileManager.loadLayout(this, filename)?.rows?.getOrNull(row)?.slots?.getOrNull(column)
                    if (editingFilename == filename && current == originalSlot) showKeyEditor(row, column, draft)
                    else Toast.makeText(this, R.string.popup_edit_conflict, Toast.LENGTH_SHORT).show()
                }
            }
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Row ${row + 1} · Key ${column + 1}")
            .setMessage(R.string.key_edit_message)
            .setView(editorView)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save", null)
            .create()
        dialog.setOnCancelListener { cancelEditing() }
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener { cancelEditing(); dialog.dismiss() }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                try {
                    val draft = currentDraft()
                    val saved = if (draft.multifunctionMode == MultifunctionMode.POPUP)
                        draft.copy(popupConfiguration = draft.popupConfiguration?.let(PopupGeometry::filterForSave))
                    else draft
                    replaceEditedSlot(filename, row, column, originalSlot, saved)
                    clearedLayout = null
                    refreshPreview()
                    completed = true
                    dialog.dismiss()
                    if (popupEditor != null || slot.multifunctionMode == MultifunctionMode.POPUP) {
                        showOperationUndo(R.string.popup_edit_saved) {
                            try {
                                replaceEditedSlot(filename, row, column, saved, originalSlot)
                                refreshPreview()
                            } catch (_: Exception) {
                                Toast.makeText(this, R.string.popup_edit_conflict, Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                } catch (e: Exception) {
                    error.text = "Failed to save: ${e.message}"
                    error.visibility = View.VISIBLE
                }
            }
        }
        dialog.show()
    }

    /** An operation-level Undo may only restore its own key, never overwrite later layout edits. */
    private fun replaceEditedSlot(filename: String, row: Int, column: Int, expected: KeySlot, replacement: KeySlot) {
        val current = requireNotNull(LayoutFileManager.loadLayout(this, filename))
        check(current.rows.getOrNull(row)?.slots?.getOrNull(column) == expected) { "Key settings have changed" }
        LayoutFileManager.saveLayout(this, filename, current.copy(rows = current.rows.mapIndexed { r, value ->
            if (r != row) value else value.copy(slots = value.slots.mapIndexed { c, key -> if (c == column) replacement else key })
        }))
    }

    private fun showNewLayoutDialog() {
        val content = layoutInflater.inflate(R.layout.dialog_new_layout, null)
        val nameInput = content.findViewById<EditText>(R.id.et_layout_name)
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.new_layout_title)
            .setMessage(R.string.new_layout_message)
            .setView(content)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Create", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                try {
                    val filename = LayoutFileManager.createBlankLayout(this, nameInput.text.toString())
                    editingFilename = filename
                    clearedLayout = null
                    refreshGroupUi()
                    dialog.dismiss()
                    Toast.makeText(this, "Created $filename", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    nameInput.error = "Failed to create layout: ${e.message}"
                }
            }
        }
        dialog.show()
    }

    private fun showRenameLayoutDialog() {
        val filename = editingFilename ?: return
        val currentDisplayName = filename.removeSuffix(".json")
        val content = layoutInflater.inflate(R.layout.dialog_new_layout, null)
        val nameInput = content.findViewById<EditText>(R.id.et_layout_name)
        nameInput.setText(currentDisplayName)
        nameInput.selectAll()
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.rename_layout)
            .setMessage(R.string.rename_layout_message)
            .setView(content)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                try {
                    val newFilename = LayoutFileManager.renameLayout(this, filename, nameInput.text.toString())
                    editingFilename = newFilename
                    clearedLayout = null
                    refreshGroupUi()
                    dialog.dismiss()
                } catch (e: Exception) {
                    nameInput.error = e.message
                }
            }
        }
        dialog.show()
    }

    private fun deleteCurrentLayout() {
        val filename = editingFilename ?: return
        AlertDialog.Builder(this)
            .setTitle(R.string.delete_layout_title)
            .setMessage(getString(R.string.delete_layout_message, filename))
            .setNegativeButton("Cancel", null)
            .setPositiveButton(R.string.delete_layout_confirm) { _, _ ->
                if (LayoutFileManager.deleteLayout(this, filename)) {
                    clearedLayout = null
                    refreshGroupUi()
                    Toast.makeText(this, R.string.delete_layout_success, Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, R.string.delete_layout_failed, Toast.LENGTH_LONG).show()
                }
            }.show()
    }

    private fun clearCurrentLayout() {
        val filename = editingFilename ?: return
        try {
            val original = requireNotNull(LayoutFileManager.loadLayout(this, filename)) { "Unable to read layout" }
            val blank = original.cleared()
            if (original == blank) {
                Toast.makeText(this, R.string.layout_already_empty, Toast.LENGTH_SHORT).show()
                return
            }
            LayoutFileManager.saveLayout(this, filename, blank)
            clearedLayout = ClearedLayout(filename, original)
            refreshPreview()
            Toast.makeText(this, R.string.layout_cleared, Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Failed to clear layout: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun undoClear() {
        val snapshot = clearedLayout ?: return
        val activeFile = editingFilename
        if (activeFile != snapshot.filename) {
            clearedLayout = null
            refreshPreview()
            return
        }
        try {
            val current = LayoutFileManager.loadLayout(this, snapshot.filename)
            if (current != snapshot.original.cleared()) {
                clearedLayout = null
                refreshPreview()
                Toast.makeText(this, "Layout has changed. Undo is no longer available.", Toast.LENGTH_SHORT).show()
                return
            }
            LayoutFileManager.saveLayout(this, snapshot.filename, snapshot.original)
            clearedLayout = null
            refreshPreview()
            Toast.makeText(this, R.string.layout_restored, Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Failed to restore layout: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    override fun onRetainNonConfigurationInstance(): Any = RetainedState(clearedLayout, groupTransfer)

    override fun onDestroy() {
        groupTransfer.detach(this)
        transferDialog?.setOnCancelListener(null)
        transferDialog?.dismiss()
        transferDialog = null
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("pending_export", pendingExport)
        outState.putString("editing_filename", editingFilename)
        outState.putBoolean("all_pages", allPages.isChecked)
        outState.putBoolean("page_picker_pending", pagePickerPending)
        // Validated page content stays only in the retained controller, never in a saved Bundle.
        outState.putString("group_transfer_phase", groupTransfer.state.phase.name)
        super.onSaveInstanceState(outState)
    }

    private fun startImport() {
        if (groupTransfer.state.busy || pagePickerPending) return
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            type = "application/json"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            addCategory(Intent.CATEGORY_OPENABLE)
        }
        pagePickerPending = true
        try { startActivityForResult(intent, IMPORT_REQUEST_CODE) }
        catch (_: android.content.ActivityNotFoundException) {
            pagePickerPending = false
            Toast.makeText(this, R.string.group_transfer_picker_failed, Toast.LENGTH_LONG).show()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == GROUP_IMPORT_REQUEST_CODE) {
            completeGroupImport(resultCode, data?.data)
            return
        }
        if (requestCode == GROUP_EXPORT_REQUEST_CODE) {
            if (!isDestroyed && !isFinishing) groupTransfer.exportPicked(data?.data?.takeIf { resultCode == RESULT_OK })
            return
        }
        if (requestCode == EXPORT_REQUEST_CODE || requestCode == IMPORT_REQUEST_CODE) pagePickerPending = false
        if (requestCode == EXPORT_REQUEST_CODE) {
            if (resultCode == RESULT_OK) {
                try {
                    val uri = requireNotNull(data?.data) { "No file selected" }
                    val json = requireNotNull(pendingExport) { "Please export again" }
                    val stream = requireNotNull(contentResolver.openOutputStream(uri, "wt")) { "Unable to open file" }
                    stream.bufferedWriter(Charsets.UTF_8).use { it.write(json) }
                    Toast.makeText(this, "Configuration exported", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    Toast.makeText(this, "Failed to export: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
            pendingExport = null
        }
        if (requestCode == IMPORT_REQUEST_CODE && resultCode == RESULT_OK) {
            data?.selectedImportUris()?.takeIf { it.isNotEmpty() }?.let { importFiles(it) }
        }
    }

    private fun importFiles(uris: List<Uri>) {
        var imported = 0
        var lastFilename: String? = null
        val failures = mutableListOf<String>()
        uris.forEach { uri ->
            val sourceName = sourceFileName(uri)
            try {
                lastFilename = requireNotNull(contentResolver.openInputStream(uri)) { "Unable to read file" }
                    .use { LayoutFileManager.importLayout(this, it, sourceName) }
                imported++
            } catch (e: Exception) {
                failures.add("${sourceName ?: uri.lastPathSegment ?: "File"}: ${e.message}")
            }
        }
        if (imported > 0) {
            clearedLayout = null
            editingFilename = lastFilename
            refreshGroupUi()
        }
        val summary = "Imported $imported/${uris.size} keyboard pages" +
            (lastFilename?.let { "; active: $it" } ?: "")
        if (failures.isEmpty()) {
            Toast.makeText(this, summary, Toast.LENGTH_LONG).show()
        } else {
            AlertDialog.Builder(this).setTitle("Import results")
                .setMessage(summary + "\n\n" + failures.joinToString("\n"))
                .setPositiveButton("OK", null).show()
        }
    }

    private fun sourceFileName(uri: Uri): String? = try {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (column >= 0 && cursor.moveToFirst()) cursor.getString(column)?.takeIf { it.isNotBlank() } else null
        }
    } catch (_: Exception) {
        null
    }

    private fun startExport() {
        if (groupTransfer.state.busy || pagePickerPending) return
        val filename = editingFilename ?: return
        val layout = LayoutFileManager.loadLayout(this, filename)
        if (layout != null) {
            pendingExport = JSONObject().apply {
                put("version", 4)
                put("layout", JSONObject(layout.toJson()))
            }.toString(2)
            pagePickerPending = true
            try { startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                type = "application/json"
                addCategory(Intent.CATEGORY_OPENABLE)
                putExtra(Intent.EXTRA_TITLE, filename)
            }, EXPORT_REQUEST_CODE) }
            catch (_: android.content.ActivityNotFoundException) {
                pendingExport = null
                pagePickerPending = false
                Toast.makeText(this, R.string.group_transfer_picker_failed, Toast.LENGTH_LONG).show()
            }
        }
    }

    internal fun launchGroupImport(launch: (Intent) -> Unit = { startActivityForResult(it, GROUP_IMPORT_REQUEST_CODE) }) {
        if (isDestroyed || isFinishing || pagePickerPending || !groupTransfer.beginImport()) return
        try { launch(groupFolderIntent()) }
        catch (_: Exception) { groupTransfer.pickerFailed() }
    }

    internal fun completeGroupImport(resultCode: Int, uri: Uri?, source: (Context, Uri) -> PageGroupTransfer.SourceFolder = PageGroupDocuments::source) {
        if (isDestroyed || isFinishing) return
        groupTransfer.importPicked(uri?.takeIf { resultCode == RESULT_OK }, source)
    }

    internal fun confirmGroupImport(): Boolean = !isDestroyed && !isFinishing && groupTransfer.confirmImport()

    private fun launchGroupExport() {
        if (isDestroyed || isFinishing || pagePickerPending) return
        groupTransfer.beginExport(PageGroupManager.active(this).id)
    }

    private fun groupFolderIntent() = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
    }

    private fun renderGroupTransfer() {
        if (isDestroyed || isFinishing) return
        val state = groupTransfer.state
        findViewById<Button>(R.id.btn_import_group).isEnabled = !state.busy
        findViewById<Button>(R.id.btn_export_group).isEnabled = !state.busy
        if (transferDialogPhase != state.phase) {
            transferDialog?.setOnCancelListener(null)
            transferDialog?.dismiss()
            transferDialog = null
            transferDialogPhase = state.phase
            if (state.working) {
                transferDialog = AlertDialog.Builder(this)
                    .setMessage(R.string.group_transfer_working).setCancelable(false).show()
            } else if (state.phase == PageGroupTransferController.Phase.CONFIRMING) {
                transferDialog = AlertDialog.Builder(this).setTitle(R.string.import_page_group)
                    .setMessage(getString(R.string.group_import_confirm, state.folderName, state.pageCount))
                    .setNegativeButton(android.R.string.cancel) { _, _ -> groupTransfer.cancelConfirmation() }
                    .setPositiveButton(R.string.import_page_group) { _, _ -> confirmGroupImport() }
                    .setOnCancelListener { groupTransfer.cancelConfirmation() }.show()
            }
        }
        if (groupTransfer.takeExportPicker()) {
            try { startActivityForResult(groupFolderIntent(), GROUP_EXPORT_REQUEST_CODE) }
            catch (_: Exception) { groupTransfer.pickerFailed() }
        }
        groupTransfer.takeCompletion()?.let { result ->
            if (result.needsRefresh) {
                clearedLayout = null
                editingFilename = null
                refreshGroupUi()
            }
            Toast.makeText(this, result.message, Toast.LENGTH_LONG).show()
        }
    }

}
