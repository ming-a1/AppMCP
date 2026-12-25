package com.miao.appmcp

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.miao.appmcp.ui.AboutScreen
import com.miao.appmcp.ui.AppListScreen
import com.miao.appmcp.ui.AppListViewModel
import com.miao.appmcp.ui.AppTheme
import com.miao.appmcp.ui.LocalEnglish
import com.miao.appmcp.ui.LogScreen
import com.miao.appmcp.ui.McpScreen
import com.miao.appmcp.ui.OnboardingScreen
import com.miao.appmcp.ui.SettingsScreen
import com.miao.appmcp.ui.tr
import com.miao.appmcp.update.UpdateManager
import com.miao.appmcp.util.AppSettings
import com.miao.appmcp.util.LogStore
import com.miao.appmcp.util.Perms
import java.util.Locale

class MainActivity : ComponentActivity() {

    private val vm: AppListViewModel by viewModels()
    private var autoRequestedUsage = false
    private var requestedInstalledApps = false
    private var lastUsageGranted: Boolean? = null

    private val notifPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    /** 国产 ROM 的「获取应用列表」运行时权限申请结果 */
    private val installedAppsPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            vm.checkInstalledAppsPermission()
            if (granted) vm.refresh()
            LogStore.add(
                "权限", "「获取应用列表」权限申请",
                if (granted) "已授权" else "未授权，可在系统权限设置中手动开启",
                error = !granted,
            )
            autoRequestUsageIfNeeded()
        }

    override fun onResume() {
        super.onResume()
        UpdateManager.onResume(this)
        val granted = Perms.hasUsageStats(this)
        val wasGranted = lastUsageGranted
        lastUsageGranted = granted
        vm.checkUsagePermission()
        vm.checkInstalledAppsPermission()
        // 刚在系统设置里授权成功：自动重新扫描，大小立即变精确
        if (granted && wasGranted == false) {
            vm.refresh()
        }
        // 自动检查更新（每天最多一次，可在设置页开关）
        if (AppSettings.state.value.onboardingDone) {
            UpdateManager.autoCheckIfDue(this)
        }
        // 1) 先申请「获取应用列表」运行时权限（部分国产 ROM 有，标准 Android 会直接跳过）
        if (!Perms.hasInstalledAppsAccess(this) && !requestedInstalledApps) {
            requestedInstalledApps = true
            val launched = runCatching {
                installedAppsPermission.launch(Perms.PERM_GET_INSTALLED_APPS)
            }.isSuccess
            if (launched) return
        }
        // 2) 再处理「使用情况访问」（特殊权限没有系统弹窗，只能跳到授权页）
        autoRequestUsageIfNeeded()
    }

    private fun autoRequestUsageIfNeeded() {
        val granted = Perms.hasUsageStats(this)
        if (!granted && !autoRequestedUsage) {
            autoRequestedUsage = true
            openUsageAccessSettings()
        }
    }

    private fun openUsageAccessSettings() {
        val specific = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
            data = Uri.parse("package:$packageName")
        }
        runCatching { startActivity(specific) }.onFailure {
            runCatching { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        AppSettings.init(applicationContext)
        LogStore.init(applicationContext)
        // Android 13+ 需要通知权限才能显示前台服务通知
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent {
            val settings by AppSettings.state.collectAsState()
            val english = when (settings.language) {
                "en" -> true
                "zh" -> false
                else -> !Locale.getDefault().language.startsWith("zh")
            }
            CompositionLocalProvider(LocalEnglish provides english) {
                AppTheme(settings) {
                    if (!settings.onboardingDone) {
                        OnboardingScreen(onDone = { AppSettings.set { it.copy(onboardingDone = true) } })
                    } else {
                        AppRoot(vm)
                    }
                }
            }
        }
    }
}

@Composable
private fun AppRoot(vm: AppListViewModel) {
    var tab by remember { mutableIntStateOf(0) }

    Scaffold(
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = tab == 0,
                    onClick = { tab = 0 },
                    icon = { Icon(Icons.Default.Apps, null) },
                    label = { Text(tr("应用", "Apps")) },
                )
                NavigationBarItem(
                    selected = tab == 1,
                    onClick = { tab = 1 },
                    icon = { Icon(Icons.Default.Dns, null) },
                    label = { Text(tr("MCP 服务", "MCP")) },
                )
                NavigationBarItem(
                    selected = tab == 2,
                    onClick = { tab = 2 },
                    icon = { Icon(Icons.Default.History, null) },
                    label = { Text(tr("日志", "Logs")) },
                )
                NavigationBarItem(
                    selected = tab == 3,
                    onClick = { tab = 3 },
                    icon = { Icon(Icons.Default.Info, null) },
                    label = { Text(tr("关于", "About")) },
                )
                NavigationBarItem(
                    selected = tab == 4,
                    onClick = { tab = 4 },
                    icon = { Icon(Icons.Default.Settings, null) },
                    label = { Text(tr("设置", "Settings")) },
                )
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding)) {
            when (tab) {
                0 -> AppListScreen(vm)
                1 -> McpScreen(vm)
                2 -> LogScreen()
                3 -> AboutScreen()
                else -> SettingsScreen()
            }
        }
    }
}
