package com.example.ipa_board.bluetooth

import com.example.ipa_board.bluetooth.HidKeyboardBackend.Connection
import com.example.ipa_board.bluetooth.HidKeyboardBackend.Failure
import com.example.ipa_board.bluetooth.HidKeyboardBackend.Host

/** Owns one explicitly started connection. Nothing is queued for a later connection. */
class BluetoothKeyboardSession(
    private val createBackend: () -> HidKeyboardBackend,
    private val schedule: (Long, () -> Unit) -> (() -> Unit),
    private val changed: (State) -> Unit
) {
    enum class Phase { IDLE, STARTING, READY, CONNECTING, CONNECTED, ERROR }
    data class State(
        val phase: Phase = Phase.IDLE,
        val host: Host? = null,
        val leds: Int = 0,
        val failure: Failure? = null,
        val mouseAvailable: Boolean = true
    )

    var state = State()
        private set
    private var backend: HidKeyboardBackend? = null
    private var generation = 0L
    private var cancelDeadline: (() -> Unit)? = null
    private var inputEnabled = true

    // Each selection gets a new lease, even on reconnection to the same address.
    // Never route an in-progress gesture to a new editor, browser or computer.
    private var mouse: MouseTarget? = null

    internal inner class MouseTarget(val marker: String, private val host: Host) {
        private val connectionGeneration = generation
        private var pressed = false
        private var pressId = 0L

        // Only retry a neutral report, synchronously, on the original connection.
        // Detach ownership before sending: a failure can synchronously close the session.
        fun releaseButtons(): Boolean {
            if (!pressed) return true
            pressed = false
            val owner = pressId
            pressId = 0L
            val link = backend ?: return false
            val selection = mouse
            val neutral = HidMouseReport.input()
            var attempts = 1
            var accepted = RouteTiming.measureSend(owner) { link.sendMouse(host, neutral) }
            if (!accepted && generation == connectionGeneration && backend === link && mouse === selection &&
                state.phase == Phase.CONNECTED && state.mouseAvailable) {
                attempts++
                accepted = RouteTiming.measureSend(owner) { link.sendMouse(host, neutral) }
            }
            RouteTiming.release(owner, attempts, accepted)
            return accepted
        }

        fun send(report: ByteArray): Boolean {
            val link = backend ?: return false
            if (this !== mouse || !inputEnabled || state.phase != Phase.CONNECTED) return false
            val buttonsDown = report[0].toInt() != 0
            val owner = RouteTiming.currentId
            val releasing = pressed && !buttonsDown && report.all { it == 0.toByte() }
            val accepted = if (releasing) releaseButtons() else RouteTiming.measureSend(owner) { link.sendMouse(host, report) }
            if (this !== mouse) return false
            if (accepted) {
                if (buttonsDown && !pressed) pressId = owner
                pressed = buttonsDown
                return true
            }
            mouse = null
            if (pressed) releaseButtons()
            else if (!releasing) RouteTiming.measureSend(owner) { link.sendMouse(host, HidMouseReport.input()) }
            if (backend === link) publish(state.copy(mouseAvailable = false))
            return false
        }
    }

    // Invalidate the lease before cleanup so a stale timer cannot release a new target.
    private fun clearMouse() {
        val previous = mouse ?: return
        mouse = null
        val expected = generation
        if (!previous.releaseButtons() && generation == expected && mouse == null) {
            publish(state.copy(mouseAvailable = false))
        }
    }

    internal fun selectMouse(marker: String, address: String?) {
        val host = state.host
        if (address == null || host == null || host.address != address || !inputEnabled ||
            state.phase != Phase.CONNECTED || !state.mouseAvailable) {
            clearMouse()
        } else if (mouse?.marker != marker) {
            clearMouse()
            if (state.phase == Phase.CONNECTED && state.mouseAvailable && state.host === host && inputEnabled) {
                mouse = MouseTarget(marker, host)
            }
        }
    }

    internal fun mouseTarget(marker: String) = mouse?.takeIf { it.marker == marker }

    fun start() {
        if (state.phase != Phase.IDLE && state.phase != Phase.ERROR) return
        dispose()
        val expected = generation
        val link = createBackend()
        backend = link
        publish(State(Phase.STARTING))
        deadline(Phase.STARTING)
        link.start(object : HidKeyboardBackend.Callback {
            private fun current() = expected == generation && backend === link

            override fun onReady() {
                if (!current() || state.phase != Phase.STARTING) return
                cancelTimer()
                publish(State(Phase.READY))
            }

            override fun onConnectionChanged(host: Host, connection: Connection) {
                if (!current()) return
                if (state.host != null && state.host?.address != host.address) {
                    if (connection == Connection.CONNECTED || connection == Connection.CONNECTING) {
                        link.disconnect(host)
                    }
                    return
                }
                when (connection) {
                    Connection.CONNECTING -> {
                        if (state.phase == Phase.READY) {
                            publish(State(Phase.CONNECTING, host))
                            deadline(Phase.CONNECTING)
                        }
                    }
                    Connection.CONNECTED -> {
                        if (state.phase != Phase.READY && state.phase != Phase.CONNECTING) return
                        cancelTimer()
                        // Clear any state the receiver retained before enabling the keyboard.
                        if (!link.send(host, HidKeyboardReport.input())) {
                            if (current()) fail(Failure.SEND_FAILED)
                        } else if (current()) {
                            publish(State(Phase.CONNECTED, host))
                        }
                    }
                    Connection.DISCONNECTING, Connection.DISCONNECTED -> {
                        if (state.host?.address != host.address) return
                        // Close the registration too: a late reconnect must not resume input.
                        fail(Failure.CONNECTION_FAILED)
                    }
                }
            }

            override fun onMouseModeChanged(host: Host, enabled: Boolean) {
                if (!current() || state.phase != Phase.CONNECTED || state.host?.address != host.address) return
                if (!enabled) mouse = null
                publish(state.copy(mouseAvailable = enabled))
            }

            override fun onLedsChanged(leds: Int) {
                if (current() && state.phase == Phase.CONNECTED) {
                    publish(state.copy(leds = leds and 0x1f))
                }
            }

            override fun onFailure(failure: Failure) {
                if (current()) fail(failure)
            }
        })
    }

    fun bondedDevices(): List<Host> = backend?.bondedDevices().orEmpty()

    fun connect(host: Host) {
        if (state.phase != Phase.READY) return
        val link = backend ?: return
        val expected = generation
        publish(State(Phase.CONNECTING, host))
        deadline(Phase.CONNECTING)
        if (!link.connect(host) && expected == generation) fail(Failure.CONNECTION_FAILED)
    }

    /** A tap sends down and up immediately. Modifiers are applied only to this report pair. */
    fun tap(usage: Int, modifiers: Int = 0): Boolean {
        val report = HidKeyboardReport.input(modifiers, listOf(usage))
        if (!inputEnabled || state.phase != Phase.CONNECTED) return false
        val link = backend ?: return false
        val host = state.host ?: return false
        val expected = generation
        if (!link.send(host, report)) {
            if (expected == generation) fail(Failure.SEND_FAILED)
            return false
        }
        if (expected != generation) return false
        if (!link.send(host, HidKeyboardReport.input())) {
            if (expected == generation) fail(Failure.SEND_FAILED)
            return false
        }
        return expected == generation && state.phase == Phase.CONNECTED
    }

    fun releaseKeys() {
        val host = state.host ?: return
        val link = backend ?: return
        val expected = generation
        if (state.phase == Phase.CONNECTED && !link.send(host, HidKeyboardReport.input()) &&
            expected == generation) fail(Failure.SEND_FAILED)
    }

    /** Backgrounding releases keys without requesting disconnection or keeping the link alive. */
    fun setInputEnabled(enabled: Boolean) {
        inputEnabled = enabled
        if (!enabled) {
            clearMouse()
            releaseKeys()
        }
    }

    /** Explicit disconnect. Does not unpair or touch local input configuration. */
    fun stop() {
        dispose()
        publish(State())
    }

    private fun fail(failure: Failure) {
        val host = state.host
        dispose()
        publish(State(Phase.ERROR, host, failure = failure))
    }

    private fun dispose() {
        ++generation
        val previous = mouse
        mouse = null
        previous?.releaseButtons()
        cancelTimer()
        val old = backend
        backend = null
        val host = state.host
        if (old != null) {
            if (host != null && state.phase == Phase.CONNECTED) old.send(host, HidKeyboardReport.input())
            old.close()
        }
    }

    private fun deadline(phase: Phase) {
        cancelTimer()
        val expected = generation
        cancelDeadline = schedule(15_000) {
            if (expected == generation && state.phase == phase) fail(Failure.TIMEOUT)
        }
    }

    private fun cancelTimer() {
        cancelDeadline?.invoke()
        cancelDeadline = null
    }

    private fun publish(next: State) {
        state = next
        changed(next)
    }
}
