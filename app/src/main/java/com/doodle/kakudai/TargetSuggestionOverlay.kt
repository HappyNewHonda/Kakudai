package com.doodle.kakudai

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/**
 * 対象外アプリでボタン拡大を繰り返し使ったときに、
 * 「対象アプリに追加しますか？」と提案する小さなカード。
 */
class TargetSuggestionOverlay(
    private val context: Context,
    private val onAdd: (String) -> Unit,
    private val onLater: (String) -> Unit,
    private val onNever: (String) -> Unit,
) {
    private val wm = context.getSystemService(WindowManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var view: View? = null
    private var shownPkg: String? = null

    private fun dp(v: Int) = (v * context.resources.displayMetrics.density).toInt()

    fun show(pkg: String, appLabel: String) {
        hide()
        shownPkg = pkg

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(0xF21C1B1F.toInt())
                setStroke(dp(1), 0xFF49454F.toInt())
            }
            elevation = dp(8).toFloat()
        }
        root.addView(TextView(context).apply {
            text = "「$appLabel」を対象アプリに追加しますか？"
            setTextColor(Color.WHITE)
            textSize = 16f
        })
        root.addView(TextView(context).apply {
            text = "追加すると、このアプリで画面長押しでも拡大できるようになります。"
            setTextColor(0xFFCAC4D0.toInt())
            textSize = 13f
            setPadding(0, dp(6), 0, dp(8))
        })
        val buttons = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        buttons.addView(Button(context).apply {
            text = "表示しない"
            setOnClickListener { finish { onNever(pkg) } }
        })
        buttons.addView(Button(context).apply {
            text = "今はしない"
            setOnClickListener { finish { onLater(pkg) } }
        })
        buttons.addView(Button(context).apply {
            text = "追加する"
            setOnClickListener { finish { onAdd(pkg) } }
        })
        root.addView(buttons)

        val params = WindowManager.LayoutParams(
            dp(330),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(116)
            title = "KakudaiTargetSuggestion"
        }
        try {
            wm.addView(root, params)
            view = root
            handler.postDelayed({ hide() }, AUTO_DISMISS_MS)
        } catch (t: Throwable) {
            CrashLog.record(context, "TargetSuggestionOverlay.show", t)
            shownPkg = null
        }
    }

    private fun finish(action: () -> Unit) {
        hide()
        action()
    }

    fun hideIfDifferent(pkg: String?) {
        if (shownPkg != null && shownPkg != pkg) hide()
    }

    fun hide() {
        handler.removeCallbacksAndMessages(null)
        view?.let { runCatching { wm.removeViewImmediate(it) } }
        view = null
        shownPkg = null
    }

    private companion object {
        const val AUTO_DISMISS_MS = 15_000L
    }
}
