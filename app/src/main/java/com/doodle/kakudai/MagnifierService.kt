package com.doodle.kakudai

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.PointF
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast

class MagnifierService : AccessibilityService(),
    TriggerButtonView.Listener, LongPressTouchController.Listener {

    companion object {
        @Volatile var isRunning = false
            private set
        @Volatile private var instance: MagnifierService? = null
        private const val SUGGEST_AFTER_USES = 2

        /** 設定画面の診断表示用。前面アプリの履歴を含むため、対象アプリから戻っても確認できる。 */
        fun diagnosticSnapshot(): String =
            instance?.buildDiagnosticSnapshot() ?: "サービスが接続されていません"
    }

    private val foregroundHistory = ArrayDeque<String>()
    private var lastLongPressResult: String = "未実施"
    private var lastSuggestionResult: String = "未実施"

    private class Frame(
        val cx: Float, val cy: Float,
        val focusX: Float, val focusY: Float,
        val lensX: Float, val lensY: Float,
    )

    private var settings = MagnifierSettings()
    private lateinit var mapper: CoordinateMapper
    private lateinit var engine: SystemMagnifierEngine
    private lateinit var overlay: TriggerButtonOverlay
    private lateinit var lens: LensOverlay
    private lateinit var areaPreview: AreaPreviewOverlay
    private lateinit var suggestion: TargetSuggestionOverlay
    private lateinit var tracker: ForegroundAppTracker
    private lateinit var longPress: LongPressTouchController
    private val mainHandler = Handler(Looper.getMainLooper())

    private var connected = false
    private var foreground = ForegroundState(null, false)
    private var homePkg: String? = null
    private var recheckAfterGesture = false
    private var regionCenter = PointF()
    private var lensVisible = false
    private var gestureStartX = 0f
    private var gestureStartY = 0f
    private var lastAreaKey = -1L
    private var lastMoveKey = -1L
    private var pendingSuggestionPkg: String? = null

    private var liveScale: Float? = null
    private var lastFingerX = 0f
    private var lastFingerY = 0f
    private val pinch = PinchZoom(object : PinchZoom.Callback {
        override fun onPinchScale(scale: Float) {
            liveScale = scale
            engine.scaleOverride = scale
            try {
                moveMagnify(lastFingerX, lastFingerY) // 位置はそのまま、倍率だけ更新
            } catch (t: Throwable) {
                CrashLog.record(this@MagnifierService, "Pinch", t)
            }
        }
    })
    private fun currentScale(): Float = liveScale ?: settings.scale

    private val prefsListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            when (key) {
                SettingsStore.KEY_PREVIEW -> showPreview(SettingsStore.previewTarget(this))
                SettingsStore.KEY_PREVIEW_TARGET -> Unit
                else -> applySettings()
            }
        }

    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (!connected) return
            overlay.cancelGesture()
            longPress.disable()
            endMagnify()
            tracker.reset()
        }
    }

    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        try {
            mapper = CoordinateMapper(this)
            engine = SystemMagnifierEngine(this)
            overlay = TriggerButtonOverlay(this, this)
            lens = LensOverlay(this)
            areaPreview = AreaPreviewOverlay(this)
            suggestion = TargetSuggestionOverlay(
                this,
                onAdd = { pkg ->
                    SettingsStore.save(
                        this,
                        SettingsStore.load(this).let { it.copy(targetPackages = it.targetPackages + pkg) },
                    )
                    TargetSuggestionStore.resetUse(this, pkg)
                },
                onLater = { pkg -> TargetSuggestionStore.resetUse(this, pkg) },
                onNever = { pkg -> TargetSuggestionStore.dismiss(this, pkg) },
            )
            longPress = LongPressTouchController(this, this)
            tracker = ForegroundAppTracker(this) { onForegroundChanged(it) }
            homePkg = runCatching {
                packageManager.resolveActivity(
                    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                    PackageManager.MATCH_DEFAULT_ONLY,
                )?.activityInfo?.packageName
            }.getOrNull()
            SettingsStore.prefs(this).registerOnSharedPreferenceChangeListener(prefsListener)
            registerReceiver(
                screenOffReceiver,
                IntentFilter(Intent.ACTION_SCREEN_OFF),
                Context.RECEIVER_NOT_EXPORTED,
            )
            connected = true
            isRunning = true
            instance = this
            PinchZoom.current = pinch
            applySettings()
            tracker.evaluateNow()
        } catch (t: Throwable) {
            CrashLog.record(this, "onServiceConnected", t)
        }
    }

    private fun rectKey(l: Int, t: Int, r: Int, b: Int) = ((l * 1000L + t) * 1000L + r) * 1000L + b

    private fun applySettings() {
        if (!connected) return
        try {
            settings = SettingsStore.load(this)
            engine.mode = settings.mode
            engine.scale = settings.scale
            longPress.longPressMs = settings.longPressMs.toLong()
            longPress.triggerTapEnabled = settings.buttonTapToggle
            overlay.show(settings)
            updateLongPress()
            refreshButtonVisibility()

            val ak = rectKey(settings.areaLeftPct, settings.areaTopPct, settings.areaRightPct, settings.areaBottomPct)
            if (lastAreaKey >= 0 && ak != lastAreaKey) showPreview(PreviewTarget.LONG_PRESS_AREA)
            lastAreaKey = ak
            val mk = rectKey(settings.moveLeftPct, settings.moveTopPct, settings.moveRightPct, settings.moveBottomPct)
            if (lastMoveKey >= 0 && mk != lastMoveKey && settings.moveMode == MoveMode.RANGE) {
                showPreview(PreviewTarget.MOVE_RANGE)
            }
            lastMoveKey = mk
        } catch (t: Throwable) {
            CrashLog.record(this, "applySettings", t)
        }
    }

    private fun onForegroundChanged(st: ForegroundState) {
        foreground = st
        val time = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.JAPAN).format(java.util.Date())
        foregroundHistory.addFirst(
            "$time pkg=${st.pkg ?: "null"} ime=${st.imeVisible} " +
                "target=${st.pkg != null && st.pkg in settings.targetPackages}"
        )
        while (foregroundHistory.size > 8) foregroundHistory.removeLast()
        val pkg = st.pkg
        if (::suggestion.isInitialized) suggestion.hideIfDifferent(pkg)
        if (pkg != null && pkg != packageName && pkg != homePkg) RecentApps.add(this, pkg)
        updateLongPress()
        refreshButtonVisibility()
    }

    /** 指定アプリが前面にあり、キーボード非表示（設定時）のときだけ長押しモード */
    private fun updateLongPress() {
        if (!connected) return
        val pkg = foreground.pkg
        val imeBlock = settings.longPressSuppressWithIme && foreground.imeVisible
        val want = settings.longPressEnabled && !imeBlock &&
                pkg != null && pkg in settings.targetPackages
        if (!want && longPress.isMagnifying) {
            recheckAfterGesture = true
            return
        }
        try {
            if (want) longPress.enable() else longPress.disable()
        } catch (t: Throwable) {
            CrashLog.record(this, "updateLongPress", t)
            runCatching { longPress.disable() }
        }
    }

    private fun refreshButtonVisibility() {
        if (!connected) return
        overlay.setSuppressed(settings.hideButtonWithIme && foreground.imeVisible)
    }

    private fun toggleLongPress() {
        val on = !settings.longPressEnabled
        val pkg = foreground.pkg
        val msg = when {
            !on -> "長押し拡大：オフ"
            settings.targetPackages.isEmpty() -> "長押し拡大：オン（対象アプリが未選択です）"
            pkg != null && pkg in settings.targetPackages -> "長押し拡大：オン"
            else -> "長押し拡大：オン（対象アプリでのみ有効）"
        }
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        // タッチ処理の途中で状態を切り替えないよう、次のループで保存する
        mainHandler.post {
            SettingsStore.save(this, SettingsStore.load(this).copy(longPressEnabled = on))
        }
    }

    // ---- 範囲・座標 ----
    private fun areaRect(): RectF = percentRect(
        settings.areaLeftPct, settings.areaTopPct, settings.areaRightPct, settings.areaBottomPct,
        mapper.width, mapper.height,
    )

    private fun moveRect(): RectF = percentRect(
        settings.moveLeftPct, settings.moveTopPct, settings.moveRightPct, settings.moveBottomPct,
        mapper.width, mapper.height,
    )

    private fun showPreview(target: PreviewTarget) {
        if (!connected) return
        try {
            mapper.refresh()
            when (target) {
                PreviewTarget.LONG_PRESS_AREA ->
                    areaPreview.show(areaRect(), mapper.width, mapper.height, "長押しエリア", 0xFF00BCD4.toInt())
                PreviewTarget.MOVE_RANGE ->
                    areaPreview.show(moveRect(), mapper.width, mapper.height, "指を動かす範囲", 0xFFFF9800.toInt())
            }
        } catch (t: Throwable) {
            CrashLog.record(this, "showPreview", t)
        }
    }

    /** 指の位置 → 「指の動かし方」を反映した位置 */
    private fun mapFinger(x: Float, y: Float): PointF = when (settings.moveMode) {
        MoveMode.DIRECT -> PointF(x, y)
        MoveMode.RANGE -> {
            val r = moveRect()
            if (r.width() < 1f || r.height() < 1f) PointF(x, y)
            else PointF(
                ((x - r.left) / r.width()).coerceIn(0f, 1f) * (mapper.width - 1),
                ((y - r.top) / r.height()).coerceIn(0f, 1f) * (mapper.height - 1),
            )
        }
        MoveMode.RELATIVE -> {
            val g = settings.moveGain.coerceIn(1f, 4f)
            PointF(gestureStartX + (x - gestureStartX) * g, gestureStartY + (y - gestureStartY) * g)
        }
    }

    private fun compute(x: Float, y: Float): Frame {
        val m = mapFinger(x, y)
        val fx = mapper.clampX(m.x + mapper.dpToPx(settings.focusOffsetXDp))
        val fy = mapper.clampY(m.y + mapper.dpToPx(settings.focusOffsetYDp))
        if (settings.mode != MagnifierMode.LENS) return Frame(fx, fy, fx, fy, fx, fy)

        val s = currentScale()
        val half = mapper.dpToPx(settings.lensSizeDp) / 2f
        val ax = if (settings.lensAnchor == LensAnchor.FOCUS) fx else x
        val ay = if (settings.lensAnchor == LensAnchor.FOCUS) fy else y
        val lx = mapper.clampX(ax + mapper.dpToPx(settings.lensOffsetXDp), half)
        val ly = mapper.clampY(ay + mapper.dpToPx(settings.lensOffsetYDp), half)
        val cx = mapper.clampX(fx - (lx - regionCenter.x) / s)
        val cy = mapper.clampY(fy - (ly - regionCenter.y) / s)
        return Frame(cx, cy, fx, fy, lx, ly)
    }

    private fun updateLens(f: Frame) {
        if (!lensVisible) return
        val s = currentScale().coerceIn(1f, 8f)
        val half = mapper.dpToPx(settings.lensSizeDp) / 2f
        val stroke = mapper.dpToPx(settings.frameWidthDp)
        if (settings.frameCompensation) lens.update(f.focusX, f.focusY, half / s, stroke / s)
        else lens.update(f.lensX, f.lensY, half, stroke)
    }

    // ---- 拡大の共通処理 ----
    private fun beginMagnify(x: Float, y: Float): Boolean {
        mapper.refresh()
        gestureStartX = x
        gestureStartY = y
        lastFingerX = x
        lastFingerY = y
        regionCenter = engine.regionCenter() ?: PointF(mapper.width / 2f, mapper.height / 2f)
        val f = compute(x, y)
        if (!engine.start(f.cx, f.cy)) return false
        if (settings.mode == MagnifierMode.LENS && engine.activeFullscreen) {
            lens.show(mapper.width, mapper.height, settings)
            lensVisible = true
            updateLens(f)
        }
        if (settings.pinchEnabled && engine.activeFullscreen) pinch.arm(currentScale())   // 追加（4の修正）
        return true
    }

    private fun moveMagnify(x: Float, y: Float) {
        lastFingerX = x; lastFingerY = y
        val f = compute(x, y)
        engine.move(f.cx, f.cy)
        updateLens(f)
    }

    private fun endMagnify() {
        if (lensVisible) {
            lensVisible = false
            lens.hide()
        }
        engine.stop()
        if (recheckAfterGesture) {
            recheckAfterGesture = false
            updateLongPress()
        }
        pinch.disarm()
        val pinched = liveScale
        liveScale = null
        engine.scaleOverride = null
        if (pinched != null && settings.pinchRemember && pinched != settings.scale) {
            SettingsStore.save(this, settings.copy(scale = pinched))
        }
        refreshButtonVisibility()
    }

    // ---- ボタン ----
    override fun onTriggerDown(rawX: Float, rawY: Float): Boolean {
        val ok = beginMagnify(rawX, rawY)
        pendingSuggestionPkg = if (ok) suggestionCandidate() else null
        return ok
    }
    override fun onTriggerMove(rawX: Float, rawY: Float) = moveMagnify(rawX, rawY)
    override fun onTriggerEnd() {
        endMagnify()
        maybeShowSuggestion()
    }

    /**
     * 対象外アプリでボタン拡大を繰り返し使ったら、対象アプリへの追加を提案する。
     * ピッコマが対象未選択で長押しが効かなかった問題の再発防止。
     */
    private fun suggestionCandidate(): String? {
        val pkg = foreground.pkg
        val reason = when {
            !settings.longPressEnabled -> "長押し設定がオフ"
            pkg == null -> "前面アプリ不明"
            pkg == packageName -> "Kakudai自身"
            pkg == homePkg -> "ホームアプリ"
            pkg in settings.targetPackages -> "既に対象アプリ"
            TargetSuggestionStore.isDismissed(this, pkg) -> "表示しない設定"
            // ランチャーから起動できる通常アプリだけを対象にする（システムUI等を除く）
            packageManager.getLaunchIntentForPackage(pkg) == null -> "ランチャー起動不可"
            else -> null
        }
        if (reason != null) {
            lastSuggestionResult = "提案なし（$reason）pkg=${pkg ?: "null"}"
            return null
        }
        return pkg
    }

    private fun maybeShowSuggestion() {
        val pkg = pendingSuggestionPkg ?: return
        pendingSuggestionPkg = null
        if (foreground.pkg != pkg) return
        val uses = TargetSuggestionStore.incrementUse(this, pkg)
        lastSuggestionResult = "利用回数 $uses/$SUGGEST_AFTER_USES pkg=$pkg"
        if (uses < SUGGEST_AFTER_USES) return
        TargetSuggestionStore.resetUse(this, pkg)
        val label = runCatching {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
        }.getOrDefault(pkg)
        // 拡大終了直後の表示を避けて少し待つ
        mainHandler.postDelayed({
            if (connected && foreground.pkg == pkg && pkg !in settings.targetPackages) {
                lastSuggestionResult = "提案カード表示 pkg=$pkg"
                suggestion.show(pkg, label)
            } else {
                lastSuggestionResult = "提案カード表示を中止 pkg=$pkg 前面=${foreground.pkg}"
            }
        }, 350)
    }
    override fun onTriggerTap() = toggleLongPress()

    // ---- 長押し ----
    override fun isInsideTrigger(x: Float, y: Float): Boolean =
        overlay.boundsOnScreen()?.contains(x.toInt(), y.toInt()) == true
    override fun isInsideLongPressArea(x: Float, y: Float): Boolean {
        mapper.refresh()
        return areaRect().contains(x, y)
    }
    override fun onLongPressStart(x: Float, y: Float): Boolean {
        val ok = beginMagnify(x, y)
        lastLongPressResult = if (ok) "開始成功 x=${x.toInt()} y=${y.toInt()}" else "開始失敗 x=${x.toInt()} y=${y.toInt()}"
        return ok
    }
    override fun onLongPressMove(x: Float, y: Float) = moveMagnify(x, y)
    override fun onLongPressEnd() = endMagnify()
    override fun onTriggerTapped() = toggleLongPress()

    // ---- ライフサイクル ----
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (connected && event != null) tracker.onEvent(event)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (connected) overlay.cancelGesture()
    }

    override fun onInterrupt() {
        if (connected) overlay.cancelGesture()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        teardown()
        PinchZoom.current = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        teardown()
        PinchZoom.current = null
        super.onDestroy()
    }

    private fun buildDiagnosticSnapshot(): String {
        val pkg = foreground.pkg
        return buildString {
            appendLine("前面アプリ: ${pkg ?: "null"}")
            appendLine("対象アプリ一致: ${pkg != null && pkg in settings.targetPackages}")
            appendLine("対象アプリ一覧: ${settings.targetPackages.joinToString().ifEmpty { "未選択" }}")
            appendLine("キーボード表示中判定: ${foreground.imeVisible}")
            appendLine("長押し設定: ${if (settings.longPressEnabled) "オン" else "オフ"}")
            appendLine("長押し有効化中: ${if (::longPress.isInitialized) longPress.isEnabled else false}")
            appendLine("最後のタッチ: ${if (::longPress.isInitialized) longPress.lastTouchDescription else "未受信"}")
            appendLine("最後の長押し: $lastLongPressResult")
            appendLine("対象追加提案: $lastSuggestionResult")
            appendLine("バージョン: " + runCatching {
                packageManager.getPackageInfo(packageName, 0).versionName
            }.getOrDefault("不明"))
            appendLine("前面アプリ履歴:")
            if (foregroundHistory.isEmpty()) appendLine("  なし")
            else foregroundHistory.forEach { appendLine("  $it") }
        }.trimEnd()
    }

    private fun teardown() {
        if (instance === this) instance = null
        if (!connected) return
        connected = false
        isRunning = false
        runCatching { longPress.disable() }
        runCatching { tracker.stop() }
        runCatching { overlay.cancelGesture() }
        runCatching { lens.hide() }
        runCatching { areaPreview.hide() }
        runCatching { suggestion.hide() }
        runCatching { engine.stop() }
        runCatching { overlay.hide() }
        SettingsStore.prefs(this).unregisterOnSharedPreferenceChangeListener(prefsListener)
        runCatching { unregisterReceiver(screenOffReceiver) }
    }
}
