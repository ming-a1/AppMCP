package com.miao.appmcp.util

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class SettingsState(
    val themeMode: String = "system",   // system / light / dark
    val dynamicColor: Boolean = true,   // Material You 动态取色（Android 12+）
    val language: String = "system",    // system / zh / en
    val autoCheckUpdate: Boolean = true,
    val autoDownloadUpdate: Boolean = false,
    /** Cloudflare 命名隧道 token（固定域名隧道，如 mcp.zxc123.asia）；空 = 未配置 */
    val fixedTunnelToken: String = "",
)

/** 应用设置：SharedPreferences + StateFlow，供界面观察。 */
object AppSettings {
    private const val PREFS = "app_settings"
    private val _state = MutableStateFlow(SettingsState())
    val state: StateFlow<SettingsState> = _state

    @Volatile
    private var appContext: Context? = null

    fun init(context: Context) {
        if (appContext != null) return
        val ctx = context.applicationContext
        appContext = ctx
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        _state.value = SettingsState(
            themeMode = p.getString("theme_mode", "system") ?: "system",
            dynamicColor = p.getBoolean("dynamic_color", true),
            language = p.getString("language", "system") ?: "system",
            autoCheckUpdate = p.getBoolean("auto_check_update", true),
            autoDownloadUpdate = p.getBoolean("auto_download_update", false),
            fixedTunnelToken = p.getString("fixed_tunnel_token", "") ?: "",
        )
    }

    fun set(transform: (SettingsState) -> SettingsState) {
        val newState = transform(_state.value)
        _state.value = newState
        val ctx = appContext ?: return
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().apply {
            putString("theme_mode", newState.themeMode)
            putBoolean("dynamic_color", newState.dynamicColor)
            putString("language", newState.language)
            putBoolean("auto_check_update", newState.autoCheckUpdate)
            putBoolean("auto_download_update", newState.autoDownloadUpdate)
            putString("fixed_tunnel_token", newState.fixedTunnelToken)
        }.apply()
    }

    fun lastAutoCheck(context: Context): Long =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getLong("last_auto_check", 0L)

    fun markAutoChecked(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putLong("last_auto_check", System.currentTimeMillis()).apply()
    }
}
