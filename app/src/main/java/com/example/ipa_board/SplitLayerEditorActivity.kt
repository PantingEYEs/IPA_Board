package com.example.ipa_board

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.json.JSONObject

/** Operates on a draft belonging to Page Settings. Only Apply returns a change to the caller. */
class SplitLayerEditorActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var canvas: SplitLayerCanvas
    private lateinit var apply: Button
    private lateinit var reset: Button
    private lateinit var snap: CheckBox
    private lateinit var details: TextView
    private lateinit var state: SplitLayoutConfig
    private var index = 0
    private var widthMode = false
    private var resumed = false
    private var waitingSince = 0L

    private val verifyOrientation = Runnable {
        if (!resumed || isFinishing) return@Runnable
        if (landscape()) updateOrientation() else fail(R.string.split_editor_orientation_error)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        index = intent.getIntExtra(INDEX, -1)
        widthMode = intent.getBooleanExtra(WIDTH_MODE, false)
        val model = runCatching {
            val name = requireNotNull(intent.getStringExtra(FILENAME))
            state = SplitLayoutConfig.fromJson(JSONObject(requireNotNull(savedInstanceState?.getString(CONFIG) ?: intent.getStringExtra(CONFIG))))
            require(index in 0..state.layers.size)
            requireNotNull(LayoutFileManager.loadLayout(this, name))
        }.getOrElse { fail(R.string.split_editor_load_error); return }
        val portrait = intent.getFloatExtra(PORTRAIT, 0f).toDouble()
        if (!portrait.isFinite() || portrait <= 0) { fail(R.string.split_editor_load_error); return }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getColor(R.color.management_background))
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        val bar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        root.addView(bar)
        val layerName = if (index == 0) getString(R.string.split_editor_background) else getString(R.string.split_editor_keyboard, index)
        bar.addView(TextView(this).apply {
            setPadding((8 * resources.displayMetrics.density).toInt(), 0, 0, 0)
            textSize = 17f
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            text = getString(if (widthMode) R.string.split_editor_width else R.string.split_editor_crop, layerName)
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        snap = CheckBox(this).apply {
            setText(R.string.split_editor_snap)
            isChecked = index > 0 && layer().snap
            setOnCheckedChangeListener { _, checked ->
                if (!widthMode && index != 0) updateLayer(layer().copy(snap = checked))
            }
        }
        snap.visibility = if (widthMode) View.GONE else View.VISIBLE
        bar.addView(snap)
        reset = Button(this).apply {
            setText(R.string.split_editor_width_reset)
            setOnClickListener {
                if (index != 0 && widthMode) {
                    updateLayer(layer().copy(widthDp = null))
                    canvas.fit()
                }
            }
        }
        reset.visibility = if (widthMode) View.VISIBLE else View.GONE
        bar.addView(reset)
        bar.addView(Button(this).apply { setText(R.string.split_editor_cancel); setOnClickListener { finish() } })
        apply = Button(this).apply {
            setText(R.string.split_editor_apply)
            setOnClickListener {
                if (landscape()) {
                    setResult(RESULT_OK, Intent().putExtra(CONFIG, state.toJson().toString()))
                    finish()
                } else updateOrientation()
            }
        }
        bar.addView(apply)
        details = TextView(this).apply { textSize = 13f; gravity = Gravity.CENTER }
        root.addView(details)
        canvas = SplitLayerCanvas(this, model, state, index, portrait, widthMode, ::updateLayer) { width, crop ->
            details.text = getString(R.string.split_editor_details, width, crop.left, crop.right, crop.width)
        }
        root.addView(canvas, LinearLayout.LayoutParams(-1, 0, 1f))
        canvas.restoreViewport(savedInstanceState)
        setContentView(root)
        waitingSince = savedInstanceState?.getLong(WAIT) ?: 0
        updateOrientation()
    }

    private fun layer() = if (index == 0) state.background else state.layers[index - 1]

    private fun updateLayer(value: SplitLayer) {
        if (layer() == value) return
        state = if (index == 0) state.copy(background = value)
        else state.copy(layers = state.layers.mapIndexed { i, old -> if (i == index - 1) value else old })
        reset.isEnabled = landscape() && widthMode && index != 0 && value.widthDp != null
        canvas.update(state)
    }

    private fun landscape() = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    private fun updateOrientation() {
        if (!::canvas.isInitialized || isFinishing) return
        val ready = landscape()
        canvas.isEnabled = ready
        apply.isEnabled = ready
        snap.isEnabled = ready && !widthMode && index != 0
        reset.isEnabled = ready && widthMode && index != 0 && layer().widthDp != null
        handler.removeCallbacks(verifyOrientation)
        if (ready) {
            waitingSince = 0
            if (resumed && requestedOrientation != ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE) {
                requestLandscape()
            }
            return
        }
        canvas.pauseGesture()
        if (!resumed) return
        if (waitingSince == 0L) {
            waitingSince = SystemClock.elapsedRealtime()
            if (!requestLandscape()) return
        }
        handler.postDelayed(verifyOrientation, (ORIENTATION_WAIT_MS - (SystemClock.elapsedRealtime() - waitingSince)).coerceAtLeast(0L))
    }

    private fun requestLandscape(): Boolean = try {
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        true
    } catch (_: IllegalStateException) {
        fail(R.string.split_editor_orientation_error)
        false
    }

    override fun onResume() { super.onResume(); resumed = true; updateOrientation() }
    override fun onPause() {
        resumed = false
        handler.removeCallbacks(verifyOrientation)
        if (::canvas.isInitialized) canvas.pauseGesture()
        super.onPause()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updateOrientation()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::canvas.isInitialized) {
            outState.putString(CONFIG, state.toJson().toString())
            outState.putLong(WAIT, waitingSince)
            canvas.saveViewport(outState)
        }
    }

    private fun fail(message: Int) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        finish()
    }

    companion object {
        private const val FILENAME = "split.filename"
        private const val CONFIG = "split.draft"
        private const val INDEX = "split.index"
        private const val PORTRAIT = "split.portrait"
        private const val WIDTH_MODE = "split.widthMode"
        private const val WAIT = "split.orientationWait"
        private const val ORIENTATION_WAIT_MS = 3500L

        internal fun intent(context: Context, filename: String, config: SplitLayoutConfig, layerIndex: Int, portraitWidthDp: Float, editWidth: Boolean) =
            Intent(context, SplitLayerEditorActivity::class.java)
                .putExtra(FILENAME, filename).putExtra(CONFIG, config.toJson().toString()).putExtra(INDEX, layerIndex)
                .putExtra(PORTRAIT, portraitWidthDp).putExtra(WIDTH_MODE, editWidth)

        internal fun result(data: Intent?): SplitLayoutConfig? = data?.getStringExtra(CONFIG)?.let {
            runCatching { SplitLayoutConfig.fromJson(JSONObject(it)) }.getOrNull()
        }
    }
}
