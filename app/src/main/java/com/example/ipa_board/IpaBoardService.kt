package com.example.ipa_board

import android.content.ComponentName
import android.content.ClipboardManager
import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.text.InputType
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.widget.*
import com.example.ipa_board.bluetooth.RemoteKeyboardEditText
import com.example.ipa_board.bluetooth.RemoteTouchpad
import com.example.ipa_board.ime.*
import com.example.ipa_board.emoji.*
import com.example.ipa_board.diagnostics.*
import com.example.ipa_board.kaomoji.*
import com.example.ipa_board.clipboard.*
import com.example.ipa_board.calculator.*
import com.example.ipa_board.SettingsConstants.PREFS_NAME
import com.example.ipa_board.SettingsConstants.KEY_LAYOUT_REVISION
import com.example.ipa_board.SettingsConstants.KEY_ACTIVE_LAYOUT_FILE
import com.example.ipa_board.SettingsConstants.KEY_SHIFT_SHORTCUTS
import com.example.ipa_board.SettingsConstants.KEY_CTRL_SHORTCUTS
import java.util.Locale

class IpaBoardService : InputMethodService() {
    // DIAGNOSTICS: scoped to this service and the opt-in diagnostics setting.
    private val imeSelectionDiagnostics by lazy {
        ImeSelectionDiagnostics(this, ComponentName(this, IpaBoardService::class.java))
    }
    private val calculatorSession = CalculatorSession()
    private var chrome: ImeChromeView? = null
    private lateinit var prefs: SharedPreferences
    private val remoteKeyboardMode by lazy { RemoteKeyboardMode(prefs) }
    private val pageEngineBindings by lazy { PageEngineBindingController(EngineSettings.preferences(this)) }
    private val widthSwap = WidthSwapController()
    private val inputController = KeyboardInputController(commitText = ::commitWidthText)
    private lateinit var engines: EngineCoordinator
    private lateinit var composition: CompositionController
    private val emojiRepository by lazy { EmojiCatalogRepository.getInstance(this) }
    private val kaomojiRepository by lazy { KaomojiRepository(this) }
    private val assetExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val assetHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var emojiRequest = 0L
    private var assetsClosed = false
    private var engineStatus = "Loading Dictionary"
    private var isCalcEngineEnabled = false
    private lateinit var keyboardConfiguration: Configuration
    private var resizingEditor: EditorInfo? = null
    private var directOnly = false
    private var consumedPanelBack = false
    private var panelBackRegistered = false
    private var filterPage: String? = null
    private var filterBinding: PageEngineBinding? = null
    private var filterScope: FilterScope? = null
    private val candidateFilters = CandidateFilters()
    private var filterMenu: CandidateFilterMenu? = null
    private var loadingHanIndex = false
    private var hanIndexFailed = false
    private var menuPopup: PopupWindow? = null
    private val panelBackCallback = android.window.OnBackInvokedCallback { returnFromPanel() }
    private val clipboard by lazy { getSystemService(ClipboardManager::class.java) }
    private val clipboardRepository by lazy { ClipboardRepository(this) }
    private var clipboardPanel: ClipboardPanelView? = null
    private var dashboardPanel: EngineDashboardView? = null
    private var stopDashboardObservation: (() -> Unit)? = null

    private data class QuickPasteState(
        val text: String,
        val timestamp: Long,
        var remainingUses: Int
    )
    private var quickPasteState: QuickPasteState? = null
    private val quickPasteHandler = Handler(Looper.getMainLooper())
    private var quickPasteRunnable: Runnable? = null

