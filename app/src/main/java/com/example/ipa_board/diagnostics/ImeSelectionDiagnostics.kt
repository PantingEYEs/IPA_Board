package com.example.ipa_board.diagnostics

import android.content.ComponentName
import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.view.inputmethod.InputMethodManager

/** DIAGNOSTICS: best-effort IME state only. The system trace can outlive this service. */
internal class ImeSelectionDiagnostics(private val context: Context, private val service: ComponentName) {
    private var observing = false
    private var lastSelection: SelectedIme? = null
    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = capture(DiagnosticStage.IME_SELECTION)
    }

    fun sync() {
        if (!AppDiagnostics.isEnabled) {
            stop()
        } else if (!observing) {
            runCatching {
                context.contentResolver.registerContentObserver(
                    Settings.Secure.getUriFor(Settings.Secure.DEFAULT_INPUT_METHOD), false, observer)
                observing = true
            }
            capture(DiagnosticStage.IME_SELECTION)
        }
    }

    fun stop() {
        if (observing) {
            runCatching { context.contentResolver.unregisterContentObserver(observer) }
            observing = false
        }
        lastSelection = null
    }

    fun capture(stage: DiagnosticStage) {
        if (!AppDiagnostics.isEnabled) return
        val selected = runCatching {
            val id = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            val component = id?.let(ComponentName::unflattenFromString)
            when {
                id.isNullOrEmpty() -> SelectedIme.NONE
                component == service -> SelectedIme.IPA_BOARD
                component?.packageName == "com.samsung.android.honeyboard" -> SelectedIme.SAMSUNG_KEYBOARD
                component != null -> SelectedIme.OTHER
                else -> SelectedIme.UNAVAILABLE
            }
        }.getOrDefault(SelectedIme.UNAVAILABLE)
        if (stage == DiagnosticStage.IME_SELECTION && selected == lastSelection) return
        lastSelection = selected

        val availability = runCatching {
            val manager = context.getSystemService(InputMethodManager::class.java)
                ?: return@runCatching IpaImeAvailability.UNAVAILABLE
            if (manager.enabledInputMethodList.any { ComponentName.unflattenFromString(it.id) == service })
                IpaImeAvailability.ENABLED else IpaImeAvailability.DISABLED
        }.getOrDefault(IpaImeAvailability.UNAVAILABLE)
        AppDiagnostics.traceImeSelection(stage, ImeSelectionSnapshot(selected, availability,
            System.currentTimeMillis(), SystemClock.elapsedRealtime(), Process.myPid()))
    }
}
