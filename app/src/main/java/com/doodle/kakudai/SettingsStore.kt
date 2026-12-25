package com.doodle.kakudai

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.RectF

enum class MagnifierMode { LENS, WINDOW, FULLSCREEN }
enum class LensShape { CIRCLE, ROUNDED }
enum class LensAnchor { FINGER, FOCUS }
enum class MoveMode { DIRECT, RANGE, RELATIVE }
enum class PreviewTarget { LONG_PRESS_AREA, MOVE_RANGE }

val FRAME_COLORS = intArrayOf(
    Color.WHITE, Color.BLACK, 0xFFE53935.toInt(), 0xFF1E88E5.toInt(),
    0xFFFDD835.toInt(), 0xFF43A047.toInt(), 0xFFFF80AB.toInt(),
)
val FRAME_COLOR_NAMES = arrayOf("白", "黒", "赤", "青", "黄", "緑", "ピンク")

data class MagnifierSettings(
    // 拡大
    val mode: MagnifierMode = MagnifierMode.LENS,
    val scale: Float = 2.5f,
    val focusOffsetXDp: Int = 0,
    val focusOffsetYDp: Int = 0,
    // レンズ
    val lensAnchor: LensAnchor = LensAnchor.FINGER,
    val lensOffsetXDp: Int = 0,
    val lensOffsetYDp: Int = -160,
    val lensSizeDp: Int = 200,
    val lensShape: LensShape = LensShape.CIRCLE,
    val frameColorIndex: Int = 0,
    val frameWidthDp: Int = 3,
    val dimPercent: Int = 50,
    val crosshair: Boolean = true,
    val frameCompensation: Boolean = true,
    // 指の動かし方
    val moveMode: MoveMode = MoveMode.DIRECT,
    val moveLeftPct: Int = 15,
    val moveTopPct: Int = 15,
    val moveRightPct: Int = 85,
    val moveBottomPct: Int = 85,
    val moveGain: Float = 2.0f,
    // ボタン
    val buttonSizeDp: Int = 48,
    val buttonMarginStartDp: Int = 32,
    val buttonMarginBottomDp: Int = 48,
    val buttonOpacityPercent: Int = 100,
    val buttonTapToggle: Boolean = true,
    val hideButtonWithIme: Boolean = true,
    // 長押し
    val longPressEnabled: Boolean = true,
    val longPressMs: Int = 400,
    val targetPackages: Set<String> = emptySet(),
    val longPressSuppressWithIme: Boolean = true,
    val areaLeftPct: Int = 0,
    val areaTopPct: Int = 0,
    val areaRightPct: Int = 100,
    val areaBottomPct: Int = 100,
    val pinchEnabled: Boolean = true,
    val pinchRemember: Boolean = true,
)

/** %指定の矩形を画面全体基準の座標に変換する（左右・上下が逆でも正しく扱う） */
fun percentRect(l: Int, t: Int, r: Int, b: Int, w: Int, h: Int): RectF = RectF(
    minOf(l, r) / 100f * w, minOf(t, b) / 100f * h,
    maxOf(l, r) / 100f * w, maxOf(t, b) / 100f * h,
)

object SettingsStore {
    private const val PREFS = "kakudai_settings"
    const val KEY_PREVIEW = "preview_nonce"
    const val KEY_PREVIEW_TARGET = "preview_target"

    private const val K_PINCH = "pinch_enabled"
    private const val K_PINCH_REMEMBER = "pinch_remember"

    fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun requestPreview(context: Context, target: PreviewTarget) {
        prefs(context).edit()
            .putString(KEY_PREVIEW_TARGET, target.name)
            .putLong(KEY_PREVIEW, System.currentTimeMillis())
            .apply()
    }

    fun previewTarget(context: Context): PreviewTarget =
        prefs(context).enumOf(KEY_PREVIEW_TARGET, PreviewTarget.LONG_PRESS_AREA)

    private inline fun <reified T : Enum<T>> SharedPreferences.enumOf(key: String, d: T): T =
        runCatching { enumValueOf<T>(getString(key, d.name) ?: d.name) }.getOrDefault(d)

