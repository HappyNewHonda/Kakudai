package com.doodle.kakudai

import android.content.Context
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.view.Display

class CoordinateMapper(private val context: Context) {
    private val displayManager = context.getSystemService(DisplayManager::class.java)
    private val density = context.resources.displayMetrics.density

    var width = 0
        private set
    var height = 0
        private set

    /** 回転を反映するため、拡大開始ごとに呼ぶ */
    fun refresh() {
        runCatching {
            val p = Point()
            @Suppress("DEPRECATION")
            displayManager.getDisplay(Display.DEFAULT_DISPLAY).getRealSize(p)
            width = p.x
            height = p.y
        }.onFailure {
            val m = context.resources.displayMetrics
            width = m.widthPixels
            height = m.heightPixels
        }
    }

    fun dpToPx(dp: Int): Float = dp * density

    fun clampX(v: Float, margin: Float = 0f): Float {
        if (width <= 0) refresh()
        return clamp(v, margin, width - 1 - margin)
    }

    fun clampY(v: Float, margin: Float = 0f): Float {
        if (height <= 0) refresh()
        return clamp(v, margin, height - 1 - margin)
    }

    private fun clamp(v: Float, lo: Float, hi: Float): Float =
        if (lo > hi) (lo + hi) / 2f else v.coerceIn(lo, hi)
}
