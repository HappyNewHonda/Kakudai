package com.doodle.kakudai

import android.accessibilityservice.AccessibilityService
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo

/** pkg＝前面アプリ（システム画面では null）、imeVisible＝キーボード表示中か */
data class ForegroundState(val pkg: String?, val imeVisible: Boolean)

class ForegroundAppTracker(
    private val service: AccessibilityService,
    private val onChanged: (ForegroundState) -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    private var current: ForegroundState? = null
    private var lastEventPackage: String? = null
    private val evaluate = Runnable { evaluateNow() }

    fun onEvent(event: AccessibilityEvent) {
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            event.packageName?.toString()?.let { lastEventPackage = it }
        }
        handler.removeCallbacks(evaluate)
        handler.postDelayed(evaluate, 100)
    }

    fun reset() { current = null }

    fun evaluateNow() {
        val st = try {
            detect()
        } catch (t: Throwable) {
            CrashLog.record(service, "Tracker.detect", t)
            ForegroundState(null, false)
        }
        if (st != current) {
            current = st
            onChanged(st)
        }
    }

    fun stop() = handler.removeCallbacks(evaluate)

    private fun detect(): ForegroundState {
        val windows = service.windows
        val ime = windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        val active = windows.firstOrNull { it.isActive } ?: windows.firstOrNull { it.isFocused }
        val pkg = if (active == null || active.type != AccessibilityWindowInfo.TYPE_APPLICATION) null
        else active.root?.packageName?.toString() ?: lastEventPackage
        return ForegroundState(pkg, ime)
    }
}
