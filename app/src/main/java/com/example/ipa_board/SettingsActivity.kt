package com.example.ipa_board

import android.app.Activity
import android.app.ActivityManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.TextView
import android.widget.Toast
import kotlin.math.ceil
import com.example.ipa_board.kaomoji.KaomojiManagerActivity

/**
 * Main Activity screen titled "IPA Board Settings".
 * Serves as the primary launcher screen with 8 entries:
 * 1. Keyboard
 * 2. Shortcut
 * 3. Emoji
 * 4. 顔文字
 * 5. Clipboard
 * 6. Engine
 * 7. Remote
 * 8. About
 */
class SettingsActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        com.example.ipa_board.shortcuts.ShortcutDefaults.initialize(this)
        setContentView(R.layout.activity_settings)

        val entrySymbols = mapOf(
            R.id.icon_entry_keyboard_page to KeyAction.PAGES.keyLabel,
            R.id.icon_entry_shortcut to "⌘",
            R.id.icon_entry_emoji to KeyAction.EMOJI.keyLabel,
            R.id.icon_entry_kaomoji to KeyAction.KAOMOJI.keyLabel,
            R.id.icon_entry_clipboard to KeyAction.CLIPBOARD.keyLabel,
            R.id.icon_entry_engine to "⚙",
            R.id.icon_entry_remote to "⌁",
            R.id.icon_entry_about to "ⓘ"
        )
        entrySymbols.forEach { (id, symbol) ->
            // Request text presentation for symbols that also have an emoji variant.
            findViewById<TextView>(id).text = if (symbol.endsWith("\uFE0E")) symbol else symbol + "\uFE0E"
        }

        val scroll = findViewById<View>(R.id.settings_scroll)
        scroll.setOnApplyWindowInsetsListener { view, windowInsets ->
            val insets = windowInsets.getInsets(
                android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout()
            )
            view.setPadding(insets.left, insets.top, insets.right, insets.bottom)
            windowInsets
        }
        scroll.requestApplyInsets()

        val topSpace = findViewById<View>(R.id.settings_top_space)
        scroll.addOnLayoutChangeListener { _, _, top, _, bottom, _, _, _, _ ->
            val spacing = ((bottom - top) * 0.12f).toInt()
            if (topSpace.layoutParams.height != spacing) {
                topSpace.layoutParams = topSpace.layoutParams.apply { height = spacing }
            }
        }

        val header = findViewById<View>(R.id.settings_header)
        header.post {
            // Scale the original content height, including the user's font size setting.
            header.layoutParams = header.layoutParams.apply {
                height = ceil(header.height * 1.25).toInt()
            }
        }

        findViewById<View>(R.id.btn_entry_keyboard_page).setOnClickListener {
            startActivity(Intent(this, KeyboardPageActivity::class.java))
        }

        findViewById<View>(R.id.btn_entry_shortcut).setOnClickListener {
            startActivity(Intent(this, ShortcutManagerActivity::class.java))
        }

        findViewById<View>(R.id.btn_entry_emoji).setOnClickListener {
            startActivity(Intent(this, EmojiManagerActivity::class.java))
        }

        findViewById<View>(R.id.btn_entry_kaomoji).setOnClickListener {
            startActivity(Intent(this, KaomojiManagerActivity::class.java))
        }

        findViewById<View>(R.id.btn_entry_engine).setOnClickListener {
            startActivity(Intent(this, EngineManagementActivity::class.java))
        }

        findViewById<View>(R.id.btn_entry_clipboard).setOnClickListener {
            startActivity(Intent(this, ClipboardManagerActivity::class.java))
        }
        findViewById<View>(R.id.btn_entry_remote).setOnClickListener {
            startActivity(Intent(this, com.example.ipa_board.bluetooth.BluetoothKeyboardActivity::class.java))
        }
        findViewById<View>(R.id.btn_entry_about).setOnClickListener {
            startActivity(Intent(this, AboutActivity::class.java))
        }
        findViewById<View>(R.id.btn_background_settings).setOnClickListener {
            try {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(this, R.string.background_settings_unavailable, Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val restricted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            getSystemService(ActivityManager::class.java)?.isBackgroundRestricted == true
        showBackgroundRestriction(restricted, hasSamsungChinaSmartManager())
    }

    internal fun hasSamsungChinaSmartManager(): Boolean {
        if (!Build.MANUFACTURER.equals("samsung", ignoreCase = true)) return false
        return try {
            packageManager.getApplicationInfo("com.samsung.android.sm_cn", 0).enabled
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    internal fun showBackgroundRestriction(restricted: Boolean, samsungAutoRun: Boolean) {
        findViewById<View>(R.id.background_restriction_notice).visibility =
            if (restricted || samsungAutoRun) View.VISIBLE else View.GONE
        findViewById<View>(R.id.background_restriction_text).visibility = if (restricted) View.VISIBLE else View.GONE
        findViewById<View>(R.id.samsung_auto_run_notice).visibility = if (samsungAutoRun) View.VISIBLE else View.GONE
    }
}
