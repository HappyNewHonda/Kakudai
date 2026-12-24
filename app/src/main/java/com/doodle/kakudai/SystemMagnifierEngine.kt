package com.doodle.kakudai

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.MagnificationConfig
import android.content.pm.PackageManager
import android.graphics.PointF
import android.util.Log

class SystemMagnifierEngine(private val service: AccessibilityService) {

    var mode: MagnifierMode = MagnifierMode.LENS
    var scale: Float = 2.5f

    var scaleOverride: Float? = null

    private val windowSupported =
        service.packageManager.hasSystemFeature(PackageManager.FEATURE_WINDOW_MAGNIFICATION)

    private var activeMode = MagnificationConfig.MAGNIFICATION_MODE_FULLSCREEN
    var isActive = false
        private set
    /** 実際に全画面拡大で動いているか（レンズ枠を出すかの判定に使う） */
    val activeFullscreen: Boolean
        get() = isActive && activeMode == MagnificationConfig.MAGNIFICATION_MODE_FULLSCREEN

    /** 全画面拡大の基準になる領域の中心（ナビゲーションバーを除いた範囲） */
    fun regionCenter(): PointF? = runCatching {
        val b = service.magnificationController.magnificationRegion.bounds
        if (b.isEmpty) null else PointF(b.exactCenterX(), b.exactCenterY())
    }.getOrNull()

    fun start(x: Float, y: Float): Boolean {
        if (isActive) stop()
        val candidates = if (mode == MagnifierMode.WINDOW && windowSupported) {
            intArrayOf(
                MagnificationConfig.MAGNIFICATION_MODE_WINDOW,
                MagnificationConfig.MAGNIFICATION_MODE_FULLSCREEN,
            )
        } else {
            intArrayOf(MagnificationConfig.MAGNIFICATION_MODE_FULLSCREEN)
        }
        for (m in candidates) {
            if (apply(m, x, y)) {
                activeMode = m
                isActive = true
                return true
            }
        }
        Log.w(TAG, "magnification start failed")
        return false
    }

    fun move(x: Float, y: Float) {
        if (isActive) apply(activeMode, x, y)
    }

    fun stop() {
        if (!isActive) return
        isActive = false
        val off = runCatching {
            service.magnificationController.setMagnificationConfig(
                MagnificationConfig.Builder().setMode(activeMode).setActivated(false).build(),
                false,
            )
        }.getOrDefault(false)
        if (!off) runCatching { service.magnificationController.resetCurrentMagnification(false) }
    }

    private fun apply(m: Int, x: Float, y: Float): Boolean = runCatching {
        service.magnificationController.setMagnificationConfig(
            MagnificationConfig.Builder()
                .setMode(m)
                .setScale((scaleOverride ?: scale.coerceIn(1f, 8f)).coerceIn(1f, 8f))
                .setCenterX(x)
                .setCenterY(y)
                .setActivated(true)
                .build(),
            false,
        )
    }.onFailure { Log.w(TAG, "setMagnificationConfig error", it) }.getOrDefault(false)

    companion object { private const val TAG = "SystemMagnifier" }
}