    private val clipboardListener = ClipboardManager.OnPrimaryClipChangedListener {
        onClipboardChanged()
    }
    private val clipboardObservation by lazy {
        ClipboardObservation(
            subscribe = { clipboard.addPrimaryClipChangedListener(clipboardListener) },
            unsubscribe = { clipboard.removePrimaryClipChangedListener(clipboardListener) }
        )
    }
    internal fun onClipboardChanged(readClip: () -> android.content.ClipData? = { clipboard.primaryClip }) {
        // Ignore a callback already queued when observation was disabled or the service destroyed.
        if (clipboardObservation.isListening) syncClipboardHistory(readClip)
    }
    private fun syncClipboardHistory(readClip: () -> android.content.ClipData? = { clipboard.primaryClip }) {
        val clip = try { readClip() } catch (_: SecurityException) { null }
        val text = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).text?.toString() else null
        val sensitive = clip?.description?.extras?.getBoolean("android.content.extra.IS_SENSITIVE", false) == true
        if (clip != null && !text.isNullOrEmpty()) {
            if (clipboardRepository.syncSystemClip(text, clip.description.timestamp, sensitive) != null) {
                onNewClipCopied(text)
            }
        }
    }

    // The reader seam allows synthetic ClipData tests without touching the system clipboard.
    internal fun syncClipboardOnInputViewStart(readClip: () -> android.content.ClipData? = { clipboard.primaryClip }) {
        if (!prefs.getBoolean(SettingsConstants.KEY_CLIPBOARD_SYNC_ON_START, true)) return
        // DIAGNOSTICS: removable timing wrapper; synchronization also runs with logging disabled.
        AppDiagnostics.measure(DiagnosticComponent.CLIPBOARD, DiagnosticStage.STARTUP_SYNC) {
            syncClipboardHistory(readClip)
        }
    }

    private fun onNewClipCopied(text: String) {
        val enabled = prefs.getBoolean(SettingsConstants.KEY_QUICK_PASTE_ENABLED, true)
        if (!enabled) {
            quickPasteState = null
            updateQuickPasteStatus()
            return
        }
        val usageType = prefs.getString(SettingsConstants.KEY_QUICK_PASTE_USAGE_TYPE, "CUSTOM") ?: "CUSTOM"
        val usageTimes = prefs.getInt(SettingsConstants.KEY_QUICK_PASTE_USAGE_TIMES, 1)
        val allowedUses = if (usageType == "NEVER_EXHAUSTED") Int.MAX_VALUE else usageTimes

        quickPasteState = QuickPasteState(text, System.currentTimeMillis(), allowedUses)

        quickPasteRunnable?.let { quickPasteHandler.removeCallbacks(it) }
        val retentionType = prefs.getString(SettingsConstants.KEY_QUICK_PASTE_RETENTION_TYPE, "CUSTOM") ?: "CUSTOM"
        val retentionSeconds = prefs.getInt(SettingsConstants.KEY_QUICK_PASTE_RETENTION_SECONDS, 60)
        if (retentionType == "CUSTOM" && retentionSeconds > 0) {
            val runnable = Runnable { updateQuickPasteStatus() }
            quickPasteRunnable = runnable
            quickPasteHandler.postDelayed(runnable, retentionSeconds * 1000L)
        }

        updateQuickPasteStatus()
    }

    private fun clearQuickPasteStatus() {
        val view = chrome ?: return
        if (view.panel != ImeChromeView.Panel.KEYBOARD && view.panel != ImeChromeView.Panel.CLIPBOARD) return
        view.onStatusClick = null
        when (view.panel) {
            ImeChromeView.Panel.KEYBOARD -> view.status.text = if (directOnly) "Direct Input" else engineStatus
            ImeChromeView.Panel.CLIPBOARD -> view.status.text = "Clipboard"
            else -> Unit
        }
    }

    private fun updateQuickPasteStatus() {
        val view = chrome ?: return
        val state = quickPasteState
        val enabled = prefs.getBoolean(SettingsConstants.KEY_QUICK_PASTE_ENABLED, true)

        if (!enabled || state == null) {
            if (!enabled) quickPasteState = null
            clearQuickPasteStatus()
            return
        }

        if (view.panel != ImeChromeView.Panel.KEYBOARD && view.panel != ImeChromeView.Panel.CLIPBOARD) {
            return
        }

        val now = System.currentTimeMillis()
        val retentionType = prefs.getString(SettingsConstants.KEY_QUICK_PASTE_RETENTION_TYPE, "CUSTOM") ?: "CUSTOM"
        val retentionSeconds = prefs.getInt(SettingsConstants.KEY_QUICK_PASTE_RETENTION_SECONDS, 60)

        var isValid = state.remainingUses > 0
        if (isValid && retentionType == "CUSTOM") {
            if ((now - state.timestamp) > retentionSeconds * 1000L) {
                isValid = false
            }
        } else if (isValid && retentionType == "UNTIL_DISAPPEAR") {
            val exists = clipboardRepository.getItems().any { it.text == state.text }
            if (!exists) {
                isValid = false
            }
        }

        if (!isValid) {
            quickPasteState = null
            clearQuickPasteStatus()
            return
        }

        val snippet = state.text.replace('\n', ' ').trim().let {
            if (it.length > 18) it.take(18) + "…" else it
        }
        view.status.text = snippet
        view.onStatusClick = quickPasteClick@{
            // Revalidate in case this callback outlives a panel transition or expiry.
            updateQuickPasteStatus()
            if (quickPasteState !== state || state.remainingUses <= 0) return@quickPasteClick
            if (composition.literal()) {
                currentInputConnection?.commitText(state.text, 1)
            }
            val usageType = prefs.getString(SettingsConstants.KEY_QUICK_PASTE_USAGE_TYPE, "CUSTOM") ?: "CUSTOM"
            if (usageType != "NEVER_EXHAUSTED") {
                state.remainingUses--
            }
            updateQuickPasteStatus()
        }
    }

    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == DebugDiagnosticsSettings.KEY_ENABLED) {
            AppDiagnostics.configure(prefs)
            imeSelectionDiagnostics.sync()
        }
        if (key == SettingsConstants.KEY_CLIPBOARD_SYNC_ON_START) {
            clipboardObservation.setSyncEnabled(prefs.getBoolean(key, true))
        }
        if (key == ClipboardRepository.KEY_CLIPBOARD_ITEMS) {
            clipboardPanel?.refreshList()
            updateQuickPasteStatus()
        }
        if (key == com.example.ipa_board.shortcuts.ReplacementSettings.KEY && ::composition.isInitialized) refreshCandidates()
        if (key == MultifunctionBarSettings.KEY_BINDINGS) {
            // Rebind only the toolbar: editing shortcuts must not reset modifiers, composition,
            // the open panel, or its custom status controls.
            chrome?.setBarBindings(MultifunctionBarSettings.load(this))
        }
        if (key == RemoteKeyboardMode.KEY_SNAPSHOT) applySettings()
        if (key == EngineFeature.CALCULATOR.key) {
            chrome?.setCalculatorEnabled(calculatorEnabled())
            refreshCandidates()
        }
        if (key in setOf(SettingsConstants.KEY_PAGE_GROUP_STATE, KEY_LAYOUT_REVISION, KEY_ACTIVE_LAYOUT_FILE, KEY_SHIFT_SHORTCUTS, KEY_CTRL_SHORTCUTS,
            SettingsConstants.KEY_QUICK_PASTE_ENABLED, SettingsConstants.KEY_QUICK_PASTE_RETENTION_TYPE, SettingsConstants.KEY_QUICK_PASTE_RETENTION_SECONDS,
            SettingsConstants.KEY_QUICK_PASTE_USAGE_TYPE, SettingsConstants.KEY_QUICK_PASTE_USAGE_TIMES)) {
            if (key == KEY_ACTIVE_LAYOUT_FILE || key == KEY_LAYOUT_REVISION) inputController.reset()
            applySettings()
            updateQuickPasteStatus()
            if (key in setOf(KEY_LAYOUT_REVISION, KEY_ACTIVE_LAYOUT_FILE, SettingsConstants.KEY_PAGE_GROUP_STATE) && chrome?.panel == ImeChromeView.Panel.PAGES) showPages()
        }
    }
    override fun onCreate() {
        super.onCreate()
        keyboardConfiguration = Configuration(resources.configuration)
        // DIAGNOSTICS: initialize the local log sink before any IME lifecycle points are emitted.
        AppDiagnostics.configure(this)
        LayoutFileManager.initDefaultLayout(this)
        prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.registerOnSharedPreferenceChangeListener(prefsListener)
        imeSelectionDiagnostics.capture(DiagnosticStage.IME_CREATED)
        imeSelectionDiagnostics.sync()
        composition = CompositionController({ currentInputConnection }, { id, raw ->
            engines.query(id, if (directOnly) "" else raw, if (directOnly) "" else composition.beforeCursor,
                if (directOnly) "" else composition.afterCursor)
        }, { refreshCandidates() }, contextAllowed = { !directOnly },
            initialInlineEnabled = prefs.getBoolean(SettingsConstants.KEY_INLINE_PREEDIT_ENABLED, true))
        engines = EngineCoordinator(this) { id, candidates, state ->
            engineStatus = state
            composition.acceptResults(id, candidates)
            refreshCandidates()
        }.apply { onCompositionPolicyChanged = composition::invalidateCandidatesAndRequery }
        // Capture copies even before the first input view opens. Android still controls access
        // (normally the current/default IME); this cannot retrieve overwritten system history.
        clipboardObservation.start(prefs.getBoolean(SettingsConstants.KEY_CLIPBOARD_SYNC_ON_START, true))
    }
    override fun onCreateInputView(): View {
        menuPopup?.dismiss()
        clipboardPanel = null
        closeDashboardObservation()
        return ImeChromeView(this) { width -> SplitPortraitWidth.record(this, width) }.also { view ->
            chrome = view
            view.setBarBindings(MultifunctionBarSettings.load(this))
            view.onKeyBinding = { handleKey(it.asKeySlot()) }
            view.onCalculatorToggle = {
                toggleCalculator()
            }
            view.onRemoteKeyboardToggle = { toggleRemoteKeyboard() }
            view.onWidthSwapToggle = { toggleWidthSwap() }
            view.onPreeditModeToggle = { togglePreeditMode() }
            view.onCandidate = { candidate, generation -> if (composition.select(candidate, generation)) view.showPanel(ImeChromeView.Panel.KEYBOARD) }
            view.onLiteral = { if (composition.literal()) view.showPanel(ImeChromeView.Panel.KEYBOARD) }
            view.onPanel = { panel ->
                menuPopup?.dismiss()
                if (panel == ImeChromeView.Panel.CANDIDATES || filterScope != null) refreshCandidates()
                updatePanelBack(panel != ImeChromeView.Panel.KEYBOARD)
                if (panel != ImeChromeView.Panel.ENGINE_DASHBOARD) closeDashboardObservation()
                if (panel != ImeChromeView.Panel.CLIPBOARD) {
                    clipboardPanel?.commitPendingDelete()
                    clipboardPanel = null
                }
                when (panel) {
                    ImeChromeView.Panel.CLIPBOARD -> {
                        showClipboard()
                        updateQuickPasteStatus()
                    }
                    ImeChromeView.Panel.ENGINE_DASHBOARD -> showEngineDashboard()
                    ImeChromeView.Panel.PAGES -> showPages()
                    ImeChromeView.Panel.EMOJI -> showEmoji()
                    ImeChromeView.Panel.KAOMOJI -> showKaomojiPanel()
                    ImeChromeView.Panel.KEYBOARD -> updateQuickPasteStatus()
                    else -> Unit
                }
            }
            applySettings(); refreshCandidates()
            engines.start()
        }
    }
    private fun calculatorEnabled() = isCalcEngineEnabled && EngineSettings.enabled(this, EngineFeature.CALCULATOR)
    private fun acceptWidthInput(input: WidthSwapController.PreparedInput) {
        if (widthSwap.accepted(input)) chrome?.setWidthSwapState(widthSwap.state)
    }

    private fun commitWidthText(connection: InputConnection, text: String): Boolean {
        if (!composition.literal()) return false
        val input = widthSwap.prepare(text)
        if (!connection.commitText(input.text, 1)) return false
        acceptWidthInput(input)
        return true
    }

    private fun composeWidthText(text: String): Boolean {
        val input = widthSwap.prepare(text)
        if (!composition.input(input.text)) return false
        acceptWidthInput(input)
        return true
    }

    private fun confirmWithSpace(): Boolean {
        val input = widthSwap.prepare(" ")
        val result = composition.space(input.text)
        if (result.insertedSpace) acceptWidthInput(input)
        return result.handled
    }

    private fun toggleWidthSwap() {
        if (widthSwap.state == WidthSwapState.OFF &&
            composition.transformSelection(CharacterWidthConverter::swap) == SelectionTransformResult.FAILED) return
        widthSwap.cycle()
        chrome?.setWidthSwapState(widthSwap.state)
        refreshCandidates()
    }
    private fun togglePreeditMode() {
        if (!composition.setInlineEnabled(!composition.inlineEnabled)) return
        prefs.edit().putBoolean(SettingsConstants.KEY_INLINE_PREEDIT_ENABLED, composition.inlineEnabled).apply()
        chrome?.setInlinePreeditEnabled(composition.inlineEnabled)
        refreshCandidates()
        Toast.makeText(this, if (composition.inlineEnabled) "预编辑：内联" else "预编辑：非内联", Toast.LENGTH_SHORT).show()
    }
    private fun toggleRemoteKeyboard() {
        applyRemoteKeyboardResult(remoteKeyboardMode.toggle())
    }
    private fun applyRemoteKeyboardResult(result: RemoteKeyboardMode.Result) {
        // DIAGNOSTICS: removable fixed-code reporting; never log the saved engine choices.
        if (result == RemoteKeyboardMode.Result.STORAGE_FAILED) {
            AppDiagnostics.signal(DiagnosticComponent.IME, DiagnosticStage.SAVE, DiagnosticKind.IO)
        } else if (result == RemoteKeyboardMode.Result.INVALID_STATE) {
            AppDiagnostics.signal(DiagnosticComponent.IME, DiagnosticStage.LOAD, DiagnosticKind.INVALID_DATA)
        }
        val message = when (result) {
            RemoteKeyboardMode.Result.ENABLED -> R.string.remote_keyboard_enabled
            RemoteKeyboardMode.Result.RESTORED -> R.string.remote_keyboard_restored
            RemoteKeyboardMode.Result.STORAGE_FAILED -> R.string.remote_keyboard_storage_failed
            RemoteKeyboardMode.Result.INVALID_STATE -> R.string.remote_keyboard_invalid_state
            RemoteKeyboardMode.Result.UNCHANGED -> return
        }
        // Keep the pending input intact. EngineCoordinator observes the atomic preference change,
        // re-queries the current composition and rejects replies from the previous request.
        applySettings()
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
    private fun toggleCalculator() {
        if (!EngineSettings.enabled(this, EngineFeature.CALCULATOR)) {
            Toast.makeText(this, "Calculator is disabled in Engine Management", Toast.LENGTH_SHORT).show()
            return
        }
        isCalcEngineEnabled = !isCalcEngineEnabled
        chrome?.setCalculatorEnabled(calculatorEnabled())
        refreshCandidates()
    }
    private fun refreshCandidates() {
        val raw = composition.raw
        val baseStatus = if (directOnly) "Direct Input" else engineStatus

        val panel = chrome?.takeIf { it.panel == ImeChromeView.Panel.CANDIDATES }
        val scope = if (panel == null || directOnly) null
            else FilterScope.available(filterPage, filterBinding, raw, engines.policy)
        if (filterScope != scope) {
            if (filterScope != null) menuPopup?.dismiss()
            filterScope = scope
            candidateFilters.clear()
        }
        val originals = candidateFilters.results({ engines.filterSource(it, raw) }, composition.engineCandidates) ?:
            CalculatorCandidates.merge(raw, calculatorEnabled(), composition.engineCandidates, calculatorSession)
        val rules = runCatching { com.example.ipa_board.shortcuts.ReplacementSettings.load(this) }.getOrDefault(emptyList())
        val displayCandidates = com.example.ipa_board.shortcuts.ReplacementRules.append(originals, rules)

        composition.updateCandidates(displayCandidates)
        chrome?.setInlinePreeditEnabled(composition.inlineEnabled)
        chrome?.render(raw, displayCandidates, baseStatus, composition.revision,
            preeditDisplay = composition.displayText,
            preeditCaret = composition.displayCaret)
        if (panel != null) {
            panel.onStatusClick = null
            if (scope == null) panel.status.text = panel.candidateTitle()
            else {
                val selected = scope.kinds.mapNotNull { kind ->
                    candidateFilters.value(kind)?.let { value ->
                        when (kind) {
                            CandidateFilter.TONE -> getString(R.string.terra_tone_title) + " $value"
                            CandidateFilter.STROKE -> HanFilterIndex.symbols(value)
                            CandidateFilter.ENGLISH -> value.lowercase().replaceFirstChar { it.uppercase() }
                            else -> value
                        }
                    }
                }
                panel.status.text = selected.joinToString(" ").ifEmpty { "Filters" } + " ▾"
                panel.onStatusClick = { showFilterMenu(panel, scope) }
                filterMenu?.refresh(hanIndexFailed)
            }
        }
        updateQuickPasteStatus()
    }


    private fun applySettings() {
        val view = chrome ?: return
        val page = PageGroupManager.activeFilename(this)
        val applied = pageEngineBindings.onPage(page, remoteKeyboardMode.active) {
            page?.let { LayoutFileManager.loadLayout(this, it)?.engineBinding }
        }
        if (applied == PageEngineBindingController.Result.STORAGE_FAILED) {
            // DIAGNOSTICS: removable fixed-code reporting; no page ID or engine values are logged.
            AppDiagnostics.signal(DiagnosticComponent.IME, DiagnosticStage.SAVE, DiagnosticKind.IO)
            Toast.makeText(this, R.string.page_engines_storage_failed, Toast.LENGTH_SHORT).show()
        }
        inputController.shiftShortcuts = SettingsConstants.parseShortcutsJson(prefs.getString(KEY_SHIFT_SHORTCUTS, null))
        inputController.ctrlShortcuts = SettingsConstants.parseShortcutsJson(prefs.getString(KEY_CTRL_SHORTCUTS, null))
        val density = resources.displayMetrics.density
        val availableDp = (resources.displayMetrics.heightPixels / density - 180).toInt().coerceAtLeast(100)
        val appearance = PageGroupManager.active(this).appearance
        val height = view.configureKeyboardHeight((appearance.heightDp * density).toInt(),
            (100 * density).toInt()..(availableDp * density).toInt())
        view.setCalculatorEnabled(calculatorEnabled())
        view.setModifiers(inputController.shiftState, inputController.ctrlEnabled)
        view.showPointerLocation = appearance.showPointerLocation
        val pathColor = try { Color.parseColor(appearance.pointerPathColor) } catch (_: Exception) { Color.WHITE }
        val axisColor = try { Color.parseColor(appearance.pointerAxisColor) } catch (_: Exception) { Color.WHITE }
        val crosshairColor = try { Color.parseColor(appearance.pointerCrosshairColor) } catch (_: Exception) { Color.RED }
        view.setPointerColors(pathColor, axisColor, crosshairColor, appearance.usePointerDifferenceBlend)
        view.setRemoteKeyboardEnabled(remoteKeyboardMode.active)
        view.setWidthSwapState(widthSwap.state)
        view.setInlinePreeditEnabled(composition.inlineEnabled)
        view.setKeyboardColors(Color.parseColor(appearance.backgroundColor), Color.parseColor(appearance.symbolColor))
        val layout = LayoutFileManager.activeLayout(this)
        filterPage = page
        filterBinding = layout.engineBinding
        if (view.panel == ImeChromeView.Panel.CANDIDATES) refreshCandidates()
        view.setSplitLayout(layout.split)
        val popupBgColor = try { Color.parseColor(appearance.popupBackgroundColor) } catch (_: Exception) { Color.WHITE }
        val popupSymbolColor = try { Color.parseColor(appearance.popupSymbolColor) } catch (_: Exception) { Color.BLACK }
        KeyboardRenderer.render(this, view.keyboardHost, layout, height, Color.parseColor(appearance.symbolColor),
            popupBgColor = popupBgColor,
            popupSymbolColor = popupSymbolColor,
            shiftState = inputController.shiftState, ctrlEnabled = inputController.ctrlEnabled,
            showKeyPreview = true,
            fontSizeSp = appearance.fontSizeSp,
            showGrid = appearance.showGrid,
            remoteKeyboardEnabled = remoteKeyboardMode.active,
            onKeyQuickSwipeItemClick = { _, _, slot, item -> handleLongPressItem(slot, item) },
            onKeyLongItemClick = { _, _, slot, item -> handleLongPressItem(slot, item) },
            onKeyLongClick = { _, _, slot -> handleLongPress(slot) }) { _, _, slot -> handleKey(slot) }
        view.onKeyboardHeightChanged = { KeyboardRenderer.resizeRows(view.keyboardHost, layout, it) }
    }

    private fun handleLongPressItem(slot: KeySlot, item: LongPressItem) {
        resizingEditor = null
        if (item.action == KeyAction.TEXT && item.text.isNotEmpty()) {
            if (!directOnly) {
                if (composeWidthText(item.text) && inputController.consumeSingleShift()) applySettings()
            } else {
                val ic = currentInputConnection ?: return
                if (commitWidthText(ic, item.text)) {
                    if (inputController.consumeSingleShift()) applySettings()
                }
            }
        } else if (item.action != KeyAction.TEXT) {
            val longPressSlot = KeySlot(
                widthWeight = slot.widthWeight,
                text = "",
                action = item.action,
                textBehavior = slot.textBehavior
            )
            handleKey(longPressSlot)
        }
    }

    private fun handleLongPress(slot: KeySlot) {
        if (!slot.hasLongPress) return
        val item = slot.defaultLongPressItem ?: LongPressItem(text = slot.longPressText, action = slot.longPressAction)
        handleLongPressItem(slot, item)
    }

    private fun handleKey(slot: KeySlot) {
        resizingEditor = null
        when (slot.action) {
            KeyAction.REMOTE_KEYBOARD -> {
                toggleRemoteKeyboard()
                return
            }
            KeyAction.ENGINE_DASHBOARD -> {
                chrome?.showPanel(ImeChromeView.Panel.ENGINE_DASHBOARD)
                return
            }
            KeyAction.EMOJI -> {
                chrome?.showPanel(ImeChromeView.Panel.EMOJI)
                return
            }
            KeyAction.KAOMOJI -> {
                chrome?.showPanel(if (chrome?.panel == ImeChromeView.Panel.KAOMOJI) ImeChromeView.Panel.KEYBOARD else ImeChromeView.Panel.KAOMOJI)
                return
            }
            KeyAction.WIDTH_SWAP -> {
                toggleWidthSwap()
                return
            }
            KeyAction.PREEDIT_MODE -> {
                togglePreeditMode()
                return
            }
            KeyAction.CALCULATOR -> {
                toggleCalculator()
                return
            }
            KeyAction.CANDIDATES -> {
                chrome?.showPanel(if (chrome?.panel == ImeChromeView.Panel.CANDIDATES) ImeChromeView.Panel.KEYBOARD else ImeChromeView.Panel.CANDIDATES)
                return
            }
            KeyAction.CLIPBOARD -> {
                chrome?.showPanel(if (chrome?.panel == ImeChromeView.Panel.CLIPBOARD) ImeChromeView.Panel.KEYBOARD else ImeChromeView.Panel.CLIPBOARD)
                return
            }
            KeyAction.PAGES -> {
                chrome?.showPanel(if (chrome?.panel == ImeChromeView.Panel.PAGES) ImeChromeView.Panel.KEYBOARD else ImeChromeView.Panel.PAGES)
                return
            }
            KeyAction.PREV_PAGE -> {
                val newPage = LayoutFileManager.switchPage(this, forward = false)
                val name = LayoutFileManager.loadLayout(this, newPage)?.name ?: newPage
                Toast.makeText(this, name, Toast.LENGTH_SHORT).show()
                return
            }
            KeyAction.NEXT_PAGE -> {
                val newPage = LayoutFileManager.switchPage(this, forward = true)
                val name = LayoutFileManager.loadLayout(this, newPage)?.name ?: newPage
                Toast.makeText(this, name, Toast.LENGTH_SHORT).show()
                return
            }
            else -> {}
        }
        val ic = currentInputConnection ?: return
        val beforeShiftState = inputController.shiftState
        val beforeShift = inputController.shiftEnabled
        val beforeCtrl = inputController.ctrlEnabled

        val slotText = slot.text
        val activeShortcut = when {
            beforeCtrl && slotText.isNotEmpty() -> inputController.ctrlShortcuts[slotText] ?: inputController.ctrlShortcuts[slotText.lowercase(Locale.ROOT)]
            beforeShift && slotText.isNotEmpty() -> inputController.shiftShortcuts[slotText] ?: inputController.shiftShortcuts[slotText.lowercase(Locale.ROOT)]
            else -> null
        }
        if (activeShortcut != null) {
            fun consumeModifiers() {
                inputController.consumeSingleShift()
                if (beforeCtrl) inputController.handle(KeySlot(1f, action = KeyAction.CTRL), null, null)
                applySettings()
            }
            when (activeShortcut) {
                KeyAction.REMOTE_KEYBOARD -> { consumeModifiers(); toggleRemoteKeyboard(); return }
                KeyAction.ENGINE_DASHBOARD -> { consumeModifiers(); chrome?.showPanel(ImeChromeView.Panel.ENGINE_DASHBOARD); return }
                KeyAction.EMOJI -> { consumeModifiers(); chrome?.showPanel(ImeChromeView.Panel.EMOJI); return }
                KeyAction.KAOMOJI -> { consumeModifiers(); chrome?.showPanel(if (chrome?.panel == ImeChromeView.Panel.KAOMOJI) ImeChromeView.Panel.KEYBOARD else ImeChromeView.Panel.KAOMOJI); return }
                KeyAction.WIDTH_SWAP -> { consumeModifiers(); toggleWidthSwap(); return }
                KeyAction.PREEDIT_MODE -> { consumeModifiers(); togglePreeditMode(); return }
                KeyAction.CALCULATOR -> {
                    consumeModifiers()
                    toggleCalculator()
                    return
                }
                KeyAction.CANDIDATES -> { consumeModifiers(); chrome?.showPanel(if (chrome?.panel == ImeChromeView.Panel.CANDIDATES) ImeChromeView.Panel.KEYBOARD else ImeChromeView.Panel.CANDIDATES); return }
                KeyAction.CLIPBOARD -> { consumeModifiers(); chrome?.showPanel(if (chrome?.panel == ImeChromeView.Panel.CLIPBOARD) ImeChromeView.Panel.KEYBOARD else ImeChromeView.Panel.CLIPBOARD); return }
                KeyAction.PAGES -> { consumeModifiers(); chrome?.showPanel(if (chrome?.panel == ImeChromeView.Panel.PAGES) ImeChromeView.Panel.KEYBOARD else ImeChromeView.Panel.PAGES); return }
                KeyAction.PREV_PAGE -> {
                    consumeModifiers()
                    val newPage = LayoutFileManager.switchPage(this, forward = false)
                    val name = LayoutFileManager.loadLayout(this, newPage)?.name ?: newPage
                    Toast.makeText(this, name, Toast.LENGTH_SHORT).show()
                    return
                }
                KeyAction.NEXT_PAGE -> {
                    consumeModifiers()
                    val newPage = LayoutFileManager.switchPage(this, forward = true)
                    val name = LayoutFileManager.loadLayout(this, newPage)?.name ?: newPage
                    Toast.makeText(this, name, Toast.LENGTH_SHORT).show()
                    return
                }
                else -> {}
            }
        }

        val isModifier = slot.action == KeyAction.SHIFT || slot.action == KeyAction.CTRL
        val text = if (beforeShift) slot.text.uppercase(Locale.ROOT) else slot.text
        if (!beforeCtrl && slot.action == KeyAction.TEXT && text.isEmpty()) return

        if (!directOnly && !beforeCtrl && !isModifier) {
            when {
                (slot.action == KeyAction.LEFT || slot.action == KeyAction.RIGHT) && composition.raw.isNotEmpty() -> {
                    composition.moveCaret(if (slot.action == KeyAction.LEFT) -1 else 1)
                    if (inputController.consumeSingleShift()) applySettings()
                    return
                }
                (slot.action == KeyAction.BACKSPACE || slot.action == KeyAction.REPEAT_BACKSPACE) && composition.raw.isNotEmpty() -> {
                    composition.backspace()
                    if (inputController.consumeSingleShift()) applySettings()
                    return
                }
                slot.action == KeyAction.ENTER && composition.raw.isNotEmpty() -> {
                    val editor = currentInputEditorInfo
                    val sendDraft = editor != null && editor.packageName == packageName &&
                        editor.privateImeOptions?.split(',')?.contains(RemoteKeyboardEditText.SEND_ON_ENTER_OPTION) == true
                    if (composition.literal() && sendDraft) inputController.handle(slot, ic, editor)
                    // Sending a Remote draft may already have consumed one-shot Shift.
                    inputController.consumeSingleShift()
                    if (beforeShiftState != inputController.shiftState) applySettings()
                    return
                }
                slot.action == KeyAction.TEXT && text == " " && composition.raw.isNotEmpty() -> {
                    if (confirmWithSpace() && inputController.consumeSingleShift()) applySettings()
                    return
                }
                slot.action == KeyAction.TEXT && text != " " && text.isNotEmpty() -> {
                    if (composeWidthText(text) && inputController.consumeSingleShift()) applySettings()
                    return
                }
            }
        }
        if (!isModifier && !composition.literal()) return
        if (!inputController.handle(slot, ic, currentInputEditorInfo)) Toast.makeText(this, R.string.unsupported_shortcut, Toast.LENGTH_SHORT).show()
        if (!directOnly && !isModifier) composition.refreshContext()
        if (beforeShiftState != inputController.shiftState || beforeCtrl != inputController.ctrlEnabled) applySettings()
    }
    private fun showEmoji() {
        val view = chrome ?: return
        val request = ++emojiRequest
        view.onStatusClick = null
        view.showContent("Emoji", TextView(this).apply {
            setText(R.string.emoji_loading)
            setTextColor(Color.WHITE)
            gravity = android.view.Gravity.CENTER
        })
        assetExecutor.execute {
            val result = runCatching { emojiRepository.load() }
            assetHandler.post {
                if (assetsClosed || request != emojiRequest || chrome !== view || view.panel != ImeChromeView.Panel.EMOJI) return@post
                result.fold(onSuccess = { catalog ->
                    val picker = EmojiPickerView(this, catalog) { entry ->
                        // Commit any pending composition first. Emoji bypass Shift/Ctrl and language conversion.
                        if (composition.literal()) currentInputConnection?.let { commitWidthText(it, entry.text) }
                    }
                    fun updateStatus() {
                        view.showContent("Emoji · ${picker.currentCategoryName} ▾", picker)
                    }
                    picker.onCategorySelected = { _, _ -> updateStatus() }
                    view.onStatusClick = { showEmojiCategoryMenu(picker) }
                    picker.refreshMostCommonly()
                    updateStatus()
                }, onFailure = {
                    view.onStatusClick = null
                    view.showContent("Emoji", Button(this).apply {
                        setText(R.string.emoji_retry)
                        setOnClickListener { showEmoji() }
                    })
                })
            }
        }
    }

    private fun showFilterMenu(view: ImeChromeView, scope: FilterScope) {
        if (filterScope != scope || closeImeMenuIfShowing()) return
        val menu = CandidateFilterMenu(this, view.keyboardHost.height, scope, candidateFilters,
            { engines.filterSource(it, scope.raw) }) { kind, value, choice ->
            if (scope != filterScope || chrome !== view) return@CandidateFilterMenu
            if (kind == null) candidateFilters.clear()
            else {
                candidateFilters.select(kind, value, choice)
                if (choice != null) {
                    // Install the new scope first. Rewriting an existing mark synchronously re-queries.
                    filterScope = scope.copy(raw = choice.raw)
                    if (!composition.replaceTone(scope.raw, choice.raw)) candidateFilters.select(kind, null)
                }
            }
            refreshCandidates()
        }
        filterMenu = menu
        if (CandidateFilter.STROKE in scope.kinds) loadHanIndex()
        menu.refresh(hanIndexFailed)
        showImeMenu(menu.popup, view.statusContainer, view.status)
        if (CandidateFilter.TONE in scope.kinds) engines.toneChoices { choices ->
            if (filterMenu === menu && menu.popup.isShowing && scope == filterScope) {
                menu.tones = choices
                menu.refresh(hanIndexFailed)
            }
        }
    }

    private fun loadHanIndex() {
        if (candidateFilters.index != null || loadingHanIndex) return
        loadingHanIndex = true
        hanIndexFailed = false
        assetExecutor.execute {
            val index = try {
                HanFilterIndex(assets.open("han-filters.bin").use { it.readBytes() },
                    assets.open("engines/rime/stroke.dict.yaml").use { it.readBytes() })
            } catch (error: Exception) {
                // DIAGNOSTICS: an unreadable shape table must not disable ordinary conversion.
                AppDiagnostics.failure(DiagnosticComponent.RIME, DiagnosticStage.ASSETS, error)
                null
            }
            assetHandler.post {
                if (assetsClosed) return@post
                loadingHanIndex = false
                hanIndexFailed = index == null
                if (index != null) candidateFilters.useIndex(index)
                filterMenu?.refresh(hanIndexFailed)
            }
        }
    }

    private fun showEmojiCategoryMenu(picker: EmojiPickerView) {
        val view = chrome ?: return
        showSingleChoicePopup(view.statusContainer, view.status, picker.categories, picker.currentCategoryIndex) { index ->
            picker.scrollToCategory(index)
        }
    }

    private fun showKaomojiPanel() {
        val view = chrome ?: return
        val panelView = KaomojiPanelView(this, kaomojiRepository) { item ->
            if (composition.literal() && currentInputConnection?.let { commitWidthText(it, item.text) } == true) {
                // Keep panel open so user can input multiple kaomojis
            }
        }
        val statusView = KaomojiStatusView(this, panelView) { title ->
            showKaomojiFilterPopup(panelView, view.statusContainer, title)
        }
        view.setStatusCustomView(statusView, statusView.tvTitle)
        view.onStatusClick = {
            showKaomojiFilterPopup(panelView, view.statusContainer, statusView.tvTitle)
        }
        view.showContent("顔文字", panelView)
    }

    private fun showKaomojiFilterPopup(panelView: KaomojiPanelView, anchorView: View, toggleTarget: View) {
        if (closeImeMenuIfShowing()) return
        val context = this
        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#1C1C1E"))
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }

        // Section 1: Color Tags
        val tvColorHeader = TextView(context).apply {
            text = "Color Tags:"
            setTextColor(Color.parseColor("#AAAAAA"))
            textSize = 11f
        }
        root.addView(tvColorHeader)

        val colorScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val colorRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, dp(8))
        }

        val colorList = listOf(
            "Red" to "#A85555",
            "Orange" to "#A3622D",
            "Yellow" to "#998436",
            "Green" to "#4E8058",
            "Cyan" to "#3F7E85",
            "Blue" to "#466580",
            "Purple" to "#784E82"
        )

        val colorChips = mutableMapOf<String, TextView>()
        val tagChips = mutableListOf<Pair<String, TextView>>()
        var chipNormalOrder: TextView? = null
        var chipReversedOrder: TextView? = null

        fun updatePopupUI() {
            colorList.forEach { (enName, hex) ->
                val chip = colorChips[enName] ?: return@forEach
                val isSelected = panelView.isColorTagSelected(enName)
                chip.text = if (isSelected) "✓" else ""
                val bg = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor(hex))
                    if (isSelected) {
                        setStroke(dp(2), Color.WHITE)
                    }
                }
                chip.background = bg
                chip.alpha = if (isSelected) 1.0f else 0.45f
            }

            tagChips.forEach { (tag, chip) ->
                val isSelected = panelView.isTagSelected(tag)
                chip.text = if (isSelected && tag != "All") "✓ $tag" else tag
                val bg = GradientDrawable().apply {
                    setColor(if (isSelected) Color.parseColor("#38383A") else Color.parseColor("#222222"))
                    cornerRadius = dp(12).toFloat()
                    if (isSelected) setStroke(dp(1), Color.parseColor("#007AFF"))
                }
                chip.background = bg
                chip.setTextColor(if (isSelected) Color.WHITE else Color.LTGRAY)
            }

            val isRev = panelView.isReversed
            chipNormalOrder?.let { chip ->
                val bg = GradientDrawable().apply {
                    setColor(if (!isRev) Color.parseColor("#38383A") else Color.parseColor("#222222"))
                    cornerRadius = dp(12).toFloat()
                    if (!isRev) setStroke(dp(1), Color.parseColor("#007AFF"))
                }
                chip.background = bg
                chip.setTextColor(if (!isRev) Color.WHITE else Color.LTGRAY)
            }
            chipReversedOrder?.let { chip ->
                val bg = GradientDrawable().apply {
                    setColor(if (isRev) Color.parseColor("#38383A") else Color.parseColor("#222222"))
                    cornerRadius = dp(12).toFloat()
                    if (isRev) setStroke(dp(1), Color.parseColor("#007AFF"))
                }
                chip.background = bg
                chip.setTextColor(if (isRev) Color.WHITE else Color.LTGRAY)
            }
        }

        colorList.forEach { (enName, hex) ->
            val size = dp(26)
            val chip = TextView(context).apply {
                textSize = 12f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(size, size).apply {
                    setMargins(0, 0, dp(8), 0)
                }

                setOnClickListener {
                    panelView.toggleColorTag(enName)
                    updatePopupUI()
                }
            }
            colorChips[enName] = chip
            colorRow.addView(chip)
        }
        colorScroll.addView(colorRow)
        root.addView(colorScroll)

        // Section 2: Tag Categories
        val tvTagHeader = TextView(context).apply {
            text = "Tag Categories:"
            setTextColor(Color.parseColor("#AAAAAA"))
            textSize = 11f
        }
        root.addView(tvTagHeader)

        val tagScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val tagRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, dp(8))
        }

        val availableTags = panelView.getAvailableTags()

        availableTags.forEach { tag ->
            val chip = TextView(context).apply {
                text = tag
                textSize = 12f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                setPadding(dp(10), dp(4), dp(10), dp(4))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(0, 0, dp(6), 0) }

                setOnClickListener {
                    panelView.toggleTag(tag)
                    updatePopupUI()
                }
            }
            tagChips.add(tag to chip)
            tagRow.addView(chip)
        }
        tagScroll.addView(tagRow)
        root.addView(tagScroll)

        // Section 3: Sort Order
        val tvOrderHeader = TextView(context).apply {
            text = "Sort Order:"
            setTextColor(Color.parseColor("#AAAAAA"))
            textSize = 11f
        }
        root.addView(tvOrderHeader)

        val orderRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, dp(8))
        }

        chipNormalOrder = TextView(context).apply {
            text = "Normal"
            textSize = 12f
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(4), dp(12), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, 0, dp(6), 0) }

            setOnClickListener {
                if (panelView.isReversed) panelView.toggleReversed()
                updatePopupUI()
            }
        }
        orderRow.addView(chipNormalOrder)

        chipReversedOrder = TextView(context).apply {
            text = "Reversed"
            textSize = 12f
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(4), dp(12), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, 0, dp(6), 0) }

            setOnClickListener {
                if (!panelView.isReversed) panelView.toggleReversed()
                updatePopupUI()
            }
        }
        orderRow.addView(chipReversedOrder)
        root.addView(orderRow)

        // Section 4: Reset Button
        val btnReset = Button(context).apply {
            text = "Reset Filters"
            textSize = 11f
            setTextColor(Color.LTGRAY)
            setBackgroundColor(Color.TRANSPARENT)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(28)
            ).apply { gravity = Gravity.END }
            setOnClickListener {
                panelView.resetFilters()
                updatePopupUI()
            }
        }
        root.addView(btnReset)

        updatePopupUI()

        val scrollRoot = ScrollView(context).apply {
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(root)
        }

        val popup = PopupWindow(
            scrollRoot,
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
            false
        ).apply {
            isOutsideTouchable = true
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            enterTransition = android.transition.Slide(Gravity.TOP)
            exitTransition = android.transition.Slide(Gravity.TOP)
        }

        showImeMenu(popup, anchorView, toggleTarget)
    }



    private fun closeDashboardObservation() {
        stopDashboardObservation?.invoke()
        stopDashboardObservation = null
        dashboardPanel = null
    }

    private fun showEngineDashboard() {
        val view = chrome ?: return
        closeDashboardObservation()
        val dashboard = EngineDashboardView(this) {
            try {
                startActivity(android.content.Intent(this, SettingsActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: android.content.ActivityNotFoundException) {
                Toast.makeText(this, R.string.engine_dashboard_settings_unavailable, Toast.LENGTH_SHORT).show()
            }
        }
        dashboardPanel = dashboard
        view.showContent(getString(R.string.engine_dashboard_title), dashboard)
        stopDashboardObservation = engines.observeRuntime {
            if (chrome === view && view.panel == ImeChromeView.Panel.ENGINE_DASHBOARD)
                dashboard.render({ EngineSettings.enabled(this, it) }, engines.runtimeSnapshot())
        }
    }

    private fun showClipboard() {
        val view = chrome ?: return
        syncClipboardHistory()
        // Reuse an open panel on new clipboard events so refreshes keep its viewing order and undo.
        val panelView = clipboardPanel ?: ClipboardPanelView(this, clipboardRepository) { item ->
            if (composition.literal() && currentInputConnection?.commitText(item.text, 1) == true) {
                view.showPanel(ImeChromeView.Panel.KEYBOARD)
            }
        }.also { clipboardPanel = it }
        panelView.refreshList()
        view.showContent("Clipboard", panelView)
        view.setStatusCustomView(ClipboardStatusView(this, panelView, view.status))
    }
    private fun showPages() {
        val view = chrome ?: return
        val group = PageGroupManager.active(this)
        val active = PageGroupManager.activeFilename(this)
        val layouts = PageGroupManager.pages(this, group).mapNotNull { file -> LayoutFileManager.loadLayout(this, file)?.let { file to it } }
        val grid = GridLayout(this).apply { columnCount = 2 }
        layouts.forEach { (file, layout) ->
            val pageName = file.removeSuffix(".json")
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(8, 8, 8, 8)
                isFocusable = true
                contentDescription = pageName + if (file == active) ", Current Page" else ", Switch Page"
                setBackgroundColor(if (file == active) Color.rgb(55,65,88) else Color.rgb(35,38,46))
                addView(TextView(this@IpaBoardService).apply { text = (if (file == active) "✓ " else "") + pageName; setTextColor(Color.WHITE); textSize = 15f })
                val preview = LinearLayout(this@IpaBoardService).apply { orientation = LinearLayout.VERTICAL; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS }
                preview.setBackgroundColor(Color.parseColor(group.appearance.backgroundColor))
                val popupBgColor = try { Color.parseColor(group.appearance.popupBackgroundColor) } catch (_: Exception) { Color.WHITE }
                val popupSymbolColor = try { Color.parseColor(group.appearance.popupSymbolColor) } catch (_: Exception) { Color.BLACK }
                KeyboardRenderer.render(this@IpaBoardService, preview, layout, (80 * resources.displayMetrics.density).toInt(),
                    Color.parseColor(group.appearance.symbolColor),
                    popupBgColor = popupBgColor,
                    popupSymbolColor = popupSymbolColor,
                    splitReferenceWidthDp = (view.keyboardHost.width / resources.displayMetrics.density).takeIf { it > 0f },
                    fontSizeSp = group.appearance.fontSizeSp, showGrid = group.appearance.showGrid)
                addView(preview)
                setOnClickListener {
                    PageGroupManager.selectPage(this@IpaBoardService, file)
                    view.showPanel(ImeChromeView.Panel.KEYBOARD)
                }
            }
            grid.addView(cell, GridLayout.LayoutParams().apply { width = 0; columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f); setMargins(4,4,4,4) })
        }
        if (layouts.isEmpty()) grid.addView(TextView(this).apply {
            text = getString(R.string.empty_group_ime)
            setTextColor(Color.WHITE)
            setPadding(16, 24, 16, 24)
        })
        view.showContent(PageGroupManager.label(this, group) + " ▾", ScrollView(this).apply { addView(grid) })
        view.onStatusClick = {
            val state = PageGroupManager.state(this)
            val items = state.groups.mapIndexed { index, item -> "$index · ${item.name}" }
            val selectedIndex = state.groups.indexOfFirst { it.id == state.activeGroupId }
            showSingleChoicePopup(view.statusContainer, view.status, items, selectedIndex) { index ->
                PageGroupManager.select(this@IpaBoardService, state.groups[index].id)
                applySettings()
                showPages()
            }
        }
    }
    private val bluetoothRemoteEditorMode = BluetoothRemoteEditorMode()

    override fun onBindInput() {
        super.onBindInput()
        imeSelectionDiagnostics.capture(DiagnosticStage.IME_BOUND)
    }

    override fun onUnbindInput() {
        imeSelectionDiagnostics.capture(DiagnosticStage.IME_UNBOUND)
        super.onUnbindInput()
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        chrome?.timingRemoteEditor = attribute?.packageName == packageName &&
            attribute.privateImeOptions?.startsWith("com.example.ipa_board.bluetooth_remote:") == true
        chrome?.onSplitBlankAreaGesture = null
        super.onStartInput(attribute, restarting)
        // Android can restart the same editor more than once for one rotation. The original
        // connection and its replacement must still refer to the current field and pending text.
        val previous = resizingEditor
        if (restarting && previous != null && attribute != null &&
            previous.packageName == attribute.packageName && previous.fieldId == attribute.fieldId &&
            previous.fieldName == attribute.fieldName && previous.inputType == attribute.inputType &&
            previous.imeOptions == attribute.imeOptions && composition.resumeAfterResize()) {
            refreshCandidates()
            return
        }
        resizingEditor = null
        bluetoothRemoteEditorMode.enter(attribute?.packageName, packageName,
            attribute?.privateImeOptions, remoteKeyboardMode)?.let(::applyRemoteKeyboardResult)
        calculatorSession.reset()
        AppDiagnostics.trace(DiagnosticComponent.IME, DiagnosticStage.START_INPUT)
        inputController.reset()
        val type = attribute?.inputType ?: 0
        val variation = type and InputType.TYPE_MASK_VARIATION
        directOnly = (type and InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_TEXT ||
            variation in setOf(InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)
        if (directOnly) engines.suspendSemantic()
        composition.start()
        composition.setInlineEnabled(prefs.getBoolean(SettingsConstants.KEY_INLINE_PREEDIT_ENABLED, true))
        chrome?.showPanel(ImeChromeView.Panel.KEYBOARD)
        refreshCandidates()
    }
    override fun onStartInputView(editorInfo: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(editorInfo, restarting)
        if (resizingEditor == null) calculatorSession.reset()
        AppDiagnostics.trace(DiagnosticComponent.IME, DiagnosticStage.START_INPUT_VIEW)
        clipboardObservation.setInputViewShown(true)
        composition.startInputView()
        applySettings()
        chrome?.let { view ->
            view.onSplitBlankAreaGesture = RemoteTouchpad.forEditor(view, editorInfo)
            view.timingRemoteEditor = view.onSplitBlankAreaGesture != null
            view.setInputViewActive(true)
        }
        syncClipboardOnInputViewStart()
    }
    override fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        AppDiagnostics.trace(DiagnosticComponent.IME, DiagnosticStage.SELECTION_CHANGE)
        composition.externalSelection(newSelStart, newSelEnd, candidatesEnd)
    }
    override fun onConfigurationChanged(newConfig: Configuration) {
        if (::keyboardConfiguration.isInitialized) {
            val old = keyboardConfiguration
            val sizeChanged = old.orientation != newConfig.orientation || old.screenWidthDp != newConfig.screenWidthDp ||
                old.screenHeightDp != newConfig.screenHeightDp || old.smallestScreenWidthDp != newConfig.smallestScreenWidthDp
            keyboardConfiguration = Configuration(newConfig)
            resizingEditor = if (sizeChanged && isInputViewShown) currentInputEditorInfo else null
        }
        super.onConfigurationChanged(newConfig)
        if (::composition.isInitialized && chrome != null) applySettings()
    }

    override fun onEvaluateFullscreenMode() = false
    override fun onWindowShown() {
        super.onWindowShown()
        imeSelectionDiagnostics.capture(DiagnosticStage.IME_SHOWN)
    }

    override fun onWindowHidden() {
        imeSelectionDiagnostics.capture(DiagnosticStage.IME_HIDDEN)
        chrome?.setInputViewActive(false)
        super.onWindowHidden()
    }
    private fun updatePanelBack(open: Boolean) {
        if (open == panelBackRegistered) return
        if (open) window.onBackInvokedDispatcher.registerOnBackInvokedCallback(
            android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, panelBackCallback
        ) else window.onBackInvokedDispatcher.unregisterOnBackInvokedCallback(panelBackCallback)
        panelBackRegistered = open
    }
    private fun returnFromPanel() {
        val popup = menuPopup
        if (popup?.isShowing == true) popup.dismiss()
        else chrome?.showPanel(ImeChromeView.Panel.KEYBOARD)
    }
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && chrome?.panel != null && chrome?.panel != ImeChromeView.Panel.KEYBOARD) {
            consumedPanelBack = true
            returnFromPanel(); event.startTracking(); return true
        }
        return super.onKeyDown(keyCode, event)
    }
    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && consumedPanelBack) { consumedPanelBack = false; return true }
        return super.onKeyUp(keyCode, event)
    }
    override fun onFinishInputView(finishingInput: Boolean) {
        resizingEditor = null
        chrome?.setInputViewActive(false)
        calculatorSession.reset()
        menuPopup?.dismiss()
        closeDashboardObservation()
        AppDiagnostics.trace(DiagnosticComponent.IME, DiagnosticStage.FINISH_INPUT_VIEW)
        clipboardObservation.setInputViewShown(false)
        chrome?.showPanel(ImeChromeView.Panel.KEYBOARD)
        composition.finish(); engines.suspendSemantic(); inputController.reset()
        super.onFinishInputView(finishingInput)
    }
    override fun onFinishInput() {
        chrome?.timingRemoteEditor = false
        resizingEditor = null
        chrome?.setInputViewActive(false)
        calculatorSession.reset()
        AppDiagnostics.trace(DiagnosticComponent.IME, DiagnosticStage.FINISH_INPUT)
        composition.finish(); engines.suspendSemantic(); inputController.reset(); super.onFinishInput()
    }
    override fun onDestroy() {
        imeSelectionDiagnostics.capture(DiagnosticStage.IME_DESTROYED)
        imeSelectionDiagnostics.stop()
        chrome?.setInputViewActive(false)
        calculatorSession.reset()
        menuPopup?.dismiss()
        closeDashboardObservation()
        assetsClosed = true
        emojiRequest++
        assetExecutor.shutdownNow()
        assetHandler.removeCallbacksAndMessages(null)
        clipboardObservation.stop()
        updatePanelBack(false)
        engines.close(); prefs.unregisterOnSharedPreferenceChangeListener(prefsListener)
        super.onDestroy()
    }

    private fun showSingleChoicePopup(anchorView: View, toggleTarget: View, items: List<String>, selectedIndex: Int, onItemSelected: (Int) -> Unit): List<View> {
        if (closeImeMenuIfShowing()) return emptyList()
        val context = this
        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#1C1C1E"))
            setPadding(0, dp(8), 0, dp(8))
        }

        var popup: PopupWindow? = null

        items.forEachIndexed { index, itemText ->
            val isSelected = index == selectedIndex
            val itemContainer = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(12), dp(16), dp(12))
                isClickable = true
                isFocusable = true
                this.isSelected = isSelected
                
                addView(TextView(context).apply {
                    text = if (isSelected) "✓" else " "
                    setTextColor(Color.parseColor("#007AFF"))
                    textSize = 14f
                    layoutParams = LinearLayout.LayoutParams(dp(24), LinearLayout.LayoutParams.WRAP_CONTENT)
                })

                addView(TextView(context).apply {
                    text = itemText
                    setTextColor(if (isSelected) Color.WHITE else Color.parseColor("#EBEBEB"))
                    textSize = 14f
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })

                setOnClickListener {
                    popup?.dismiss()
                    onItemSelected(index)
                }
            }
            root.addView(itemContainer)
        }

        val scrollRoot = ScrollView(context).apply {
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(root)
        }

        popup = PopupWindow(
            scrollRoot,
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
            false
        ).apply {
            isOutsideTouchable = true
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            enterTransition = android.transition.Slide(Gravity.TOP)
            exitTransition = android.transition.Slide(Gravity.TOP)
        }
        showImeMenu(popup, anchorView, toggleTarget)
        return List(root.childCount) { root.getChildAt(it) }
    }

    private fun closeImeMenuIfShowing(): Boolean {
        val popup = menuPopup?.takeIf { it.isShowing } ?: return false
        popup.dismiss()
        return true
    }

    private fun showImeMenu(popup: PopupWindow, anchor: View, toggleTarget: View) {
        menuPopup?.dismiss()
        // A focusable IME popup becomes a new input target and restarts the editor session.
        // Keep input focus with the editor; the panel's Back handler dismisses this menu first.
        popup.inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
        val visibleBounds = Rect()
        val location = IntArray(2)
        popup.setTouchInterceptor { _, event ->
            // Android sends OUTSIDE before the underlying title receives this same tap.
            // Leave the popup open until that title's click can perform a close-only toggle.
            // Other outside targets (including Kaomoji's sort button) dismiss normally.
            if (event.actionMasked != MotionEvent.ACTION_OUTSIDE || !toggleTarget.isShown ||
                !toggleTarget.isEnabled || !toggleTarget.isClickable ||
                !toggleTarget.getLocalVisibleRect(visibleBounds)) {
                false
            } else {
                toggleTarget.getLocationOnScreen(location)
                visibleBounds.offset(location[0], location[1])
                event.rawX >= visibleBounds.left && event.rawX < visibleBounds.right &&
                    event.rawY >= visibleBounds.top && event.rawY < visibleBounds.bottom
            }
        }
        popup.setOnDismissListener {
            if (menuPopup === popup) {
                menuPopup = null
                filterMenu = null
                engines.cancelToneChoices()
            }
        }
        menuPopup = popup
        popup.showAsDropDown(anchor)
    }

}

/** Preserve the IME host layout parameter type. Also used by the layout renderer tests. */
internal fun View.updateKeyboardHeight(heightPx: Int) {
    minimumHeight = heightPx
    val params = layoutParams ?: FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, heightPx)
    params.height = heightPx
    layoutParams = params
}
