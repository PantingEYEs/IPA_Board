package com.example.ipa_board.bluetooth

import android.os.SystemClock
import android.view.MotionEvent
import com.example.ipa_board.diagnostics.AppDiagnostics

// Opt-in diagnostics. Counters and timing, never keyboard content.
internal object MouseJournal {
    private var state = "idle"
    private var bluetooth = false
    fun transition(phase: String, mouse: Boolean, foreground: Boolean, selection: String) {
        val next = "$phase/$mouse/$foreground/$selection"
        bluetooth = foreground && phase == "CONNECTED" && selection != "browser"
        if (state != next) {
            state = next
            AppDiagnostics.mouseSummary("state $next")
        }
    }
    fun watching() = AppDiagnostics.isEnabled && bluetooth
}

internal object RouteTiming {
    private var active: Trace? = null
    val currentId: Long get() = active?.id ?: 0L

    internal class Trace(ev: MotionEvent) {
        val id = System.nanoTime()
        val start = SystemClock.uptimeMillis()
        val downDelay = start - ev.downTime
        var route = "root"
        var eventMove = -1L
        var firstMove = -1L
        var firstDrag = -1L
        var firstSend = -1L
        var firstReturn = -1L
        var firstFrame = -1L
        var moves = 0
        var delivered = 0
        var maxFingers = 1
        var reports = 0
        var failed = 0
        var reason = "none"
        var maxCostUs = 0L
        var lastInput = -1L
        var lastFrame = -1L
        var lastSend = -1L
        var inputGap = 0L
        var frameGap = 0L
        var sendGap = 0L
        var slow = 0
        fun elapsed() = SystemClock.uptimeMillis() - start
    }
    fun input(ev: MotionEvent, remote: Boolean) {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            finish("interrupted")
            if (remote && MouseJournal.watching()) active = Trace(ev)
        }
        val t = active ?: return
        t.maxFingers = maxOf(t.maxFingers, ev.pointerCount)
        if (ev.actionMasked == MotionEvent.ACTION_MOVE) {
            val now = t.elapsed()
            if (t.moves++ == 0) {
                t.firstMove = now
                t.eventMove = (if (ev.historySize > 0) ev.getHistoricalEventTime(0) else ev.eventTime) - ev.downTime
            } else t.inputGap = maxOf(t.inputGap, now - t.lastInput)
            t.lastInput = now
        }
    }
    fun stage(label: String) { active?.route = label }
    fun exit(label: String) { active?.let { if (it.reason == "none") it.reason = label } }
    fun move() { active?.let { it.delivered++ } }
    fun drag() { active?.let { if (it.firstDrag < 0) it.firstDrag = it.elapsed() } }
    fun frame() {
        val t = active ?: return
        val now = t.elapsed()
        if (t.firstFrame < 0) t.firstFrame = now else t.frameGap = maxOf(t.frameGap, now - t.lastFrame)
        t.lastFrame = now
    }
    // Measure at the session boundary so rejected reports and cleanup sends are covered.
    inline fun measureSend(owner: Long, send: () -> Boolean): Boolean {
        val t = active?.takeIf { it.id == owner } ?: return send()
        val now = t.elapsed()
        if (t.firstSend < 0) t.firstSend = now else {
            t.sendGap = maxOf(t.sendGap, now - t.lastSend)
            if (now - t.lastSend >= 50) t.slow++
        }
        t.lastSend = now
        val start = System.nanoTime()
        val ok = send()
        t.maxCostUs = maxOf(t.maxCostUs, (System.nanoTime() - start) / 1000L)
        if (ok) {
            if (t.reports++ == 0) t.firstReturn = t.elapsed()
        } else t.failed++
        return ok
    }

    // A tap ends before its button is released. Link the outcome to the original
    // press without extending the gesture duration or charging a later gesture.
    fun release(owner: Long, attempts: Int, accepted: Boolean) {
        if (owner == 0L) return
        val review = !accepted || attempts > 1
        if (review || owner != currentId) {
            AppDiagnostics.mouseSummary("release id=$owner attempts=$attempts accepted=$accepted", review)
        }
    }

    fun finish(end: String) {
        val t = active ?: return
        active = null
        if (t.route != "pad" && t.reason == "none" && (t.moves < 2 || t.elapsed() < 100)) return
        with(t) {
            AppDiagnostics.mouseSummary("gesture dur=${elapsed()} id=$id delay=$downDelay route=$route end=$end reason=$reason " +
                "n=$maxFingers moves=$moves routed=$delivered event=$eventMove move=$firstMove drag=$firstDrag " +
                "frame=$firstFrame send=$firstSend returned=$firstReturn reports=$reports failed=$failed " +
                "inputGap=$inputGap frameGap=$frameGap sendGap=$sendGap slow=$slow costUs=$maxCostUs",
                reports == 0 || failed > 0 || reason != "none" || firstSend > 120 || sendGap >= 100)
        }
    }
}
