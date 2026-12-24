package com.doodle.kakudai

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import kotlin.math.max

/** レンズモードの枠・十字線・外側の暗さを描く。タッチは一切受け取らない */
class LensOverlay(private val context: Context) {
    private val wm = context.getSystemService(WindowManager::class.java)
    private val view = LensView(context)
    private var attached = false

    /** 拡大中だけ表示する（常駐させると、アプリ側で「画面が覆われている」と判定される恐れがあるため） */
    fun show(width: Int, height: Int, s: MagnifierSettings) {
        view.applyStyle(s)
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
            x = 0
            y = 0
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            title = "KakudaiLens"
        }
        try {
            if (attached) wm.updateViewLayout(view, p) else { wm.addView(view, p); attached = true }
        } catch (t: Throwable) {
            CrashLog.record(context, "LensOverlay.show", t)
        }
    }

    /** 座標は画面全体を基準にした値 */
    fun update(cx: Float, cy: Float, radius: Float, stroke: Float) {
        if (attached) view.set(cx, cy, radius, stroke)
    }

    fun hide() {
        if (!attached) return
        attached = false
        runCatching { wm.removeViewImmediate(view) }
    }
}

@SuppressLint("ViewConstructor")
private class LensView(context: Context) : View(context) {
    private var cx = -9999f
    private var cy = -9999f
    private var radius = 0f
    private var stroke = 0f
    private var shape = LensShape.CIRCLE
    private var dimAlpha = 0
    private var crosshair = true
    private val loc = IntArray(2)
    private val path = Path()

    private val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val crossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    fun applyStyle(s: MagnifierSettings) {
        shape = s.lensShape
        val c = FRAME_COLORS[s.frameColorIndex.coerceIn(0, FRAME_COLORS.size - 1)]
        framePaint.color = c
        crossPaint.color = Color.argb(180, Color.red(c), Color.green(c), Color.blue(c))
        dimAlpha = s.dimPercent.coerceIn(0, 100) * 255 / 100
        crosshair = s.crosshair
    }

    fun set(cx: Float, cy: Float, radius: Float, stroke: Float) {
        this.cx = cx; this.cy = cy; this.radius = radius; this.stroke = stroke
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (radius <= 0f) return
        getLocationOnScreen(loc)
        val x = cx - loc[0]
        val y = cy - loc[1]
        path.reset()
        if (shape == LensShape.CIRCLE) {
            path.addCircle(x, y, radius, Path.Direction.CW)
        } else {
            val r = radius * 0.2f
            path.addRoundRect(x - radius, y - radius, x + radius, y + radius, r, r, Path.Direction.CW)
        }
        if (dimAlpha > 0) {
            canvas.save()
            canvas.clipOutPath(path)
            canvas.drawColor(Color.argb(dimAlpha, 0, 0, 0))
            canvas.restore()
        }
        if (stroke > 0f) {
            framePaint.strokeWidth = stroke
            canvas.drawPath(path, framePaint)
        }
        if (crosshair) {
            val len = radius * 0.12f
            crossPaint.strokeWidth = max(stroke * 0.5f, radius * 0.01f)
            canvas.drawLine(x - len, y, x + len, y, crossPaint)
            canvas.drawLine(x, y - len, x, y + len, crossPaint)
        }
    }
}
