package com.doodle.kakudai

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.GestureDescription
import android.accessibilityservice.TouchInteractionController
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.MotionEvent
import android.view.ViewConfiguration
import kotlin.math.abs
import kotlin.math.hypot

class LongPressTouchController(
    private val service: AccessibilityService,
    private val listener: Listener,
) {
    interface Listener {
        fun isInsideTrigger(x: Float, y: Float): Boolean
        fun isInsideLongPressArea(x: Float, y: Float): Boolean
        fun onLongPressStart(x: Float, y: Float): Boolean
        fun onLongPressMove(x: Float, y: Float)
        fun onLongPressEnd()
        fun onTriggerTapped()
    }

    private enum class Phase { IDLE, PENDING, TAP_ONLY, TRIGGER_PENDING, DELEGATED, MAGNIFYING, CONSUMED }

    var longPressMs: Long = 400L
    var triggerTapEnabled = true
    var isEnabled = false
        private set
    @Volatile var lastTouchDescription: String = "未受信"
        private set
    val isMagnifying: Boolean get() = phase == Phase.MAGNIFYING

    private val handler = Handler(Looper.getMainLooper())
    private val slop = ViewConfiguration.get(service).scaledTouchSlop.toFloat()
    private var controller: TouchInteractionController? = null

    private var phase = Phase.IDLE
    private var pointerId = MotionEvent.INVALID_POINTER_ID
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f

    private var replayX = Float.NaN
    private var replayY = Float.NaN
    private var replayAt = 0L

    private val longPressRunnable = Runnable {
        if (phase == Phase.PENDING) startMagnify(lastX, lastY)
    }
    private val triggerRunnable = Runnable {
        if (phase == Phase.TRIGGER_PENDING) startMagnify(lastX, lastY)
    }

    private val callback = object : TouchInteractionController.Callback {
        override fun onMotionEvent(event: MotionEvent) {
            if (PinchZoom.current?.handle(event) == true) return
            try {
                handle(event)
            } catch (t: Throwable) {
                CrashLog.record(service, "LongPress.onMotionEvent", t)
                disable()
            }
        }

        override fun onStateChanged(state: Int) {
            if (state == TouchInteractionController.STATE_CLEAR && phase == Phase.DELEGATED) {
                phase = Phase.IDLE
            }
        }
    }

    fun enable() {
        if (isEnabled) return
        val c = service.getTouchInteractionController(Display.DEFAULT_DISPLAY)
        c.registerCallback(service.mainExecutor, callback)
        controller = c
        setTouchExploration(true)
        isEnabled = true
        phase = Phase.IDLE
        Log.d(TAG, "enabled")
    }

    fun disable() {
        if (!isEnabled) return
        isEnabled = false
        cancelTimers()
        val p = phase
        phase = Phase.IDLE
        if (p == Phase.MAGNIFYING) runCatching { listener.onLongPressEnd() }
        runCatching { controller?.unregisterAllCallbacks() }
        controller = null
        runCatching { setTouchExploration(false) }
        Log.d(TAG, "disabled")
    }

    private fun cancelTimers() {
        handler.removeCallbacks(longPressRunnable)
        handler.removeCallbacks(triggerRunnable)
    }

    private fun setTouchExploration(on: Boolean) {
        val info = service.serviceInfo ?: return
        val f = AccessibilityServiceInfo.FLAG_REQUEST_TOUCH_EXPLORATION_MODE
        info.flags = if (on) info.flags or f else info.flags and f.inv()
        service.serviceInfo = info
    }

    private fun handle(e: MotionEvent) {
        lastTouchDescription = "${MotionEvent.actionToString(e.actionMasked)} phase=$phase x=${e.x.toInt()} y=${e.y.toInt()}"
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancelTimers()
                pointerId = e.getPointerId(0)
                downX = e.x; downY = e.y
                lastX = downX; lastY = downY
                if (isReplayEcho(downX, downY)) { delegate(Phase.CONSUMED); return }
                if (listener.isInsideTrigger(downX, downY)) {
                    if (triggerTapEnabled) {
                        phase = Phase.TRIGGER_PENDING
                        handler.postDelayed(triggerRunnable, TriggerButtonView.HOLD_MS)
                    } else {
                        startMagnify(downX, downY)
                    }
                    return
                }
                if (!listener.isInsideLongPressArea(downX, downY)) {
                    delegate(Phase.TAP_ONLY)
                    return
                }
                phase = Phase.PENDING
                handler.postDelayed(longPressRunnable, longPressMs)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (phase == Phase.PENDING || phase == Phase.TAP_ONLY) delegate(Phase.CONSUMED)
            }
            MotionEvent.ACTION_MOVE -> {
                val i = e.findPointerIndex(pointerId)
                if (i < 0) return
                lastX = e.getX(i); lastY = e.getY(i)
                val moved = hypot(lastX - downX, lastY - downY) > slop
                when (phase) {
                    Phase.PENDING, Phase.TAP_ONLY -> if (moved) delegate(Phase.CONSUMED)
                    Phase.TRIGGER_PENDING -> if (moved) startMagnify(lastX, lastY)
                    Phase.MAGNIFYING -> listener.onLongPressMove(lastX, lastY)
                    else -> Unit
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (phase == Phase.MAGNIFYING && e.getPointerId(e.actionIndex) == pointerId) {
                    phase = Phase.CONSUMED
                    listener.onLongPressEnd()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                cancelTimers()
                val p = phase
                phase = Phase.IDLE
                val up = e.actionMasked == MotionEvent.ACTION_UP
                when (p) {
                    Phase.PENDING, Phase.TAP_ONLY -> if (up) replayTap(downX, downY)
                    Phase.TRIGGER_PENDING -> if (up) listener.onTriggerTapped()
                    Phase.MAGNIFYING -> listener.onLongPressEnd()
                    else -> Unit
                }
            }
        }
    }

    private fun startMagnify(x: Float, y: Float) {
        cancelTimers()
        phase = if (listener.onLongPressStart(x, y)) Phase.MAGNIFYING else Phase.CONSUMED
    }

    private fun delegate(fallback: Phase): Boolean {
        cancelTimers()
        val c = controller
        if (c == null) { phase = fallback; return false }
        return try {
            c.requestDelegating()
            phase = Phase.DELEGATED
            true
        } catch (t: IllegalStateException) {
            Log.w(TAG, "requestDelegating failed", t)
            phase = fallback
            false
        }
    }

    private fun replayTap(x: Float, y: Float) {
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, TAP_MS))
            .build()
        replayX = x; replayY = y
        replayAt = SystemClock.uptimeMillis()
        if (!service.dispatchGesture(gesture, null, null)) Log.w(TAG, "dispatchGesture rejected")
    }

    private fun isReplayEcho(x: Float, y: Float): Boolean {
        if (replayX.isNaN()) return false
        val hit = SystemClock.uptimeMillis() - replayAt < 500 &&
                abs(x - replayX) < 4f && abs(y - replayY) < 4f
        if (hit) { replayX = Float.NaN; replayY = Float.NaN }
        return hit
    }

    companion object {
        private const val TAG = "KakudaiLongPress"
        private const val TAP_MS = 60L
    }
}
