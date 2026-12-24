package com.example.ipa_board

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.CheckBox
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.example.ipa_board.bluetooth.BluetoothKeyboardActivity
import com.example.ipa_board.bluetooth.BluetoothKeyboardRuntime
import com.example.ipa_board.bluetooth.BluetoothKeyboardSession
import com.example.ipa_board.bluetooth.BluetoothKeyboardSession.Phase
import com.example.ipa_board.bluetooth.BluetoothMouseSettings
import com.example.ipa_board.bluetooth.HidKeyboardBackend
import com.example.ipa_board.bluetooth.HidKeyboardBackend.Connection
import com.example.ipa_board.bluetooth.HidKeyboardBackend.Host
import com.example.ipa_board.bluetooth.HidKeyboardReport
import com.example.ipa_board.bluetooth.RemoteKeyboardEditText
import com.example.ipa_board.bluetooth.RemoteTouchpad
import com.example.ipa_board.bluetooth.RouteTiming
import com.example.ipa_board.diagnostics.AppDiagnostics
import com.example.ipa_board.diagnostics.DebugDiagnosticsSettings
import com.example.ipa_board.ime.ImeChromeView
import com.example.ipa_board.ime.EngineFeature
import com.example.ipa_board.ime.EngineSettings
import com.example.ipa_board.ime.PinyinScheme
import com.example.ipa_board.ime.PinyinSettings
import com.example.ipa_board.ime.RemoteKeyboardMode
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.json.JSONObject
import java.net.Socket
import java.net.URI
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Real owned screen, fake radio, and synthetic drafts; never grants Bluetooth permissions or opens an IME. */
@SdkSuppress(minSdkVersion = 28)
class BluetoothKeyboardUiTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val host = Host("02:00:00:00:00:35", "Owned keyboard receiver")

    private inner class Backend : HidKeyboardBackend {
        lateinit var callback: HidKeyboardBackend.Callback
        val reports = mutableListOf<ByteArray>()
        val mouse = mutableListOf<List<Int>>()
        var onMouseReport: (() -> Unit)? = null
        override fun sendMouse(host: Host, report: ByteArray): Boolean {
            assertEquals(this@BluetoothKeyboardUiTest.host, host)
            mouse += report.map { it.toInt() }
            onMouseReport?.invoke()
            return true
        }
        val connections = mutableListOf<Host>()
        val disconnections = mutableListOf<Host>()
        var closeCount = 0
        var failNextKeyDown = false

        override fun start(callback: HidKeyboardBackend.Callback) { this.callback = callback }
        override fun bondedDevices() = listOf(host)
        override fun connect(host: Host): Boolean { connections += host; return true }
        override fun disconnect(host: Host): Boolean { disconnections += host; return true }
        override fun send(host: Host, report: ByteArray): Boolean {
            assertEquals(this@BluetoothKeyboardUiTest.host, host)
            reports += report.copyOf()
            if (failNextKeyDown && report[2] != 0.toByte()) {
                failNextKeyDown = false
                return false
            }
            return true
        }
        override fun close() { closeCount++ }
        fun keyDowns() = reports.filter { it[2] != 0.toByte() }
    }

    private inner class Fixture {
        val backends = mutableListOf<Backend>()
        val backend get() = backends.last()
        val session = BluetoothKeyboardSession(
            createBackend = { Backend().also { backends += it } },
            // No real startup timeout is necessary: every state transition is driven by the test.
            schedule = { _, _ -> {} },
            changed = BluetoothKeyboardRuntime::notifyState
        )
        lateinit var scenario: ActivityScenario<BluetoothKeyboardActivity>
        private lateinit var screen: BluetoothKeyboardActivity
        var browser: BrowserFixture? = null

        fun onUi(body: (BluetoothKeyboardActivity, RemoteKeyboardEditText) -> Unit) {
            scenario.onActivity { activity ->
                screen = activity
                val editor = editor(activity)
                assertFalse("The owned editor must not acquire the real IME", editor.hasFocus())
                assertTrue(activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM != 0)
                body(activity, editor)
            }
        }

        /** Called on the main thread after onResume, without invoking the permission-requesting Start button. */
        fun connectIncoming(selectBluetooth: Boolean = true) {
            session.start()
            backend.callback.onReady()
            backend.callback.onConnectionChanged(host, Connection.CONNECTED)
            assertEquals(Phase.CONNECTED, session.state.phase)
            if (browser != null && selectBluetooth) selectDevice(screen, 0)
        }
    }

    private class BrowserFixture(url: String) {
        private val uri = URI(url)
        private val session = JSONObject(post("session", "").substringAfter("\r\n\r\n")).getString("session")

        init {
            receivedInput() // Simulate the browser reporting its first focused field.
        }

        fun receivedInput(): List<Pair<String, String>> = buildList {
            val events = JSONObject(post("input", session).substringAfter("\r\n\r\n")).getJSONArray("events")
            for (index in 0 until events.length()) {
                val event = events.getJSONObject(index)
                val field = if (event.has("text")) "text" else "key"
                add(field to event.getString(field))
            }
        }

        private fun post(path: String, session: String): String = Socket(uri.host, uri.port).use { socket ->
            socket.soTimeout = 3000
            val request = "POST /api/$path HTTP/1.1\r\nHost: ${uri.rawAuthority}\r\nX-IPA-Session: $session\r\n" +
                "X-IPA-Focus: 1\r\nContent-Type: application/json\r\nContent-Length: 2\r\n\r\n{}"
            socket.getOutputStream().write(request.toByteArray())
            socket.getInputStream().readBytes().decodeToString()
        }
    }

    @Test fun settingsEntryOpensOneScreenForBrowserSharingAndBluetooth() {
        val monitor = instrumentation.addMonitor(BluetoothKeyboardActivity::class.java.name, null, false)
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { settings ->
                settings.onActivity { assertTrue(it.findViewById<View>(R.id.btn_entry_remote).performClick()) }
                val screen = instrumentation.waitForMonitorWithTimeout(monitor, 5000)
                assertTrue(screen is BluetoothKeyboardActivity)
                instrumentation.runOnMainSync {
                    try {
                        assertEquals(screen.getString(R.string.bluetooth_keyboard_start),
                            button(screen, R.id.bluetooth_keyboard_start).text.toString())
                        val toggle = button(screen, R.id.remote_settings_toggle)
                        assertTrue(toggle.isEnabled)
                        assertEquals(screen.getString(R.string.remote_settings_start), toggle.text.toString())
                        val sharing = screen.findViewById<TextView>(R.id.remote_settings_connection)
                        assertEquals(screen.getString(R.string.remote_settings_stopped), sharing.text.toString())
                        assertEquals(View.GONE, button(screen, R.id.remote_settings_copy_address).visibility)
                        assertFalse(editor(screen).isEnabled)
                    } finally {
                        screen.finish()
                    }
                }
            }
        } finally {
            instrumentation.removeMonitor(monitor)
        }
    }

    @Test fun acceptedCommandsDoNotEnableInputUntilTheConnectedCallback() = withFixture(withBrowser = false) { f ->
        f.onUi { activity, editor ->
            assertStatus(activity, R.string.bluetooth_keyboard_idle)
            assertFalse(editor.inputAllowed)
            assertFalse(editor.isEnabled)
            assertFalse(devices(activity).getChildAt(0)?.isEnabled == true)
            assertFalse(button(activity, R.id.bluetooth_keyboard_control_keys).isEnabled)
            assertFalse(button(activity, R.id.bluetooth_keyboard_show_ime).isEnabled)
            assertNull(editor.onCreateInputConnection(EditorInfo()))
            assertEquals("", editor.text.toString())
            assertTrue(f.backends.isEmpty())

            f.session.start()
            assertStatus(activity, R.string.bluetooth_keyboard_starting)
            assertFalse(editor.inputAllowed)
            f.backend.callback.onReady()
            assertStatus(activity, R.string.bluetooth_keyboard_ready)
            assertFalse(editor.inputAllowed)
            assertTrue(button(activity, R.id.bluetooth_keyboard_connect).isEnabled)
            assertEquals(1, activity.findViewById<Spinner>(R.id.bluetooth_keyboard_hosts).count)
            assertTrue(button(activity, R.id.bluetooth_keyboard_connect).performClick())
            assertEquals(listOf(host), f.backend.connections)
            assertStatus(activity, R.string.bluetooth_keyboard_connecting, host.name)
            assertFalse(editor.inputAllowed)
            assertTrue(f.backend.reports.isEmpty())

            f.backend.callback.onConnectionChanged(host, Connection.CONNECTED)
            assertStatus(activity, R.string.bluetooth_keyboard_connected, host.name)
            assertFalse(editor.inputAllowed)
            assertTrue(directEditor(activity).isEnabled)
            assertEquals(View.GONE, activity.findViewById<View>(R.id.remote_draft_controls).visibility)
            assertTrue(button(activity, R.id.bluetooth_keyboard_show_ime).isEnabled)
            assertFalse(button(activity, R.id.bluetooth_keyboard_control_keys).isEnabled)
            assertFalse(devices(activity).getChildAt(0)?.isEnabled == true)
            assertEquals(1, f.backend.reports.size)
            assertArrayEquals(ByteArray(8), f.backend.reports.single())
            f.backend.callback.onLedsChanged(2)
            val locks = activity.findViewById<TextView>(R.id.bluetooth_keyboard_leds)
            assertEquals(View.VISIBLE, locks.visibility)
            assertEquals(activity.getString(R.string.bluetooth_keyboard_lock_status,
                activity.getString(R.string.bluetooth_keyboard_lock_off),
                activity.getString(R.string.bluetooth_keyboard_lock_on),
                activity.getString(R.string.bluetooth_keyboard_lock_off)), locks.text.toString())

            assertTrue(button(activity, R.id.bluetooth_keyboard_disconnect).performClick())
            assertStatus(activity, R.string.bluetooth_keyboard_idle)
            assertFalse(editor.inputAllowed)
            assertEquals(1, f.backend.closeCount)
            f.backend.callback.onConnectionChanged(host, Connection.CONNECTED)
            assertStatus(activity, R.string.bluetooth_keyboard_idle)
            assertFalse(editor.inputAllowed)
        }
    }

    @Test fun singleDeviceUsesDirectInputAndMultipleDevicesCanSelectTheBrowser() = withFixture { f ->
        f.onUi { activity, _ ->
            assertEquals(View.GONE, activity.findViewById<View>(R.id.remote_draft_controls).visibility)
            assertTrue(button(activity, R.id.bluetooth_keyboard_show_ime).isShown)
            val immediate = activity.findViewById<SwitchCompat>(R.id.bluetooth_keyboard_immediate)
            assertTrue(immediate.isChecked && immediate.isEnabled)
            val info = EditorInfo()
            val wifiInput = requireNotNull(directEditor(activity).onCreateInputConnection(info))
            assertEquals(InputType.TYPE_TEXT_VARIATION_NORMAL, info.inputType and InputType.TYPE_MASK_VARIATION)
            assertTrue(wifiInput.setComposingText("nihao", 1))
            assertTrue(wifiInput.commitText("你好😀", 1))
            assertTrue(connection(directEditor(activity)).deleteSurroundingText(1, 0))
            assertTrue(directEditor(activity).onKeyDown(KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)))
        }
        val initialInput = listOf("text" to "你好😀", "key" to "Backspace", "key" to "ArrowLeft")
        assertEquals(initialInput, requireNotNull(f.browser).receivedInput())
        f.onUi { activity, editor ->
            f.connectIncoming(selectBluetooth = false)
            assertTrue(activity.findViewById<View>(R.id.remote_draft_controls).isShown)
            assertFalse(button(activity, R.id.bluetooth_keyboard_show_ime).isShown)
            val immediate = activity.findViewById<SwitchCompat>(R.id.bluetooth_keyboard_immediate)
            assertFalse(immediate.isChecked)
            assertFalse(immediate.isEnabled)
            assertEquals(2, devices(activity).childCount)
            assertFalse(editor.inputAllowed)
            f.backend.reports.clear()
            selectDevice(activity, 1)
            assertTrue(connection(editor).commitText("selected browser", 1))
            selectDevice(activity, 0)
            assertTrue(button(activity, R.id.bluetooth_keyboard_control_keys).isEnabled)
            selectDevice(activity, 1)
            assertTrue(button(activity, R.id.bluetooth_keyboard_control_keys).isEnabled)
            assertEquals("selected browser", editor.text.toString())
            assertTrue(f.backend.reports.isEmpty())
        }
        assertEquals(initialInput, requireNotNull(f.browser).receivedInput())
        f.onUi { activity, _ -> sendWithEnter(activity) }
        val afterDraft = initialInput + ("text" to "selected browser")
        assertEquals(afterDraft, requireNotNull(f.browser).receivedInput())
        f.onUi { activity, editor ->
            assertTrue(connection(editor).commitText("a汉", 1))
            sendWithEnter(activity)
            assertEquals("", editor.text.toString())
            assertTrue(f.backend.reports.isEmpty())
        }
        assertEquals(afterDraft + ("text" to "a汉"), requireNotNull(f.browser).receivedInput())
        f.onUi { activity, _ ->
            assertTrue(button(activity, R.id.bluetooth_keyboard_disconnect).performClick())
            val immediate = activity.findViewById<SwitchCompat>(R.id.bluetooth_keyboard_immediate)
            assertTrue(immediate.isChecked && immediate.isEnabled)
            assertTrue(button(activity, R.id.bluetooth_keyboard_show_ime).isShown)
        }
    }

    // Zero key layers leave the entire real Split host available for contacts.
    private class Pad(activity: Activity, editor: RemoteKeyboardEditText) {
        val chrome = ImeChromeView(activity)
        val config = SplitLayoutConfig(enabled = true, layers = emptyList(), allowBlankAreaGestures = true)
        val info = EditorInfo()
        private var down = 0L
        private var now = SystemClock.uptimeMillis()
        private val density = activity.resources.displayMetrics.density

        init {
            requireNotNull(editor.onCreateInputConnection(info))
            info.packageName = activity.packageName
            chrome.setSplitLayout(config)
            chrome.onSplitBlankAreaGesture = requireNotNull(RemoteTouchpad.forEditor(chrome, info))
            chrome.setKeyboardHeight((300 * density).toInt())
            chrome.measure(View.MeasureSpec.makeMeasureSpec((800 * density).toInt(), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            chrome.layout(0, 0, chrome.measuredWidth, chrome.measuredHeight)
        }

        fun send(action: Int, vararg ids: Int, dx: Int = 0, dy: Int = 0, delay: Long = 10) {
            now += delay
            if (action == MotionEvent.ACTION_DOWN) down = now
            val properties = Array(ids.size) { i -> MotionEvent.PointerProperties().apply {
                id = ids[i]
                toolType = MotionEvent.TOOL_TYPE_FINGER
            } }
            val coords = Array(ids.size) { i -> MotionEvent.PointerCoords().apply {
                x = 100f + 10 * ids[i] + dx
                y = (chrome.keyboardHost.parent as View).top + chrome.keyboardHost.top + 180f + dy
                pressure = 1f
                size = 1f
            } }
            val event = MotionEvent.obtain(down, now, action, ids.size, properties, coords,
                0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_TOUCHSCREEN, 0)
            try { chrome.dispatchTouchEvent(event) } finally { event.recycle() }
        }

        fun twoDown() {
            send(MotionEvent.ACTION_DOWN, 3)
            send(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 3, 7)
        }
    }

    private fun withMouseFixture(body: (Fixture) -> Unit) {
        val prefs = BluetoothMouseSettings.preferences(context)
        val keys = listOf(BluetoothMouseSettings.SPEED, BluetoothMouseSettings.STEP, BluetoothMouseSettings.REVERSE)
        val before = prefs.all.filterKeys { it in keys }
        try {
            assertTrue(prefs.edit().apply { keys.forEach { remove(it) } }.commit())
            withFixture(withBrowser = false, body)
        } finally {
            assertTrue(prefs.edit().apply { keys.forEach { restoreValue(it, before[it]) } }.commit())
        }
    }

    @Test fun mouseSettingsPersistAndResetAppliesToNextGestureWithoutReconnection() = withMouseFixture { f ->
        f.onUi { activity, _ ->
            fun adjust(id: Int, position: Float) {
                val slider = activity.findViewById<SeekBar>(id)
                val args = Bundle().apply {
                    putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, position)
                }
                assertTrue(slider.performAccessibilityAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id, args))
            }
            adjust(R.id.mouse_speed, 25f) // 150%
            adjust(R.id.mouse_wheel_step, 20f) // 24 dp
            activity.findViewById<SwitchCompat>(R.id.mouse_reverse_scroll).performClick()
        }
        f.scenario.recreate()
        f.onUi { activity, _ ->
            assertEquals(BluetoothMouseSettings(150, 24, true), BluetoothMouseSettings.load(activity))
            assertEquals(activity.getString(R.string.mouse_speed, 150),
                activity.findViewById<TextView>(R.id.mouse_speed_label).text.toString())
            assertTrue(activity.findViewById<SwitchCompat>(R.id.mouse_reverse_scroll).isChecked)
            f.connectIncoming()
            val distance = (54 * activity.resources.displayMetrics.density).toInt()
            with(Pad(activity, directEditor(activity))) {
                fun scroll() {
                    twoDown()
                    send(MotionEvent.ACTION_POINTER_UP, 3, 7, dy = distance)
                    send(MotionEvent.ACTION_UP, 7, dy = distance)
                }
                scroll()
                send(MotionEvent.ACTION_DOWN, 3)
                button(activity, R.id.mouse_reset).performClick()
                send(MotionEvent.ACTION_UP, 3, dx = 80, dy = -40)
                send(MotionEvent.ACTION_DOWN, 3)
                send(MotionEvent.ACTION_UP, 3, dx = 80, dy = -40)
                scroll()
            }
            assertEquals(listOf(listOf(0, 0, 0, 2), listOf(0, 120, -60, 0),
                listOf(0, 80, -40, 0), listOf(0, 0, 0, -4)), f.backend.mouse)
            assertEquals(BluetoothMouseSettings(), BluetoothMouseSettings.load(activity))
            assertFalse(activity.findViewById<SwitchCompat>(R.id.mouse_reverse_scroll).isChecked)
        }
    }

    @Test fun movementIsDeliveredOnTheNextFrameBeforeLiftAndNotRepeatedOnRelease() = withMouseFixture { f ->
        lateinit var pad: Pad
        val frame = CountDownLatch(1)
        f.onUi { activity, _ ->
            f.connectIncoming()
            pad = Pad(activity, directEditor(activity))
            // Use an attached scheduler, keeping the synthetic Split surface outside the real IME.
            val window = activity.window.decorView
            pad.chrome.onSplitBlankAreaGesture = RemoteTouchpad.forEditor(window, pad.info)
            pad.send(MotionEvent.ACTION_DOWN, 3)
            pad.send(MotionEvent.ACTION_MOVE, 3, dx = 55)
            pad.send(MotionEvent.ACTION_MOVE, 3, dx = 75)
            assertTrue(f.backend.mouse.isEmpty())
            window.postOnAnimation { frame.countDown() }
        }
        assertTrue(frame.await(3, TimeUnit.SECONDS))
        f.onUi { _, _ ->
            assertEquals(listOf(listOf(0, 75, 0, 0)), f.backend.mouse)
            pad.send(MotionEvent.ACTION_UP, 3, dx = 75)
            assertEquals(1, f.backend.mouse.size)
        }
    }

    @Test fun pendingTapReleaseIsLoggedAgainstTheTapAndNotTheNextSwipe() = withMouseFixture { f ->
        val prefs = DebugDiagnosticsSettings.preferences(context)
        val key = DebugDiagnosticsSettings.KEY_ENABLED
        val previous = prefs.all[key]
        val journal = java.io.File(context.noBackupFilesDir, "probe76/mouse.log")
        var tap = 0L
        var swipe = 0L
        try {
            f.onUi { activity, _ ->
                f.connectIncoming()
                DebugDiagnosticsSettings.setEnabled(context, true)
                with(Pad(activity, directEditor(activity))) {
                    val offset = (400 * activity.resources.displayMetrics.density).toInt()
                    send(MotionEvent.ACTION_DOWN, 3)
                    tap = RouteTiming.currentId
                    send(MotionEvent.ACTION_UP, 3)
                    send(MotionEvent.ACTION_DOWN, 3, dx = offset, delay = 50)
                    swipe = RouteTiming.currentId
                    send(MotionEvent.ACTION_UP, 3, dx = offset + 70)
                }
            }
            assertTrue(tap != 0L && swipe != 0L && tap != swipe)
            val limit = SystemClock.uptimeMillis() + 3000
            fun rows() = if (journal.exists()) journal.readLines() else emptyList()
            while (rows().none { " id=$swipe " in it } && SystemClock.uptimeMillis() < limit)
                SystemClock.sleep(20)
            val lines = rows()
            assertTrue(lines.any { "release id=$tap attempts=1 accepted=true" in it })
            for (id in listOf(tap, swipe)) {
                val gesture = lines.single { "gesture " in it && " id=$id " in it }
                assertTrue("reports=1 failed=0" in gesture)
            }
        } finally {
            assertTrue(prefs.edit().apply { restoreValue(key, previous) }.commit())
            AppDiagnostics.configure(context)
        }
    }

    @Test fun persistentMouseProbeRetainsZeroReportAfterRecreationAndCanBeDisabled() = withMouseFixture { f ->
        val journal = java.io.File(context.noBackupFilesDir, "probe76/review.log")
        val before = if (journal.exists()) journal.readLines().size else 0
        fun simulate() {
            val down = MotionEvent.obtain(20L, 20L, MotionEvent.ACTION_DOWN, 0f, 0f, 0)
            try {
                RouteTiming.input(down, true)
                RouteTiming.stage("pad")
                RouteTiming.exit("noTarget")
                RouteTiming.finish("up")
            } finally { down.recycle() }
        }
        val prefs = DebugDiagnosticsSettings.preferences(context)
        val key = DebugDiagnosticsSettings.KEY_ENABLED
        val previous = prefs.all[key]
        try {
            f.onUi { _, _ ->
                f.connectIncoming()
                DebugDiagnosticsSettings.setEnabled(context, true)
                simulate()
            }
            val limit = SystemClock.uptimeMillis() + 3000
            while ((!journal.exists() || journal.readLines().size == before) && SystemClock.uptimeMillis() < limit)
                SystemClock.sleep(20)
            f.scenario.recreate()
            f.onUi { _, _ ->
                assertTrue(AppDiagnostics.isEnabled)
                DebugDiagnosticsSettings.setEnabled(context, false)
                simulate()
            }
            f.scenario.recreate()
            f.onUi { _, _ -> assertFalse(AppDiagnostics.isEnabled) }
            val rows = journal.readLines().drop(before)
            assertEquals(1, rows.size)
            assertTrue(rows.first().contains("reason=noTarget") && rows.first().contains("reports=0"))
            assertTrue(AppDiagnostics.getLogFileSize(context) >= journal.length())
        } finally {
            assertTrue(prefs.edit().apply { restoreValue(key, previous) }.commit())
            AppDiagnostics.configure(context)
        }
    }

    @Test fun splitMouseClicksAndRelativeMotionWorkInBothEditors() = withMouseFixture() { f ->
        f.onUi { activity, editor ->
            f.connectIncoming()
            val mode = activity.findViewById<SwitchCompat>(R.id.bluetooth_keyboard_immediate)
            val mouse = f.backend.mouse
            val release = listOf(0, 0, 0, 0)
            for (direct in listOf(true, false)) {
                if (!direct) clickMode(mode)
                assertEquals(direct, mode.isChecked)
                with(Pad(activity, if (direct) directEditor(activity) else editor)) {
                    send(MotionEvent.ACTION_DOWN, 3)
                    send(MotionEvent.ACTION_UP, 3)
                    twoDown()
                    send(MotionEvent.ACTION_POINTER_UP, 3, 7)
                    send(MotionEvent.ACTION_UP, 7)
                    assertEquals(listOf(listOf(1, 0, 0, 0), release, listOf(2, 0, 0, 0), release), mouse)
                    mouse.clear()
                    send(MotionEvent.ACTION_DOWN, 3)
                    send(MotionEvent.ACTION_MOVE, 3, dx = 300, dy = -150)
                    send(MotionEvent.ACTION_UP, 3, dx = 300, dy = -150)
                    assertTrue(mouse.all { it[0] == 0 && it[3] == 0 && it[1] in 0..127 })
                    assertEquals(300, mouse.sumOf { it[1] })
                    assertEquals(-150, mouse.sumOf { it[2] })
                    mouse.clear()
                    val distance = (54 * activity.resources.displayMetrics.density).toInt()
                    twoDown()
                    send(MotionEvent.ACTION_MOVE, 3, 7, dy = distance)
                    send(MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                        3, 7, dy = distance)
                    send(MotionEvent.ACTION_UP, 3, dx = 100, dy = distance)
                    assertEquals(listOf(listOf(0, 0, 0, -4)), mouse)
                    mouse.clear()
                }
            }
            assertTrue(f.backend.keyDowns().isEmpty())
        }
    }

    @Test fun singleTapReleasesOnTimeoutAndStationaryHoldPressesBeforeMovement() = withMouseFixture { f ->
        val tap = CountDownLatch(2)
        val held = CountDownLatch(1)
        val left = listOf(1, 0, 0, 0)
        val up = listOf(0, 0, 0, 0)
        lateinit var pad: Pad
        f.onUi { activity, _ ->
            f.connectIncoming()
            f.backend.onMouseReport = { tap.countDown() }
            pad = Pad(activity, directEditor(activity))
            pad.send(MotionEvent.ACTION_DOWN, 3)
            pad.send(MotionEvent.ACTION_UP, 3)
            assertEquals(listOf(left), f.backend.mouse)
        }
        assertTrue("Single tap never released", tap.await(3, TimeUnit.SECONDS))
        f.onUi { activity, _ ->
            assertEquals(listOf(left, up), f.backend.mouse)
            f.backend.mouse.clear()
            f.backend.onMouseReport = { held.countDown() }
            pad = Pad(activity, directEditor(activity))
            pad.send(MotionEvent.ACTION_DOWN, 3)
            assertTrue(f.backend.mouse.isEmpty())
        }
        assertTrue("No press while stationary", held.await(3, TimeUnit.SECONDS))
        f.onUi { _, _ ->
            assertEquals(listOf(left), f.backend.mouse)
            pad.send(MotionEvent.ACTION_MOVE, 3, dx = 60, delay = 450)
            pad.send(MotionEvent.ACTION_UP, 3, dx = 65)
            assertEquals(listOf(left, listOf(1, 65, 0, 0), up), f.backend.mouse)
        }
    }

    @Test fun doubleTapClicksTwiceButTapAndDragHoldsOnePressAcrossAllReports() = withMouseFixture { f ->
        f.onUi { activity, _ ->
            f.connectIncoming()
            val mouse = f.backend.mouse
            val left = listOf(1, 0, 0, 0)
            val up = listOf(0, 0, 0, 0)
            with(Pad(activity, directEditor(activity))) {
                fun tap() {
                    send(MotionEvent.ACTION_DOWN, 3)
                    send(MotionEvent.ACTION_UP, 3)
                }
                tap()
                tap()
                assertEquals(listOf(left, up, left, up), mouse)
                mouse.clear()
                tap()
                send(MotionEvent.ACTION_DOWN, 7, delay = 100)
                send(MotionEvent.ACTION_MOVE, 7, dx = 340, dy = 60)
                send(MotionEvent.ACTION_UP, 7, dx = 340, dy = 60)
                assertEquals(left, mouse.first())
                assertEquals(up, mouse.last())
                val drag = mouse.drop(1).dropLast(1)
                assertTrue(drag.all { it[0] == 1 && it[3] == 0 && it[1] in 1..127 })
                assertEquals(340, drag.sumOf { it[1] })
                assertEquals(60, drag.sumOf { it[2] })
                mouse.clear()
                tap()
                send(MotionEvent.ACTION_DOWN, 3)
                send(MotionEvent.ACTION_UP, 3, delay = 600)
                assertEquals(listOf(left, up), mouse)
            }
        }
    }

    @Test fun separateContactsAndInterruptionsDoNotLeaveADragActive() = withMouseFixture { f ->
        f.onUi { activity, _ ->
            f.connectIncoming()
            val mouse = f.backend.mouse
            val left = listOf(1, 0, 0, 0)
            val up = listOf(0, 0, 0, 0)
            with(Pad(activity, directEditor(activity))) {
                fun tap() {
                    send(MotionEvent.ACTION_DOWN, 3)
                    send(MotionEvent.ACTION_UP, 3)
                }
                for (offset in listOf(0, (400 * activity.resources.displayMetrics.density).toInt())) {
                    tap()
                    send(MotionEvent.ACTION_DOWN, 3, dx = offset, delay = if (offset == 0) 200 else 50)
                    send(MotionEvent.ACTION_UP, 3, dx = offset + 70)
                    assertEquals(listOf(left, up, listOf(0, 70, 0, 0)), mouse)
                    mouse.clear()
                }
                tap()
                send(MotionEvent.ACTION_DOWN, 3)
                send(MotionEvent.ACTION_MOVE, 3, dx = 90)
                send(MotionEvent.ACTION_CANCEL, 3)
                assertEquals(listOf(left, up), mouse)
                mouse.clear()
                tap()
                chrome.onSplitBlankAreaGesture = null
                assertEquals(listOf(left, up), mouse)
            }
        }
    }

    @Test fun splitMouseDiscardsInterruptedGesturesAndNeverReroutesToBrowser() = withFixture { f ->
        f.onUi { activity, editor ->
            f.connectIncoming()
            with(Pad(activity, editor)) {
                send(MotionEvent.ACTION_DOWN, 3)
                send(MotionEvent.ACTION_MOVE, 3, dx = 60)
                send(MotionEvent.ACTION_CANCEL, 3)
                send(MotionEvent.ACTION_DOWN, 3)
                // Between a short tap and a stationary long press.
                send(MotionEvent.ACTION_UP, 3, delay = 300)
                twoDown()
                send(MotionEvent.ACTION_POINTER_DOWN or (2 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 3, 7, 9)
                send(MotionEvent.ACTION_CANCEL, 3, 7, 9)
                twoDown()
                send(MotionEvent.ACTION_POINTER_UP, 3, 7, dx = 100)
                send(MotionEvent.ACTION_UP, 7, dx = 100)
                chrome.setSplitLayout(config.copy(allowBlankAreaGestures = false))
                send(MotionEvent.ACTION_DOWN, 3)
                send(MotionEvent.ACTION_UP, 3)
                chrome.setSplitLayout(config)
                send(MotionEvent.ACTION_DOWN, 3)
                selectDevice(activity, 1)
                selectDevice(activity, 0)
                send(MotionEvent.ACTION_UP, 3)
                selectDevice(activity, 1)
                send(MotionEvent.ACTION_DOWN, 3)
                send(MotionEvent.ACTION_UP, 3)
                assertTrue(f.backend.mouse.isEmpty())
                selectDevice(activity, 0)
                send(MotionEvent.ACTION_DOWN, 3)
                send(MotionEvent.ACTION_UP, 3)
                assertEquals(listOf(listOf(1, 0, 0, 0)), f.backend.mouse)
                chrome.setInputViewActive(false)
                assertEquals(listOf(0, 0, 0, 0), f.backend.mouse.last())
                assertEquals(2, f.backend.mouse.size)
                info.packageName = "example.foreign"
                assertNull(RemoteTouchpad.forEditor(chrome, info))
            }
        }
        assertTrue(requireNotNull(f.browser).receivedInput().isEmpty())
    }

    @Test fun aSingleBluetoothDeviceReceivesCommittedTextWithoutASendButton() = withFixture(withBrowser = false) { f ->
        f.onUi { activity, _ ->
            f.connectIncoming()
            f.backend.reports.clear()
            assertTrue(button(activity, R.id.bluetooth_keyboard_show_ime).isShown)
            assertFalse(devices(activity).isShown)
            val info = EditorInfo()
            val input = requireNotNull(directEditor(activity).onCreateInputConnection(info))
            assertEquals(InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, info.inputType and InputType.TYPE_MASK_VARIATION)
            assertTrue(input.commitText("a", 1))
            assertTrue(directEditor(activity).isSending)
        }
        awaitSendFinished(f)
        f.onUi { activity, _ ->
            assertEquals("", directEditor(activity).text.toString())
            assertReports(f.backend.reports, listOf(0x04 to 0))
        }
    }

    @Test fun switchingModeKeepsTheDraftAndUnsupportedTextRejectsTheWholeBatch() = withFixture(withBrowser = false) { f ->
        f.onUi { activity, editor ->
            f.connectIncoming()
            f.backend.reports.clear()
            val mode = activity.findViewById<SwitchCompat>(R.id.bluetooth_keyboard_immediate)
            assertTrue(mode.isChecked)
            clickMode(mode)
            assertFalse(mode.isChecked)
            assertFalse(button(activity, R.id.bluetooth_keyboard_show_ime).isShown)
            assertTrue(activity.findViewById<View>(R.id.remote_draft_controls).isShown)
            assertFalse(devices(activity).isShown)
            assertTrue(connection(editor).commitText("local draft", 1))
            clickMode(mode)
            assertFalse(mode.isChecked)
            assertEquals(RemoteKeyboardEditText.Mode.MANUAL, editor.mode)
            assertEquals("local draft", editor.text.toString())
            assertMessage(activity, R.string.bluetooth_keyboard_switch_empty)

            editor.setText("ASCII 中 suffix")
            sendWithEnter(activity)
            assertFalse(editor.isSending)
            assertEquals("ASCII 中 suffix", editor.text.toString())
            assertMessage(activity, R.string.bluetooth_keyboard_unsupported_text)
            assertTrue("No supported prefix may escape a rejected batch", f.backend.reports.isEmpty())

            editor.clearDraft()
            clickMode(mode)
            assertTrue(mode.isChecked)
            assertTrue(button(activity, R.id.bluetooth_keyboard_show_ime).isShown)
            val direct = directEditor(activity)
            assertTrue(connection(direct).commitText("A😀B", 1))
            assertFalse(direct.isSending)
            assertEquals("", direct.text.toString())
            assertMessage(activity, R.string.bluetooth_keyboard_unsupported_text)
            assertTrue(f.backend.reports.isEmpty())
        }
    }

    @Test fun asynchronousSuccessClearsOnlyAfterSendingAndConsumesModifiersOnce() = withFixture { f ->
        f.onUi { activity, editor ->
            f.connectIncoming()
            f.backend.callback.onLedsChanged(2) // Caps Lock changes letter Shift, not punctuation.
            f.backend.reports.clear()
            activity.findViewById<CheckBox>(R.id.bluetooth_keyboard_ctrl).isChecked = true
            assertTrue(connection(editor).commitText("aA!", 1))
            sendWithEnter(activity)
            assertTrue(editor.isSending)
            assertEquals("aA!", editor.text.toString())
            assertTrue("Transmission starts asynchronously", f.backend.reports.isEmpty())
            assertFalse(devices(activity).getChildAt(0)?.isEnabled == true)
            assertFalse(activity.findViewById<SwitchCompat>(R.id.bluetooth_keyboard_immediate).isEnabled)
            assertFalse(activity.findViewById<CheckBox>(R.id.bluetooth_keyboard_ctrl).isChecked)
            assertFalse(connection(editor).commitText("late edit", 1))
        }
        awaitSendFinished(f)
        f.onUi { activity, editor ->
            assertEquals("", editor.text.toString())
            assertMessage(activity, R.string.bluetooth_keyboard_sent)
            assertReports(f.backend.reports, listOf(0x04 to 3, 0x04 to 1, 0x1E to 3))
            f.backend.reports.clear()
            assertTrue(connection(editor).commitText("b", 1))
            sendWithEnter(activity)
        }
        awaitSendFinished(f)
        f.onUi { _, editor ->
            assertEquals("", editor.text.toString())
            assertReports(f.backend.reports, listOf(0x05 to HidKeyboardReport.LEFT_SHIFT))
        }
    }

    @Test fun failureKeepsTheDraftAndStoppingCancelsWithoutReplayingAfterReconnect() = withFixture { f ->
        f.onUi { activity, editor ->
            f.connectIncoming()
            f.backend.reports.clear()
            f.backend.failNextKeyDown = true
            assertTrue(connection(editor).commitText("ab", 1))
            sendWithEnter(activity)
        }
        awaitSendFinished(f)
        f.onUi { activity, editor ->
            assertEquals(Phase.ERROR, f.session.state.phase)
            assertEquals("ab", editor.text.toString())
            assertFalse(editor.inputAllowed)
            assertEquals(1, f.backend.keyDowns().size)
            assertEquals(1, f.backend.closeCount)
            assertMessage(activity, R.string.bluetooth_keyboard_send_interrupted)

            f.connectIncoming()
            assertTrue("Reconnect may release keys but must not retry the draft", f.backend.keyDowns().isEmpty())
            sendWithEnter(activity)
            assertTrue(editor.isSending)
            // Both actions happen in one UI turn, before a delayed keystroke can run.
            assertTrue(button(activity, R.id.bluetooth_keyboard_disconnect).performClick())
            assertFalse(editor.isSending)
            assertEquals("ab", editor.text.toString())
            assertEquals(Phase.IDLE, f.session.state.phase)
            assertTrue(f.backend.keyDowns().isEmpty())
            assertMessage(activity, R.string.bluetooth_keyboard_send_cancelled)
        }
        allowQueuedStrokeToExpire()
        f.onUi { activity, editor ->
            assertTrue(f.backend.keyDowns().isEmpty())
            f.connectIncoming()
            assertEquals("ab", editor.text.toString())
            assertTrue(f.backend.keyDowns().isEmpty())
            f.backend.reports.clear()
            sendWithEnter(activity)
        }
        awaitSendFinished(f)
        f.onUi { _, editor ->
            assertEquals("", editor.text.toString())
            assertReports(f.backend.reports, listOf(0x04 to 0, 0x05 to 0))
        }
    }

    @Test @SdkSuppress(minSdkVersion = 31)
    fun pausingStopsSendingWithoutDisconnectingAndMissingPermissionStopsOnResume() {
        requirePermissionNotGranted()
        withFixture { f ->
            lateinit var ownedEditor: RemoteKeyboardEditText
            val draft = "a".repeat(200)
            f.onUi { activity, editor ->
                ownedEditor = editor
                f.connectIncoming()
                f.backend.reports.clear()
                editor.setText(draft)
                sendWithEnter(activity)
                assertTrue(editor.isSending)
            }
            f.scenario.moveToState(Lifecycle.State.CREATED)
            var downCount = 0
            instrumentation.runOnMainSync {
                assertEquals(Phase.CONNECTED, f.session.state.phase)
                assertEquals(0, f.backend.closeCount)
                assertTrue(f.backend.disconnections.isEmpty())
                assertFalse(ownedEditor.inputAllowed)
                assertFalse(ownedEditor.isSending)
                assertEquals(draft, ownedEditor.text.toString())
                assertFalse(f.session.tap(0x04))
                assertArrayEquals("Pause releases physical keys", ByteArray(8), f.backend.reports.last())
                downCount = f.backend.keyDowns().size
            }
            allowQueuedStrokeToExpire()
            instrumentation.runOnMainSync { assertEquals(downCount, f.backend.keyDowns().size) }
            f.scenario.moveToState(Lifecycle.State.RESUMED)
            f.onUi { activity, editor ->
                assertEquals(Phase.IDLE, f.session.state.phase)
                assertEquals(1, f.backend.closeCount)
                assertFalse(editor.inputAllowed)
                assertFalse(devices(activity).getChildAt(0)?.isEnabled == true)
                assertEquals(draft, editor.text.toString())
                assertMessage(activity, R.string.bluetooth_keyboard_permission)
                assertEquals(downCount, f.backend.keyDowns().size)
            }
        }
    }

    @Test @SdkSuppress(minSdkVersion = 31)
    fun recreationKeepsDraftAndModeWithoutInventingConnectionOrReplacingEngineSnapshot() {
        requirePermissionNotGranted()
        withEngineSnapshot { expected ->
            withFixture(withBrowser = false) { f ->
                var marker: String? = null
                f.onUi { activity, editor ->
                    f.connectIncoming()
                    val mode = activity.findViewById<SwitchCompat>(R.id.bluetooth_keyboard_immediate)
                    clickMode(mode)
                    assertFalse(mode.isChecked)
                    assertEquals(RemoteKeyboardEditText.Mode.MANUAL, editor.mode)
                    editor.setText("unsent local draft")
                    marker = editor.privateImeOptions
                    assertEquals(expected, engineValues())
                }
                f.scenario.recreate()
                f.onUi { activity, editor ->
                    assertEquals("unsent local draft", editor.text.toString())
                    assertEquals(RemoteKeyboardEditText.Mode.MANUAL, editor.mode)
                    assertFalse(activity.findViewById<SwitchCompat>(R.id.bluetooth_keyboard_immediate).isChecked)
                    assertEquals(marker, editor.privateImeOptions)
                    assertEquals(Phase.IDLE, f.session.state.phase)
                    assertStatus(activity, R.string.bluetooth_keyboard_idle)
                    assertFalse(editor.inputAllowed)
                    assertFalse(devices(activity).getChildAt(0)?.isEnabled == true)
                    assertEquals(1, f.backend.closeCount)
                    assertTrue(f.backend.keyDowns().isEmpty())
                    f.backend.callback.onConnectionChanged(host, Connection.CONNECTED)
                    assertStatus(activity, R.string.bluetooth_keyboard_idle)
                    assertFalse(editor.inputAllowed)
                    assertEquals(expected, engineValues())
                }
            }
            assertEquals(expected, engineValues())
        }
    }

    private fun withFixture(withBrowser: Boolean = true, body: (Fixture) -> Unit) {
        val app = context.applicationContext as Application
        // Set this before the window starts, including after recreate. Merely hiding the keyboard
        // after launch would let the real IME observe this screen's private mode marker first.
        val isolation = object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, state: Bundle?) {
                if (activity !is BluetoothKeyboardActivity) return
                activity.window.addFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM)
            }
            override fun onActivityStarted(activity: Activity) {
                if (activity !is BluetoothKeyboardActivity) return
                // onActivityCreated runs inside super.onCreate, before this screen inflates its
                // layout. The window flag already excludes the IME; views are available now.
                editor(activity).apply {
                    showSoftInputOnFocus = false
                    isFocusable = false
                    clearFocus()
                }
                directEditor(activity).apply {
                    showSoftInputOnFocus = false
                    isFocusable = false
                    clearFocus()
                }
            }
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        }
        val fixture = Fixture()
        instrumentation.runOnMainSync {
            app.registerActivityLifecycleCallbacks(isolation)
            BluetoothKeyboardRuntime.replaceForTest(fixture.session)
        }
        try {
            ActivityScenario.launch(BluetoothKeyboardActivity::class.java).use { scenario ->
                fixture.scenario = scenario
                if (withBrowser) {
                    lateinit var url: String
                    scenario.onActivity { url = it.startLoopbackBrowserForTest() }
                    fixture.browser = BrowserFixture(url)
                    instrumentation.waitForIdleSync()
                }
                body(fixture)
            }
        } finally {
            instrumentation.runOnMainSync {
                try { BluetoothKeyboardRuntime.replaceForTest(null) }
                finally { app.unregisterActivityLifecycleCallbacks(isolation) }
            }
        }
    }

    private fun awaitSendFinished(f: Fixture) {
        val deadline = SystemClock.uptimeMillis() + 3_000L
        do {
            var finished = false
            f.onUi { activity, editor -> finished = !editor.isSending && !directEditor(activity).isSending }
            if (finished) return
            SystemClock.sleep(10)
        } while (SystemClock.uptimeMillis() < deadline)
        fail("The short owned transmission did not finish")
    }

    private fun allowQueuedStrokeToExpire() {
        val barrier = CountDownLatch(1)
        instrumentation.runOnMainSync {
            Handler(Looper.getMainLooper()).postDelayed({ barrier.countDown() }, 100L)
        }
        assertTrue("The UI must process the cancellation barrier", barrier.await(3, TimeUnit.SECONDS))
    }

    private fun assertReports(actual: List<ByteArray>, strokes: List<Pair<Int, Int>>) {
        assertEquals(strokes.size * 2, actual.size)
        strokes.forEachIndexed { index, (usage, modifiers) ->
            assertArrayEquals(byteArrayOf(modifiers.toByte(), 0, usage.toByte(), 0, 0, 0, 0, 0), actual[index * 2])
            assertArrayEquals(ByteArray(8), actual[index * 2 + 1])
        }
    }

    private fun requirePermissionNotGranted() = assumeTrue(
        "This test needs an ungranted permission; it never grants or revokes device permissions",
        context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
    )

    private val engineKeys get() = EngineFeature.entries.map { it.key } + listOf(
        PinyinSettings.KEY_SCHEME, PinyinSettings.KEY_TERRA_ALTERNATIVE_TONES, RemoteKeyboardMode.KEY_SNAPSHOT
    )
    private fun engineValues() = EngineSettings.preferences(context).all.filterKeys { it in engineKeys }

    private fun withEngineSnapshot(body: (Map<String, *>) -> Unit) {
        val prefs = EngineSettings.preferences(context)
        val before = engineValues()
        try {
            assertTrue(prefs.edit().apply {
                remove(RemoteKeyboardMode.KEY_SNAPSHOT)
                EngineFeature.entries.forEachIndexed { index, feature -> putBoolean(feature.key, index % 2 == 0) }
                putString(PinyinSettings.KEY_SCHEME, PinyinScheme.TERRA.schemaId)
                putBoolean(PinyinSettings.KEY_TERRA_ALTERNATIVE_TONES, true)
            }.commit())
            assertEquals(RemoteKeyboardMode.Result.ENABLED, RemoteKeyboardMode(prefs).toggle())
            // An existing remote-mode snapshot must survive later user changes and connection actions.
            assertTrue(prefs.edit().putBoolean(EngineFeature.ENGLISH_COMPLETION.key, true).commit())
            assertNotNull(prefs.getString(RemoteKeyboardMode.KEY_SNAPSHOT, null))
            body(engineValues())
        } finally {
            assertTrue("Restore the exact engine preferences and previous recovery record", prefs.edit().apply {
                engineKeys.forEach { key -> restoreValue(key, before[key]) }
            }.commit())
        }
    }

    private fun SharedPreferences.Editor.restoreValue(key: String, value: Any?) {
        when (value) {
            null -> remove(key)
            is Boolean -> putBoolean(key, value)
            is String -> putString(key, value)
            is Int -> putInt(key, value)
            is Long -> putLong(key, value)
            is Float -> putFloat(key, value)
            is Set<*> -> {
                @Suppress("UNCHECKED_CAST")
                putStringSet(key, value as Set<String>)
            }
            else -> error("Unsupported stored preference type")
        }
    }

    private fun editor(activity: Activity): RemoteKeyboardEditText = activity.findViewById(R.id.bluetooth_keyboard_editor)
    private fun directEditor(activity: Activity): RemoteKeyboardEditText = activity.findViewById(R.id.remote_direct_editor)
    private fun devices(activity: Activity): RadioGroup = activity.findViewById(R.id.remote_input_devices)
    private fun selectDevice(activity: Activity, position: Int) {
        val device = devices(activity).getChildAt(position)
        assertTrue(device.isEnabled)
        assertTrue(device.performClick())
    }

    private fun sendWithEnter(activity: Activity) {
        val info = EditorInfo()
        val input = requireNotNull(editor(activity).onCreateInputConnection(info))
        assertTrue(KeyboardInputController().handle(KeySlot(1f, action = KeyAction.ENTER), input, info))
    }
    private fun connection(editor: RemoteKeyboardEditText) = requireNotNull(editor.onCreateInputConnection(EditorInfo()))
    private fun button(activity: Activity, id: Int): Button = activity.findViewById(id)
    private fun clickMode(mode: SwitchCompat) {
        assertTrue("The mode switch must be available", mode.isEnabled)
        // CompoundButton can toggle through its checked listener while performClick returns false.
        // Callers verify the resulting mode, draft and feedback instead of that listener receipt.
        mode.performClick()
    }
    private fun assertStatus(activity: Activity, resource: Int, vararg args: Any) = assertEquals(
        activity.getString(resource, *args), activity.findViewById<TextView>(R.id.bluetooth_keyboard_status).text.toString()
    )
    private fun assertMessage(activity: Activity, resource: Int) = assertEquals(
        activity.getString(resource), activity.findViewById<TextView>(R.id.bluetooth_keyboard_feedback).text.toString()
    )
}
