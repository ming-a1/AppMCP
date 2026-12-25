package com.miao.appmcp.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.miao.appmcp.data.AppInfo
import com.miao.appmcp.data.Format
import com.miao.appmcp.util.Perms
import com.miao.appmcp.util.PublicDownloads
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** 应用列表页（带图标、点击进入应用详情）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppListScreen(vm: AppListViewModel) {
    val context = LocalContext.current
    val en = LocalEnglish.current
    val apps by vm.filtered.collectAsState()
    val query by vm.query.collectAsState()
    val filter by vm.filter.collectAsState()
    val scanning by vm.scanning.collectAsState()
    val totalSize by vm.totalSize.collectAsState()
    val hasUsageAccess by vm.hasUsageAccess.collectAsState()
    val hasInstalledAppsPermission by vm.hasInstalledAppsPermission.collectAsState()
    var detail by remember { mutableStateOf<AppInfo?>(null) }

    val maxSize = apps.maxOfOrNull { it.totalSizeBytes } ?: 1L

    Column(Modifier.fillMaxSize()) {
        // 搜索框
        OutlinedTextField(
            value = query,
            onValueChange = { vm.query.value = it },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            placeholder = { Text(tr("搜索应用名或包名", "Search apps or package")) },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
        )

        // 「获取应用列表」权限提示
        if (!hasInstalledAppsPermission) {
            Card(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
            ) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            tr("需要「获取应用列表」权限才能读取全部应用", "\"Installed apps\" permission is required to list all apps"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        Text(
                            tr("开启后返回会自动刷新列表", "Return after enabling to refresh automatically"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                    TextButton(onClick = { Perms.openInstalledAppsSettings(context) }) {
                        Text(tr("去开启", "Enable"))
                    }
                }
            }
        }

        // 「使用情况访问」权限提示
        if (!hasUsageAccess) {
            Card(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
            ) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            tr("开启「使用情况访问」可精确统计数据+缓存", "Enable Usage Access for exact data + cache size"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                        Text(
                            tr("未开启时只能统计 APK 本身体积", "Without it only the APK size can be counted"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    }
                    TextButton(onClick = {
                        runCatching { context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
                    }) { Text(tr("去开启", "Enable")) }
                }
            }
        }

        // 过滤 chips + 刷新
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppFilter.entries.forEach { f ->
                    FilterChip(
                        selected = filter == f,
                        onClick = { vm.filter.value = f },
                        label = {
                            Text(
                                when (f) {
                                    AppFilter.ALL -> tr("全部", "All")
                                    AppFilter.USER -> tr("用户", "User")
                                    AppFilter.SYSTEM -> tr("系统", "System")
                                },
                            )
                        },
                    )
                }
            }
            IconButton(onClick = { vm.checkUsagePermission(); vm.refresh() }) {
                if (scanning) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Default.Refresh, tr("刷新", "Refresh"))
                }
            }
        }

        // 汇总卡片
        Card(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        ) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Android, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        if (en) "${apps.size} apps · ${Format.bytes(totalSize)} total"
                        else "${apps.size} 个应用 · 共 ${Format.bytes(totalSize)}",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        tr(
                            "大小 = APK + 数据 + 缓存（开启「使用情况访问」后精确统计）",
                            "Size = APK + data + cache (exact with Usage Access)",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        }

        // 列表
        LazyColumn(Modifier.fillMaxSize()) {
            items(apps, key = { it.packageName }) { app ->
                AppRow(app, maxSize) { detail = app }
            }
        }
    }

    detail?.let { app ->
        AppDetailDialog(app, vm, onDismiss = { detail = null })
    }
}

@Composable
private fun AppRow(app: AppInfo, maxSize: Long, onClick: () -> Unit) {
    Surface(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIcon(app.packageName, 42.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        app.appName,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (app.isSystemApp) {
                        Spacer(Modifier.width(6.dp))
                        Box(
                            Modifier
                                .background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(4.dp))
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        ) {
                            Text(
                                tr("系统", "System"),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        Format.bytes(app.totalSizeBytes),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        app.packageName,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "v${app.versionName}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { if (maxSize > 0) (app.totalSizeBytes.toFloat() / maxSize) else 0f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp),
                )
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(104.dp),
        )
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f),
        )
    }
}

