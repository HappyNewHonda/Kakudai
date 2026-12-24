package com.doodle.kakudai

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.WindowInsets
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class AppPickerActivity : Activity() {

    private val selected = mutableSetOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        selected += SettingsStore.load(this).targetPackages

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }

        val installed = launcherPackages()
        val recent = RecentApps.get(this).filter { it in installed && it != packageName }

        root.addView(header("最近前面に表示されたアプリ"))
        if (recent.isEmpty()) {
            root.addView(TextView(this).apply {
                text = "（記録なし。サービス有効中に対象アプリを一度開いてから、この画面を開き直してください）"
            })
        } else {
            recent.forEach { root.addView(row(it)) }
        }

        root.addView(header("すべてのアプリ"))
        installed.filter { it !in recent && it != packageName }
            .sortedBy { label(it).lowercase() }
            .forEach { root.addView(row(it)) }

        val scroll = ScrollView(this).apply { addView(root) }
        scroll.setOnApplyWindowInsetsListener { v, insets ->
            val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            v.setPadding(i.left, i.top, i.right, i.bottom)
            insets
        }
        setContentView(scroll)
    }

    private fun launcherPackages(): Set<String> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return packageManager.queryIntentActivities(intent, 0)
            .map { it.activityInfo.packageName }
            .toSet()
    }

    private fun label(pkg: String): String = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    private fun header(text: String) = TextView(this).apply {
        this.text = text
        textSize = 16f
        setPadding(0, dp(20), 0, dp(8))
    }

    private fun row(pkg: String) = CheckBox(this).apply {
        text = label(pkg)
        isChecked = pkg in selected
        compoundDrawablePadding = dp(12)
        runCatching {
            val icon = packageManager.getApplicationIcon(pkg)
            icon.setBounds(0, 0, dp(32), dp(32))
            setCompoundDrawablesRelative(icon, null, null, null)
        }
        setPadding(dp(8), dp(6), 0, dp(6))
        setOnCheckedChangeListener { _, checked ->
            if (checked) selected += pkg else selected -= pkg
            SettingsStore.save(
                this@AppPickerActivity,
                SettingsStore.load(this@AppPickerActivity).copy(targetPackages = selected.toSet()),
            )
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
