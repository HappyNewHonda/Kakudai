package com.doodle.kakudai

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.view.Gravity
import android.view.View
import android.view.WindowManager

class TriggerButtonOverlay(
    private val context: Context,
    listener: TriggerButtonView.Listener,
) {
    private val wm = context.getSystemService(WindowManager::class.java)
    private val view = TriggerButtonView(context, listener)
    private var attached = false
    private var suppressed = false
    private var last: MagnifierSettings? = null

    private fun dp(v: Int) = (v * context.resources.displayMetrics.density).toInt()

    private fun params(s: MagnifierSettings) = WindowManager.LayoutParams(
        dp(s.buttonSizeDp),
        dp(s.buttonSizeDp),
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                (if (suppressed) WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE else 0),
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.BOTTOM or Gravity.START
        x = dp(s.buttonMarginStartDp)
        y = dp(s.buttonMarginBottomDp)
        layoutInDisplayCutoutMode =
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        title = "KakudaiTrigger"
    }

    fun show(s: MagnifierSettings) {
        last = s
        view.idleAlpha = s.buttonOpacityPercent / 100f
        view.tapEnabled = s.buttonTapToggle
        view.badgeOn = s.longPressEnabled
        applyLayout()
    }

    private fun applyLayout() {
        val s = last ?: return
        view.visibility = if (suppressed) View.INVISIBLE else View.VISIBLE
        try {
            if (attached) wm.updateViewLayout(view, params(s))
            else { wm.addView(view, params(s)); attached = true }
        } catch (t: Throwable) {
            CrashLog.record(context, "TriggerButtonOverlay.apply", t)
        }
    }

    /** キーボード表示中などにボタンを隠す（触れても反応しない）。操作中は変更しない */
    fun setSuppressed(v: Boolean) {
        if (v == suppressed || view.isBusy) return
        suppressed = v
        if (attached) applyLayout()
    }

    fun hide() {
        if (!attached) return
        view.end()
        runCatching { wm.removeViewImmediate(view) }
        attached = false
    }

    fun cancelGesture() = view.end()

    fun boundsOnScreen(): Rect? {
        if (!attached || suppressed || !view.isAttachedToWindow) return null
        val loc = IntArray(2)
        view.getLocationOnScreen(loc)
        return Rect(loc[0], loc[1], loc[0] + view.width, loc[1] + view.height)
    }
}
