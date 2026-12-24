package com.example.ipa_board.bluetooth

import android.app.Activity
import android.content.Context
import android.view.View
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.edit
import androidx.core.view.ViewCompat
import com.example.ipa_board.R
import com.example.ipa_board.SettingsConstants

/** Local to the phone. The receiver still applies its own pointer and wheel preferences. */
internal data class BluetoothMouseSettings(
    val speedPercent: Int = 100,
    val wheelStepDp: Int = 12,
    val reverseScroll: Boolean = false
) {
    companion object {
        const val SPEED = "bluetooth_mouse_speed_percent"
        const val STEP = "bluetooth_mouse_wheel_step_dp"
        const val REVERSE = "bluetooth_mouse_reverse_scroll"
        val speeds = 25..300 step 5
        val steps = 4..64

        fun preferences(context: Context) =
            context.getSharedPreferences(SettingsConstants.PREFS_NAME, Context.MODE_PRIVATE)

        fun load(context: Context): BluetoothMouseSettings {
            val prefs = preferences(context)
            val defaults = BluetoothMouseSettings()
            return BluetoothMouseSettings(
                prefs.getInt(SPEED, defaults.speedPercent).takeIf { it in speeds } ?: defaults.speedPercent,
                prefs.getInt(STEP, defaults.wheelStepDp).takeIf { it in steps } ?: defaults.wheelStepDp,
                prefs.getBoolean(REVERSE, defaults.reverseScroll)
            )
        }
    }
}

internal fun Activity.bindBluetoothMouseSettings() {
    ViewCompat.setAccessibilityHeading(findViewById(R.id.mouse_title), true)
    val prefs = BluetoothMouseSettings.preferences(this)
    val settings = BluetoothMouseSettings.load(this)
    val defaults = BluetoothMouseSettings()
    fun slider(id: Int, labelId: Int, format: Int, key: String, range: IntProgression, initial: Int): SeekBar {
        val label = findViewById<TextView>(labelId)
        val bar = findViewById<SeekBar>(id)
        bar.max = (range.last - range.first) / range.step
        bar.progress = (initial - range.first) / range.step
        label.text = getString(format, initial)
        label.labelFor = id
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                val value = range.first + progress * range.step
                label.text = getString(format, value)
                if (fromUser) prefs.edit { putInt(key, value) }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
        })
        return bar
    }
    val speed = slider(R.id.mouse_speed, R.id.mouse_speed_label, R.string.mouse_speed,
        BluetoothMouseSettings.SPEED, BluetoothMouseSettings.speeds, settings.speedPercent)
    val step = slider(R.id.mouse_wheel_step, R.id.mouse_wheel_step_label, R.string.mouse_wheel_step,
        BluetoothMouseSettings.STEP, BluetoothMouseSettings.steps, settings.wheelStepDp)
    val reverse = findViewById<SwitchCompat>(R.id.mouse_reverse_scroll)
    reverse.isChecked = settings.reverseScroll
    reverse.setOnCheckedChangeListener { _, checked ->
        prefs.edit { putBoolean(BluetoothMouseSettings.REVERSE, checked) }
    }
    findViewById<View>(R.id.mouse_reset).setOnClickListener {
        speed.progress = BluetoothMouseSettings.speeds.indexOf(defaults.speedPercent)
        step.progress = BluetoothMouseSettings.steps.indexOf(defaults.wheelStepDp)
        reverse.isChecked = defaults.reverseScroll
        prefs.edit {
            remove(BluetoothMouseSettings.SPEED)
            remove(BluetoothMouseSettings.STEP)
            remove(BluetoothMouseSettings.REVERSE)
        }
    }
}
