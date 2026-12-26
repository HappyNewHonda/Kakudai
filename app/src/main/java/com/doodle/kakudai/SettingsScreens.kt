@file:OptIn(ExperimentalMaterial3Api::class)

package com.doodle.kakudai

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

interface SettingsActions {
    fun openAccessibility()
    fun openAppInfo()
    fun openAppPicker()
    fun preview(target: PreviewTarget)
    fun clearError()
    fun appLabel(pkg: String): String
}

private enum class Tab(val label: String, val title: String, val icon: ImageVector) {
    HOME("ホーム", "押下拡大鏡", Icons.Default.Home),
    MAGNIFY("拡大", "拡大の設定", Icons.Default.Search),
    TOUCH("操作", "操作の設定", Icons.Default.Edit),
    BUTTON("ボタン", "ボタンの設定", Icons.Default.Place),
}

private val MODE_OPTIONS = listOf(
    MagnifierMode.LENS to "レンズ",
    MagnifierMode.WINDOW to "窓",
    MagnifierMode.FULLSCREEN to "全画面",
)
private val dpFmt: (Int) -> String = { "$it dp" }
private val pctFmt: (Int) -> String = { "$it %" }

@Composable
fun SettingsApp(
    s: MagnifierSettings,
    running: Boolean,
    error: String?,
    onChange: (MagnifierSettings) -> Unit,
    actions: SettingsActions,
) {
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    Scaffold(
        topBar = { TopAppBar(title = { Text(tab.title) }) },
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = { tab = t },
                        icon = { Icon(t.icon, contentDescription = null) },
                        label = { Text(t.label) },
                    )
                }
            }
        },
    ) { padding ->
        key(tab) {
            Column(
                Modifier.fillMaxSize().padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 8.dp),
            ) {
                when (tab) {
                    Tab.HOME -> HomeTab(s, running, error, onChange, actions)
                    Tab.MAGNIFY -> MagnifyTab(s, onChange)
                    Tab.TOUCH -> TouchTab(s, onChange, actions)
                    Tab.BUTTON -> ButtonTab(s, onChange)
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

private fun targetSummary(s: MagnifierSettings, a: SettingsActions): String =
    if (s.targetPackages.isEmpty()) "対象アプリ：未選択"
    else s.targetPackages.joinToString("、") { a.appLabel(it) }

// ================= ホーム =================
@Composable
private fun HomeTab(
    s: MagnifierSettings, running: Boolean, error: String?,
    onChange: (MagnifierSettings) -> Unit, a: SettingsActions,
) {
    StatusCard(running, a)

    SectionCard("よく使う設定", icon = Icons.Default.Star, initiallyExpanded = true) {
        SwitchRow("長押しで拡大", null, s.longPressEnabled) {
            onChange(s.copy(longPressEnabled = it))
        }
        ListItem(
            headlineContent = { Text("対象アプリ") },
            supportingContent = { Text(targetSummary(s, a)) },
            trailingContent = { Icon(Icons.Default.KeyboardArrowRight, contentDescription = null) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            modifier = Modifier.clickable { a.openAppPicker() },
        )
        FloatSlider("倍率", s.scale, 1f..8f, 0.5f, { "${fmt1(it)} 倍" }) { onChange(s.copy(scale = it)) }
        Hint("拡大方式や細かい調整は下のタブにあります。")
    }

    SectionCard("使い方", icon = Icons.Default.Info) {
        Hint("・左下のボタンを押し続ける（またはドラッグする）と拡大鏡が出ます。指を離すと消えます。")
        Hint("・ボタンをタップすると、長押し拡大のオン／オフを切り替えます（右上の点：緑＝オン、灰＝オフ）。")
        Hint("・対象アプリでは、画面を長押しするだけで拡大鏡が出ます。キーボード表示中は自動で無効になります。")
    }

    SectionCard("緊急停止", subtitle = "画面が操作できなくなったときの備え", icon = Icons.Default.Lock) {
        Hint("ユーザー補助の設定 → 押下拡大鏡 → ショートカットで「音量キーを長押し」を有効にすると、音量の上下を3秒押し続けるだけでサービスを停止できます。")
        TextButton(onClick = a::openAccessibility) { Text("ユーザー補助の設定を開く") }
    }

    DiagnosticsCard()

    SectionCard(
        "エラー記録",
        subtitle = if (error == null) "記録はありません" else "記録があります",
        icon = Icons.Default.Warning,
    ) {
        if (error == null) {
            Hint("記録はありません")
        } else {
            val clipboard = LocalClipboardManager.current
            SelectionContainer {
                Text(error, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
            }
            Row {
                TextButton(onClick = { clipboard.setText(AnnotatedString(error)) }) { Text("コピー") }
                TextButton(onClick = a::clearError) { Text("消去") }
            }
        }
    }
}

@Composable
private fun DiagnosticsCard() {
    var text by remember { mutableStateOf(MagnifierService.diagnosticSnapshot()) }
    LaunchedEffect(Unit) {
        while (true) {
            text = MagnifierService.diagnosticSnapshot()
            delay(500)
        }
    }
    SectionCard(
        "診断",
        subtitle = "長押しが効かないアプリの確認用",
        icon = Icons.Default.Info,
    ) {
        Hint("対象アプリを開いて長押しを試したあと、この画面に戻ると履歴で確認できます。")
        SelectionContainer {
            Text(text, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
        }
    }
}

@Composable
private fun StatusCard(running: Boolean, a: SettingsActions) {
    val c = MaterialTheme.colorScheme
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(containerColor = if (running) c.primaryContainer else c.errorContainer),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (running) Icons.Default.CheckCircle else Icons.Default.Warning,
                contentDescription = null, modifier = Modifier.size(32.dp),
            )
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(if (running) "サービス稼働中" else "サービスが無効です", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (running) "左下のボタン、または対象アプリでの長押しで拡大できます"
                    else "ユーザー補助の設定で「押下拡大鏡」をオンにしてください",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        if (!running) {
            Row(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
                FilledTonalButton(onClick = a::openAccessibility) { Text("設定を開く") }
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = a::openAppInfo) { Text("アプリ情報") }
            }
        }
    }
}

// ================= 拡大 =================
@Composable
private fun MagnifyTab(s: MagnifierSettings, onChange: (MagnifierSettings) -> Unit) {
    val modeName = MODE_OPTIONS.first { it.first == s.mode }.second

    SectionCard("拡大方式", subtitle = "$modeName・${fmt1(s.scale)} 倍", icon = Icons.Default.Search, initiallyExpanded = true) {
        SegmentedChoice(MODE_OPTIONS, s.mode) { onChange(s.copy(mode = it)) }
        Hint(
            when (s.mode) {
                MagnifierMode.LENS -> "指の位置を拡大し、好きな位置にレンズとして表示します（おすすめ）。"
                MagnifierMode.WINDOW -> "OS標準の拡大窓です。窓の中心が拡大する点になります。窓の大きさは「設定 → ユーザー補助 → 拡大」で変更します。"
                MagnifierMode.FULLSCREEN -> "画面全体を拡大します。"
            }
        )
        FloatSlider("倍率", s.scale, 1f..8f, 0.5f, { "${fmt1(it)} 倍" }) { onChange(s.copy(scale = it)) }
    }
    PinchSettingsCard(s, onChange)

    SectionCard(
        "拡大する点",
        subtitle = "指から 左右 ${s.focusOffsetXDp}dp・上下 ${s.focusOffsetYDp}dp",
        icon = Icons.Default.Place,
    ) {
        Hint("指の位置からずらして拡大します。マイナスは左・上です。")
        IntSlider("左右", s.focusOffsetXDp, -100..100, format = dpFmt) { onChange(s.copy(focusOffsetXDp = it)) }
        IntSlider("上下", s.focusOffsetYDp, -150..150, format = dpFmt) { onChange(s.copy(focusOffsetYDp = it)) }
        TextButton(onClick = { onChange(s.copy(focusOffsetXDp = 0, focusOffsetYDp = 0)) }) { Text("リセット") }
    }

    val isLens = s.mode == MagnifierMode.LENS
    if (isLens) SectionCard(
        "レンズの位置と大きさ",
        subtitle = "${s.lensSizeDp}dp・基準：${if (s.lensAnchor == LensAnchor.FINGER) "指" else "拡大する点"}",
        icon = Icons.Default.Build,
    ) {
        SubLabel("レンズの基準")
        SegmentedChoice(
            listOf(LensAnchor.FINGER to "指", LensAnchor.FOCUS to "拡大する点"),
            s.lensAnchor,
        ) { onChange(s.copy(lensAnchor = it)) }
        Hint("「拡大する点」＋位置のずれ0で、拡大している場所にそのままレンズが出ます。")
        IntSlider("位置 左右", s.lensOffsetXDp, -300..300, step = 5, format = dpFmt) { onChange(s.copy(lensOffsetXDp = it)) }
        IntSlider("位置 上下", s.lensOffsetYDp, -500..500, step = 5, format = dpFmt) { onChange(s.copy(lensOffsetYDp = it)) }
        IntSlider("大きさ", s.lensSizeDp, 80..480, step = 10, format = dpFmt) { onChange(s.copy(lensSizeDp = it)) }
    }

    if (isLens) SectionCard(
        "レンズの見た目",
        subtitle = "${if (s.lensShape == LensShape.CIRCLE) "円形" else "角丸"}・枠 ${s.frameWidthDp}dp・${FRAME_COLOR_NAMES[s.frameColorIndex]}",
        icon = Icons.Default.Create,
    ) {
        SubLabel("形")
        SegmentedChoice(
            listOf(LensShape.CIRCLE to "円形", LensShape.ROUNDED to "角丸四角"),
            s.lensShape,
        ) { onChange(s.copy(lensShape = it)) }
        SubLabel("枠の色")
        ColorChoice(s.frameColorIndex) { onChange(s.copy(frameColorIndex = it)) }
        IntSlider("枠の太さ", s.frameWidthDp, 0..12, format = dpFmt) { onChange(s.copy(frameWidthDp = it)) }
        IntSlider("外側を暗く", s.dimPercent, 0..100, step = 5, format = pctFmt) { onChange(s.copy(dimPercent = it)) }
        SwitchRow("中心に十字線を表示", checked = s.crosshair) { onChange(s.copy(crosshair = it)) }
        SwitchRow("枠の位置補正", "通常はオン。枠の位置や大きさがずれる場合だけオフにします", s.frameCompensation) {
            onChange(s.copy(frameCompensation = it))
        }
    }
}

// ================= 操作 =================
@Composable
private fun TouchTab(s: MagnifierSettings, onChange: (MagnifierSettings) -> Unit, a: SettingsActions) {
    SectionCard(
        "長押し拡大",
        subtitle = if (s.longPressEnabled) "オン・${s.longPressMs}ms" else "オフ",
        icon = Icons.Default.Edit,
        initiallyExpanded = true,
    ) {
        SwitchRow("長押しで拡大", "選んだアプリが前面にあるときだけ有効です", s.longPressEnabled) {
            onChange(s.copy(longPressEnabled = it))
        }
        ListItem(
            headlineContent = { Text("対象アプリ") },
            supportingContent = { Text(targetSummary(s, a)) },
            trailingContent = { Icon(Icons.Default.KeyboardArrowRight, contentDescription = null) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            modifier = Modifier.clickable { a.openAppPicker() },
        )
        IntSlider("長押しと判定する時間", s.longPressMs, 250..1000, step = 10, format = { "$it ms" }) {
            onChange(s.copy(longPressMs = it))
        }
        SwitchRow(
            "キーボード表示中は無効",
            "文字入力を妨げないようにします",
            s.longPressSuppressWithIme,
        ) { onChange(s.copy(longPressSuppressWithIme = it)) }
    }

    SectionCard(
        "長押しエリア",
        subtitle = "左 ${s.areaLeftPct}〜右 ${s.areaRightPct}%・上 ${s.areaTopPct}〜下 ${s.areaBottomPct}%",
        icon = Icons.Default.Place,
    ) {
        Hint("エリア外のタッチはそのままアプリへ渡されます。")
        fun area(l: Int, t: Int, r: Int, b: Int) =
            onChange(s.copy(areaLeftPct = l, areaTopPct = t, areaRightPct = r, areaBottomPct = b))
        ChipRow(
            listOf(
                "全体" to { area(0, 0, 100, 100) },
                "端を除く" to { area(8, 5, 92, 95) },
                "中央" to { area(20, 20, 80, 80) },
                "左半分" to { area(0, 0, 50, 100) },
                "右半分" to { area(50, 0, 100, 100) },
            )
        )
        PercentRectSliders(s.areaLeftPct, s.areaTopPct, s.areaRightPct, s.areaBottomPct) { l, t, r, b ->
            area(l, t, r, b)
        }
        OutlinedButton(onClick = { a.preview(PreviewTarget.LONG_PRESS_AREA) }) { Text("エリアを表示して確認") }
    }

    SectionCard(
        "指の動かし方",
        subtitle = when (s.moveMode) {
            MoveMode.DIRECT -> "そのまま"
            MoveMode.RANGE -> "範囲指定（左 ${s.moveLeftPct}〜右 ${s.moveRightPct}%）"
            MoveMode.RELATIVE -> "移動量拡大（${fmt1(s.moveGain)} 倍）"
        },
        icon = Icons.Default.Build,
    ) {
        SegmentedChoice(
            listOf(MoveMode.DIRECT to "そのまま", MoveMode.RANGE to "範囲指定", MoveMode.RELATIVE to "移動量拡大"),
            s.moveMode,
        ) { onChange(s.copy(moveMode = it)) }
        when (s.moveMode) {
            MoveMode.DIRECT -> Hint("指の位置をそのまま拡大します。")
            MoveMode.RANGE -> {
                Hint("範囲の中で指を動かすと、画面全体に対応します。指が画面の端に重なりません。")
                fun mv(l: Int, t: Int, r: Int, b: Int) =
                    onChange(s.copy(moveLeftPct = l, moveTopPct = t, moveRightPct = r, moveBottomPct = b))
                ChipRow(
                    listOf(
                        "中央70%" to { mv(15, 15, 85, 85) },
                        "中央50%" to { mv(25, 25, 75, 75) },
                        "下半分" to { mv(10, 50, 90, 95) },
                    )
                )
                PercentRectSliders(s.moveLeftPct, s.moveTopPct, s.moveRightPct, s.moveBottomPct) { l, t, r, b ->
                    mv(l, t, r, b)
                }
                OutlinedButton(onClick = { a.preview(PreviewTarget.MOVE_RANGE) }) { Text("範囲を表示して確認") }
            }
            MoveMode.RELATIVE -> {
                Hint("指を置いた位置から、動かした量を倍にして拡大位置を動かします。")
                FloatSlider("移動量の倍率", s.moveGain, 1f..4f, 0.25f, { "${fmt2(it)} 倍" }) {
                    onChange(s.copy(moveGain = it))
                }
            }
        }
    }
}

// ================= ボタン =================
@Composable
private fun ButtonTab(s: MagnifierSettings, onChange: (MagnifierSettings) -> Unit) {
    SectionCard("動作", icon = Icons.Default.Edit, initiallyExpanded = true) {
        SwitchRow(
            "タップで長押し拡大を切り替え",
            "オフにすると、押した瞬間に拡大鏡が出ます",
            s.buttonTapToggle,
        ) { onChange(s.copy(buttonTapToggle = it)) }
        SwitchRow("キーボード表示中はボタンを隠す", checked = s.hideButtonWithIme) {
            onChange(s.copy(hideButtonWithIme = it))
        }
    }
    SectionCard(
        "見た目と位置",
        subtitle = "${s.buttonSizeDp}dp・不透明度 ${s.buttonOpacityPercent}%",
        icon = Icons.Default.Place,
    ) {
        IntSlider("大きさ", s.buttonSizeDp, 32..96, format = dpFmt) { onChange(s.copy(buttonSizeDp = it)) }
        IntSlider("不透明度", s.buttonOpacityPercent, 5..100, step = 5, format = pctFmt) {
            onChange(s.copy(buttonOpacityPercent = it))
        }
        IntSlider("左からの位置", s.buttonMarginStartDp, 0..200, format = dpFmt) {
            onChange(s.copy(buttonMarginStartDp = it))
        }
        IntSlider("下からの位置", s.buttonMarginBottomDp, 0..400, format = dpFmt) {
            onChange(s.copy(buttonMarginBottomDp = it))
        }
    }
}