    private fun SharedPreferences.pct(key: String, d: Int) = getInt(key, d).coerceIn(0, 100)

    fun load(context: Context): MagnifierSettings {
        val d = MagnifierSettings()
        return runCatching {
            val p = prefs(context)
            MagnifierSettings(
                mode = p.enumOf("mode", d.mode),
                scale = p.getFloat("scale", d.scale),
                focusOffsetXDp = p.getInt("focus_x", d.focusOffsetXDp),
                focusOffsetYDp = p.getInt("focus_y", d.focusOffsetYDp),
                lensAnchor = p.enumOf("lens_anchor", d.lensAnchor),
                lensOffsetXDp = p.getInt("lens_x", d.lensOffsetXDp),
                lensOffsetYDp = p.getInt("lens_y", d.lensOffsetYDp),
                lensSizeDp = p.getInt("lens_size", d.lensSizeDp),
                lensShape = p.enumOf("lens_shape", d.lensShape),
                frameColorIndex = p.getInt("frame_color", d.frameColorIndex)
                    .coerceIn(0, FRAME_COLORS.size - 1),
                frameWidthDp = p.getInt("frame_width", d.frameWidthDp),
                dimPercent = p.pct("dim", d.dimPercent),
                crosshair = p.getBoolean("crosshair", d.crosshair),
                frameCompensation = p.getBoolean("frame_comp", d.frameCompensation),
                moveMode = p.enumOf("move_mode", d.moveMode),
                moveLeftPct = p.pct("move_left", d.moveLeftPct),
                moveTopPct = p.pct("move_top", d.moveTopPct),
                moveRightPct = p.pct("move_right", d.moveRightPct),
                moveBottomPct = p.pct("move_bottom", d.moveBottomPct),
                moveGain = p.getFloat("move_gain", d.moveGain).coerceIn(1f, 4f),
                buttonSizeDp = p.getInt("button_size_dp", d.buttonSizeDp),
                buttonMarginStartDp = p.getInt("button_margin_start_dp", d.buttonMarginStartDp),
                buttonMarginBottomDp = p.getInt("button_margin_bottom_dp", d.buttonMarginBottomDp),
                buttonOpacityPercent = p.getInt("button_opacity_percent", d.buttonOpacityPercent)
                    .coerceIn(5, 100),
                buttonTapToggle = p.getBoolean("button_tap_toggle", d.buttonTapToggle),
                hideButtonWithIme = p.getBoolean("hide_button_ime", d.hideButtonWithIme),
                longPressEnabled = p.getBoolean("long_press_enabled", d.longPressEnabled),
                longPressMs = p.getInt("long_press_ms", d.longPressMs),
                targetPackages = p.getStringSet("target_packages", emptySet())?.toSet() ?: emptySet(),
                longPressSuppressWithIme = p.getBoolean("lp_suppress_ime", d.longPressSuppressWithIme),
                areaLeftPct = p.pct("area_left", d.areaLeftPct),
                areaTopPct = p.pct("area_top", d.areaTopPct),
                areaRightPct = p.pct("area_right", d.areaRightPct),
                areaBottomPct = p.pct("area_bottom", d.areaBottomPct),
                pinchEnabled = p.getBoolean(K_PINCH, d.pinchEnabled),
                pinchRemember = p.getBoolean(K_PINCH_REMEMBER, d.pinchRemember),
            )
        }.getOrDefault(d)
    }