/** 应用详情（全屏对话框）：信息 / 权限（敏感标注）/ 签名 / 操作。 */
@Composable
private fun AppDetailDialog(app: AppInfo, vm: AppListViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val en = LocalEnglish.current
    val scope = rememberCoroutineScope()
    var permissions by remember { mutableStateOf<List<Pair<String, Boolean>>?>(null) }
    var signature by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var exporting by remember { mutableStateOf(false) }
    var permsExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(app.packageName) {
        permissions = vm.loadPermissions(app.packageName)
        signature = vm.loadSignature(app.packageName)
    }

    fun openSettings() {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${app.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    fun uninstall() {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_DELETE, Uri.parse("package:${app.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.onFailure {
            message = tri(en, "无法调起卸载：${it.message}", "Cannot launch uninstall: ${it.message}")
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().navigationBarsPadding()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onDismiss) { Icon(Icons.Default.ArrowBack, tr("返回", "Back")) }
                    Text(
                        tr("应用详情", "App details"),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // 头部
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(app.packageName, 64.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(app.appName, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text(
                                app.packageName,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                "v${app.versionName} (${app.versionCode})",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    // 基本信息
                    Card(Modifier.fillMaxWidth()) {
                        Column(
                            Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            DetailRow(
                                tr("完整大小", "Total size"),
                                "${Format.bytes(app.totalSizeBytes)}  (APK ${Format.bytes(app.apkSizeBytes)} / " +
                                    "${tr("数据", "data")} ${Format.bytes(app.dataSizeBytes)} / " +
                                    "${tr("缓存", "cache")} ${Format.bytes(app.cacheSizeBytes)})",
                            )
                            DetailRow(
                                tr("类型", "Type"),
                                if (app.isSystemApp) tr("系统应用", "System app") else tr("用户应用", "User app"),
                            )
                            DetailRow(tr("安装时间", "Installed"), Format.dateTime(app.firstInstallTime))
                            DetailRow(tr("更新时间", "Updated"), Format.dateTime(app.lastUpdateTime))
                            DetailRow("Target / Min SDK", "${app.targetSdk} / ${app.minSdk}")
                            DetailRow(tr("分类", "Category"), app.category)
                            DetailRow(tr("APK 路径", "APK path"), app.apkPath)
                            DetailRow("SHA-256", signature ?: tr("读取中…", "Loading…"))
                        }
                    }

                    // 权限
                    Card(Modifier.fillMaxWidth()) {
                        Column(
                            Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                (if (en) "Permissions" else "申请的权限") + " (${permissions?.size ?: 0})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            val perms = permissions
                            if (perms == null) {
                                Text(
                                    tr("读取中…", "Loading…"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else if (perms.isEmpty()) {
                                Text(
                                    tr("未申请权限", "No permissions requested"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else {
                                val sorted = perms.sortedByDescending { it.second }
                                Text(
                                    if (en) "Total ${perms.size} · sensitive ${perms.count { it.second }}"
                                    else "共 ${perms.size} 项 · 敏感 ${perms.count { it.second }} 项",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                val shown = if (permsExpanded) sorted else sorted.take(6)
                                shown.forEach { (name, dangerous) ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (dangerous) {
                                            Text(
                                                tr("敏感", "Sensitive"),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.error,
                                                modifier = Modifier
                                                    .background(
                                                        MaterialTheme.colorScheme.errorContainer,
                                                        RoundedCornerShape(4.dp),
                                                    )
                                                    .padding(horizontal = 4.dp, vertical = 1.dp),
                                            )
                                            Spacer(Modifier.width(6.dp))
                                        }
                                        Text(
                                            name,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontFamily = FontFamily.Monospace,
                                        )
                                    }
                                }
                                if (sorted.size > 6) {
                                    TextButton(
                                        onClick = { permsExpanded = !permsExpanded },
                                        modifier = Modifier.align(Alignment.CenterHorizontally),
                                    ) {
                                        Text(
                                            if (permsExpanded) tr("收起 ▲", "Collapse ▲")
                                            else if (en) "Show all ${sorted.size} permissions ▼"
                                            else "展开全部 ${sorted.size} 项 ▼",
                                        )
                                    }
                                }
                            }
                        }
                    }

                    message?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }

                    // 操作按钮
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = { openSettings() },
                            modifier = Modifier.weight(1f),
                        ) { Text(tr("系统设置", "Settings")) }
                        OutlinedButton(
                            onClick = {
                                if (!exporting) {
                                    exporting = true
                                    message = null
                                    scope.launch {
                                        val result = withContext(Dispatchers.IO) {
                                            runCatching {
                                                val src = File(app.apkPath)
                                                if (!src.exists()) error(if (en) "APK not found" else "APK 文件不存在")
                                                val safeName = "${app.appName}-${app.versionName}.apk"
                                                    .replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_")
                                                src.inputStream().use { input ->
                                                    PublicDownloads.write(
                                                        context, safeName, PublicDownloads.MIME_APK, input,
                                                    )
                                                }
                                                "Download/$safeName"
                                            }
                                        }
                                        exporting = false
                                        result.onSuccess {
                                            message = if (en) "Exported to $it" else "已导出到 $it"
                                        }.onFailure {
                                            message = if (en) "Export failed: ${it.message}" else "导出失败：${it.message}"
                                        }
                                    }
                                }
                            },
                            enabled = !exporting,
                            modifier = Modifier.weight(1f),
                        ) { Text(if (exporting) tr("导出中…", "Exporting…") else tr("导出 APK", "Export APK")) }
                        OutlinedButton(
                            onClick = { uninstall() },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error,
                            ),
                        ) { Text(tr("卸载", "Uninstall")) }
                    }

                    Text(
                        tr(
                            "提示：「清理缓存」请点「系统设置」进入应用信息页操作（Android 不允许普通应用清理其它应用缓存）。",
                            "Tip: use \"Settings\" to clear cache in App info — Android does not allow apps to clear other apps' caches.",
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
