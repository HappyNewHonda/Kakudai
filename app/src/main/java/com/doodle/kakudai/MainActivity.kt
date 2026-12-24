package com.doodle.kakudai

import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

class MainActivity : ComponentActivity(), SettingsActions {

    private var settings by mutableStateOf(MagnifierSettings())
    private var running by mutableStateOf(false)
    private var error by mutableStateOf<String?>(null)

    // サービス側（ボタンのタップ）での変更も画面に反映する
    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key != SettingsStore.KEY_PREVIEW && key != SettingsStore.KEY_PREVIEW_TARGET) {
            settings = SettingsStore.load(this)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        enableEdgeToEdge()
        settings = SettingsStore.load(this)
        setContent {
            KakudaiTheme {
                SettingsApp(
                    s = settings,
                    running = running,
                    error = error,
                    onChange = { n -> settings = n; SettingsStore.save(this, n) },
                    actions = this,
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        SettingsStore.prefs(this).registerOnSharedPreferenceChangeListener(prefsListener)
        settings = SettingsStore.load(this)
        running = MagnifierService.isRunning
        error = CrashLog.read(this)
    }

    override fun onPause() {
        SettingsStore.prefs(this).unregisterOnSharedPreferenceChangeListener(prefsListener)
        super.onPause()
    }

    override fun openAccessibility() {
        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    override fun openAppInfo() {
        startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
        )
    }

    override fun openAppPicker() {
        startActivity(Intent(this, AppPickerActivity::class.java))
    }

    override fun preview(target: PreviewTarget) = SettingsStore.requestPreview(this, target)

    override fun clearError() {
        CrashLog.clear(this)
        error = null
    }

    override fun appLabel(pkg: String): String = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)
}