    fun save(context: Context, s: MagnifierSettings) {
        prefs(context).edit()
            .putString("mode", s.mode.name)
            .putFloat("scale", s.scale)
            .putInt("focus_x", s.focusOffsetXDp)
            .putInt("focus_y", s.focusOffsetYDp)
            .putString("lens_anchor", s.lensAnchor.name)
            .putInt("lens_x", s.lensOffsetXDp)
            .putInt("lens_y", s.lensOffsetYDp)
            .putInt("lens_size", s.lensSizeDp)
            .putString("lens_shape", s.lensShape.name)
            .putInt("frame_color", s.frameColorIndex)
            .putInt("frame_width", s.frameWidthDp)
            .putInt("dim", s.dimPercent)
            .putBoolean("crosshair", s.crosshair)
            .putBoolean("frame_comp", s.frameCompensation)
            .putString("move_mode", s.moveMode.name)
            .putInt("move_left", s.moveLeftPct)
            .putInt("move_top", s.moveTopPct)
            .putInt("move_right", s.moveRightPct)
            .putInt("move_bottom", s.moveBottomPct)
            .putFloat("move_gain", s.moveGain)
            .putInt("button_size_dp", s.buttonSizeDp)
            .putInt("button_margin_start_dp", s.buttonMarginStartDp)
            .putInt("button_margin_bottom_dp", s.buttonMarginBottomDp)
            .putInt("button_opacity_percent", s.buttonOpacityPercent)
            .putBoolean("button_tap_toggle", s.buttonTapToggle)
            .putBoolean("hide_button_ime", s.hideButtonWithIme)
            .putBoolean("long_press_enabled", s.longPressEnabled)
            .putInt("long_press_ms", s.longPressMs)
            .putStringSet("target_packages", HashSet(s.targetPackages))
            .putBoolean("lp_suppress_ime", s.longPressSuppressWithIme)
            .putInt("area_left", s.areaLeftPct)
            .putInt("area_top", s.areaTopPct)
            .putInt("area_right", s.areaRightPct)
            .putInt("area_bottom", s.areaBottomPct)
            .putBoolean(K_PINCH, s.pinchEnabled)
            .putBoolean(K_PINCH_REMEMBER, s.pinchRemember)
            .apply()
    }
}

/** サービスが観測した「最近前面に出たアプリ」の履歴 */
object RecentApps {
    private const val PREFS = "kakudai_recent"
    private const val KEY = "list"
    private const val MAX = 20

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun get(context: Context): List<String> =
        (prefs(context).getString(KEY, "") ?: "").split("\n").filter { it.isNotBlank() }

    fun add(context: Context, pkg: String) {
        val list = get(context).toMutableList()
        if (list.firstOrNull() == pkg) return
        list.remove(pkg)
        list.add(0, pkg)
        while (list.size > MAX) list.removeAt(list.lastIndex)
        prefs(context).edit().putString(KEY, list.joinToString("\n")).apply()
    }
}

/** 対象アプリ追加提案の状態（利用回数と「表示しない」アプリ） */
object TargetSuggestionStore {
    private const val PREFS = "kakudai_suggestion"
    private const val KEY_COUNTS = "counts"
    private const val KEY_DISMISSED = "dismissed"

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun counts(c: Context): MutableMap<String, Int> =
        (prefs(c).getString(KEY_COUNTS, "") ?: "")
            .split("\n")
            .mapNotNull { line ->
                val i = line.lastIndexOf('=')
                if (i <= 0) null else line.substring(0, i) to (line.substring(i + 1).toIntOrNull() ?: 0)
            }
            .toMap()
            .toMutableMap()

    private fun saveCounts(c: Context, counts: Map<String, Int>) {
        prefs(c).edit()
            .putString(KEY_COUNTS, counts.entries.joinToString("\n") { "${it.key}=${it.value}" })
            .apply()
    }

    /** 対象外アプリでボタン拡大を使った回数を増やし、合計を返す */
    fun incrementUse(context: Context, pkg: String): Int {
        val map = counts(context)
        val next = (map[pkg] ?: 0) + 1
        map[pkg] = next
        saveCounts(context, map)
        return next
    }

    fun resetUse(context: Context, pkg: String) {
        val map = counts(context)
        if (map.remove(pkg) != null) saveCounts(context, map)
    }

    fun isDismissed(context: Context, pkg: String): Boolean =
        pkg in (prefs(context).getStringSet(KEY_DISMISSED, emptySet()) ?: emptySet())

    fun dismiss(context: Context, pkg: String) {
        val set = (prefs(context).getStringSet(KEY_DISMISSED, emptySet()) ?: emptySet()).toMutableSet()
        set += pkg
        prefs(context).edit().putStringSet(KEY_DISMISSED, set).apply()
        resetUse(context, pkg)
    }
}
