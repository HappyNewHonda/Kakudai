package com.doodle.kakudai

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.runtime.Composable

@Composable
fun PinchSettingsCard(s: MagnifierSettings, onSave: (MagnifierSettings) -> Unit) {
    SectionCard(
        "ピンチで倍率変更",
        subtitle = when {
            !s.pinchEnabled -> "オフ"
            s.pinchRemember -> "オン・変えた倍率を次回も使う"
            else -> "オン・次回は元の倍率に戻す"
        },
        icon = Icons.Default.Add,
    ) {
        Hint("拡大中にもう1本の指で画面に触れ、指を広げる／狭めると倍率が変わります（1〜8倍）。ピンチ中は拡大位置が固定されます。")
        Hint("拡大方式が「窓」のときは使えません。")
        SwitchRow("ピンチで倍率を変える", checked = s.pinchEnabled) {
            onSave(s.copy(pinchEnabled = it))
        }
        SwitchRow("変えた倍率を次回も使う", checked = s.pinchRemember, enabled = s.pinchEnabled) {
            onSave(s.copy(pinchRemember = it))
        }
    }
}
