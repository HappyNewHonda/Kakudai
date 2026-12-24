package com.doodle.kakudai

import android.view.MotionEvent
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * 拡大中の2本目の指によるピンチで倍率を変える。
 * arm() されていない間は何もしない（従来動作のまま）。
 * handle() が true を返したイベントは、呼び出し側で処理しないこと。
 */
class PinchZoom(private val callback: Callback) {

    interface Callback {
        fun onPinchScale(scale: Float)
    }

    companion object {
        /** サービスが接続中だけセットする。各タッチ処理から参照する */
        @Volatile var current: PinchZoom? = null
        const val MIN_SCALE = 1f
        const val MAX_SCALE = 8f
        private const val MIN_START_SPAN_PX = 30f
    }

    private var armed = false
    private var scale = 2.5f
    private var baseScale = 2.5f
    private var startSpan = 0f
    private var primaryId = -1
    private var secondId = -1
    /** 最初の指が先に離れた → 最後の指が離れるまで全部飲み込む */
    private var draining = false

    fun arm(initialScale: Float) {
        armed = true
        scale = clamp(initialScale)
        secondId = -1
    }

    fun disarm() {
        armed = false
        secondId = -1
    }

    fun handle(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                primaryId = e.getPointerId(0)
                secondId = -1
                draining = false
                return false
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                secondId = -1
                draining = false
                return false // 従来の終了処理に任せる
            }
        }
        if (!armed && !draining) return false

        when (e.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (!draining && secondId == -1) {
                    secondId = e.getPointerId(e.actionIndex)
                    startSpan = span(e)
                    baseScale = scale
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (draining) return true
                if (secondId == -1) return false // 1本指 → 従来どおり指に追従
                val sp = span(e)
                if (startSpan < MIN_START_SPAN_PX) {
                    // 指同士が近すぎる状態で始まった → 離れた時点を基準にする
                    if (sp >= MIN_START_SPAN_PX) { startSpan = sp; baseScale = scale }
                    return true
                }
                if (sp > 0f) {
                    val next = clamp(baseScale * sp / startSpan)
                    if (next != scale) {
                        scale = next
                        callback.onPinchScale(next)
                    }
                }
                return true // ピンチ中は位置固定
            }
            MotionEvent.ACTION_POINTER_UP -> {
                when (e.getPointerId(e.actionIndex)) {
                    primaryId -> { draining = true; secondId = -1 }
                    secondId -> secondId = -1
                }
                return true
            }
        }
        return draining || secondId != -1
    }

    private fun span(e: MotionEvent): Float {
        val a = e.findPointerIndex(primaryId)
        val b = e.findPointerIndex(secondId)
        if (a < 0 || b < 0) return 0f
        return hypot(e.getRawX(a) - e.getRawX(b), e.getRawY(a) - e.getRawY(b))
    }

    private fun clamp(v: Float): Float =
        ((v * 10f).roundToInt() / 10f).coerceIn(MIN_SCALE, MAX_SCALE)
}
