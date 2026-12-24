package com.doodle.kakudai

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.hypot
import kotlin.math.min

@SuppressLint("ViewConstructor")
class TriggerButtonView(
    context: Context,
    private val listener: Listener,
) : View(context) {

    interface Listener {
        fun onTriggerDown(rawX: Float, rawY: Float): Boolean
        fun onTriggerMove(rawX: Float, rawY: Float)
        fun onTriggerEnd()
        fun onTriggerTap()
    }

    companion object {
        /** これより長く押す、または動かすと拡大鏡。短く離すとタップ扱い */
        const val HOLD_MS = 150L
    }

    private enum class State { IDLE, PENDING, ACTIVE, FAILED }

    var idleAlpha: Float = 1f
        set(value) {
            field = value.coerceIn(0.05f, 1f)
            if (state == State.IDLE && !error) alpha = field
        }
    var tapEnabled = true
        set(value) { field = value; invalidate() }
    var badgeOn = false
        set(value) { field = value; invalidate() }
    val isBusy: Boolean get() = state != State.IDLE

    private var state = State.IDLE
    private var trackingId = MotionEvent.INVALID_POINTER_ID
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var error = false
    private val density = resources.displayMetrics.density
    private val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val startRunnable = Runnable { if (state == State.PENDING) begin() }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66000000 }
    private val errorFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCCD32F2F.toInt() }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val badgeRing = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val badgeOnPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF43A047.toInt() }
    private val badgeOffPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF9E9E9E.toInt() }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = min(width, height) / 2f
        canvas.drawCircle(cx, cy, r, if (error) errorFill else fill)
        val lr = r * 0.32f
        val lx = cx - r * 0.1f
        val ly = cy - r * 0.1f
        canvas.drawCircle(lx, ly, lr, stroke)
        val d = lr * 0.707f
        canvas.drawLine(lx + d, ly + d, lx + d + r * 0.3f, ly + d + r * 0.3f, stroke)
        if (tapEnabled) {   // 右上の点：長押し拡大のオン／オフ
            val br = r * 0.2f
            val bx = cx + r * 0.62f
            val by = cy - r * 0.62f
            canvas.drawCircle(bx, by, br + 1.5f * density, badgeRing)
            canvas.drawCircle(bx, by, br, if (badgeOn) badgeOnPaint else badgeOffPaint)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (PinchZoom.current?.handle(e) == true) return true

        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                trackingId = e.getPointerId(0)
                downX = e.rawX; downY = e.rawY
                lastX = downX; lastY = downY
                if (tapEnabled) {
                    state = State.PENDING
                    postDelayed(startRunnable, HOLD_MS)
                } else {
                    begin()
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val i = e.findPointerIndex(trackingId)
                if (i >= 0) {
                    lastX = e.getRawX(i); lastY = e.getRawY(i)
                    if (state == State.PENDING && hypot(lastX - downX, lastY - downY) > slop) begin()
                    if (state == State.ACTIVE) {
                        val x = lastX; val y = lastY
                        safe("move") { listener.onTriggerMove(x, y) }
                    }
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (e.getPointerId(e.actionIndex) == trackingId) finish(tap = false)
            }
            MotionEvent.ACTION_UP -> { performClick(); finish(tap = state == State.PENDING) }
            MotionEvent.ACTION_CANCEL -> finish(tap = false)
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun begin() {
        removeCallbacks(startRunnable)
        val x = lastX; val y = lastY
        val ok = safe("down") { listener.onTriggerDown(x, y) } ?: false
        if (ok) {
            state = State.ACTIVE
            alpha = 0f
            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        } else {
            state = State.FAILED
            flashError()
        }
    }

    private fun finish(tap: Boolean) {
        removeCallbacks(startRunnable)
        val prev = state
        state = State.IDLE
        trackingId = MotionEvent.INVALID_POINTER_ID
        if (!error) alpha = idleAlpha
        when {
            prev == State.ACTIVE -> safe("end") { listener.onTriggerEnd() }
            tap -> {
                performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                safe("tap") { listener.onTriggerTap() }
            }
        }
    }

    /** 外部からの強制終了（画面オフ・回転など） */
    fun end() {
        if (state != State.IDLE) finish(tap = false)
    }

    private inline fun <T> safe(where: String, block: () -> T): T? =
        try {
            block()
        } catch (t: Throwable) {
            CrashLog.record(context, "TriggerButton.$where", t)
            post { flashError() }
            null
        }

    private fun flashError() {
        error = true
        alpha = 1f
        invalidate()
        postDelayed({
            error = false
            if (state == State.IDLE) alpha = idleAlpha
            invalidate()
        }, 600)
    }

    override fun onDetachedFromWindow() {
        end()
        super.onDetachedFromWindow()
    }
}
