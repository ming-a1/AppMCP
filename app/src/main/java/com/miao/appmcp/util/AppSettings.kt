package com.miao.appmcp.util

import android.content.Context

/** 内部偏好存储：仅保留自动检查更新的时间戳（界面不再提供设置项）。 */
object AppSettings {
    private const val PREFS = "app_settings"

    fun lastAutoCheck(context: Context): Long =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getLong("last_auto_check", 0L)

    fun markAutoChecked(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putLong("last_auto_check", System.currentTimeMillis()).apply()
    }
}
