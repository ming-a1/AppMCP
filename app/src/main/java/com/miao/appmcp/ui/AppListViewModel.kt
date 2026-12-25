package com.miao.appmcp.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.miao.appmcp.data.AppInfo
import com.miao.appmcp.data.AppRepository
import com.miao.appmcp.mcp.McpTools
import com.miao.appmcp.util.LogStore
import com.miao.appmcp.util.Perms
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class AppFilter(val label: String) {
    ALL("全部"), USER("用户"), SYSTEM("系统"),
}

class AppListViewModel(app: Application) : AndroidViewModel(app) {

    private val repository = AppRepository(app)

    private val allApps = MutableStateFlow<List<AppInfo>>(emptyList())
    val scanning = MutableStateFlow(true)
    val query = MutableStateFlow("")
    val filter = MutableStateFlow(AppFilter.USER)
    val totalSize = MutableStateFlow(0L)
    val hasUsageAccess = MutableStateFlow(false)
    val hasInstalledAppsPermission = MutableStateFlow(true)

    val filtered: StateFlow<List<AppInfo>> =
        combine(allApps, query, filter) { apps, q, f ->
            val base = when (f) {
                AppFilter.USER -> apps.filterNot { it.isSystemApp }
                AppFilter.SYSTEM -> apps.filter { it.isSystemApp }
                AppFilter.ALL -> apps
            }
            if (q.isBlank()) base
            else base.filter {
                it.appName.contains(q, true) || it.packageName.contains(q, true)
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        checkUsagePermission()
        checkInstalledAppsPermission()
        refresh()
    }

    /** 检查「使用情况访问」权限（返回 App 或从系统设置返回时调用）。 */
    fun checkUsagePermission() {
        hasUsageAccess.value = Perms.hasUsageStats(getApplication())
    }

    /** 检查国产 ROM 的「获取应用列表」权限（标准 Android 下恒为 true）。 */
    fun checkInstalledAppsPermission() {
        hasInstalledAppsPermission.value = Perms.hasInstalledAppsAccess(getApplication())
    }

    /** 应用详情：权限列表（含是否敏感）与签名 SHA-256。 */
    suspend fun loadPermissions(packageName: String): List<Pair<String, Boolean>> =
        withContext(Dispatchers.IO) { repository.permissionsOf(packageName) }

    suspend fun loadSignature(packageName: String): String =
        withContext(Dispatchers.IO) { repository.signatureSha256(packageName) }

    /** 全量扫描并同步到 MCP 工具缓存（服务独立启动时也会就地补扫）。 */
    fun refresh() {
        scanning.value = true
        repository.scanAsync { apps ->
            allApps.value = apps
            totalSize.value = apps.filterNot { it.isSystemApp }.sumOf { it.totalSizeBytes }
            McpTools.updateCache(apps)
            scanning.value = false
            val userCount = apps.count { !it.isSystemApp }
            LogStore.add("扫描", "应用列表已刷新", "共 ${apps.size} 个应用（用户 $userCount / 系统 ${apps.size - userCount}）")
        }
    }
}
