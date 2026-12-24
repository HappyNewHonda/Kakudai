package com.doodle.kakudai

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager

/** エリアや範囲を数秒だけ表示する（タッチは受け取らない） */
class AreaPreviewOverlay(private val context: Context) {
    private val wm = context.getSystemService(WindowManager::class.java)
    private val view = AreaView(context)
    private val handler = Handler(Looper.getMainLooper())
    private val hideRunnable = Runnable { hide() }
    private var attached = false

    fun show(area: RectF, width: Int, height: Int, label: String, color: Int) {
        view.area.set(area)
        view.label = label
        view.setColor(color)
        view.invalidate()
        val p = WindowManager.LayoutParams(
            width, height,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            title = "KakudaiAreaPreview"
        }
        try {
            if (attached) wm.updateViewLayout(view, p) else { wm.addView(view, p); attached = true }
        } catch (t: Throwable) {
            CrashLog.record(context, "AreaPreview.show", t)
        }
        handler.removeCallbacks(hideRunnable)
        handler.postDelayed(hideRunnable, 2000)
    }

    fun hide() {
        handler.removeCallbacks(hideRunnable)
        if (!attached) return
        attached = false
        runCatching { wm.removeViewImmediate(view) }
    }
}

@SuppressLint("ViewConstructor")
private class AreaView(context: Context) : View(context) {
    val area = RectF()
    var label = ""
    private val loc = IntArray(2)
    private val d = resources.displayMetrics.density
    private val fill = Paint()
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f * d
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 16f * d
        setShadowLayer(4f * d, 0f, 0f, Color.BLACK)
    }

    fun setColor(c: Int) {
        border.color = c
        fill.color = Color.argb(0x33, Color.red(c), Color.green(c), Color.blue(c))
    }

    override fun onDraw(canvas: Canvas) {
        getLocationOnScreen(loc)
        val r = RectF(area)
        r.offset(-loc[0].toFloat(), -loc[1].toFloat())
        canvas.save()
        canvas.clipOutRect(r)
        canvas.drawColor(0x88000000.toInt())
        canvas.restore()
        canvas.drawRect(r, fill)
        canvas.drawRect(r, border)
        canvas.drawText(label, r.left + 12f * d, r.top + 28f * d, text)
    }
}
