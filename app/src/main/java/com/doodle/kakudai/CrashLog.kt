package com.doodle.kakudai

import android.content.Context
import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 落ちた原因を保存し、設定画面で確認できるようにする */
object CrashLog {
    private const val PREFS = "kakudai_crash"
    private const val KEY = "last_error"
    private const val TAG = "Kakudai"

    fun install(context: Context) {
        val app = context.applicationContext
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        if (prev is Handler) return
        Thread.setDefaultUncaughtExceptionHandler(Handler(app, prev))
    }

    fun record(context: Context, where: String, e: Throwable) {
        Log.e(TAG, "error at $where", e)
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val text = "[$time] $where\n${e.stackTraceToString()}"
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, text.take(8000)).commit()   // 落ちる直前でも残るよう同期保存
    }

    fun read(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY).apply()
    }

    private class Handler(
        private val app: Context,
        private val prev: Thread.UncaughtExceptionHandler?,
    ) : Thread.UncaughtExceptionHandler {
        override fun uncaughtException(t: Thread, e: Throwable) {
            runCatching { record(app, "uncaught (${t.name})", e) }
            prev?.uncaughtException(t, e)
        }
    }
}
