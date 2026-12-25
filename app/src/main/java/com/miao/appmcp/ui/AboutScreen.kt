package com.miao.appmcp.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.miao.appmcp.R
import com.miao.appmcp.data.Format
import com.miao.appmcp.update.UpdateManager
import com.miao.appmcp.util.AppSettings

/**
 * 关于与设置（合并页）：
 *  - 应用信息 / 应用内更新（检查 · 下载到公共下载文件夹 · 进度 · 安装）
 *  - 外观（深色模式 / Material You 动态取色）、语言（跟随系统/简体中文/English）
 *  - 更新设置（自动检查 / 静默下载）、引导（重新查看）、功能说明、GitHub 仓库
 */
@Composable
fun AboutScreen() {
    val context = LocalContext.current
    val en = LocalEnglish.current
    val settings by AppSettings.state.collectAsState()
    val state by UpdateManager.state.collectAsState()
    val versionName = remember { UpdateManager.currentVersion(context) }
    val versionCode = remember { UpdateManager.currentVersionCode(context) }
    val sdkAtLeast12 = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    // 首次进入自动检查一次（已有结果/正在检查时不重复）
    LaunchedEffect(Unit) {
        if (state.latestVersion == null && !state.checking) {
            UpdateManager.checkForUpdate(context)
        }
    }

    // Android 8/9 写公共下载目录需要存储权限
    val writeStoragePermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) UpdateManager.downloadUpdate(context)
        else Toast.makeText(
            context,
            tri(en, "需要存储权限才能保存到公共下载文件夹", "Storage permission is needed to download to public Downloads"),
            Toast.LENGTH_SHORT,
        ).show()
    }

    fun startDownload() {
        val needLegacyPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        if (needLegacyPermission) {
            writeStoragePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            UpdateManager.downloadUpdate(context)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            tr("关于与设置", "About & settings"),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
        )

        // ---------------- 应用信息
        Card(Modifier.fillMaxWidth()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Image(
                    painter = painterResource(R.drawable.about_icon),
                    contentDescription = "AppMCP icon",
                    modifier = Modifier
                        .size(84.dp)
                        .clip(RoundedCornerShape(22.dp)),
                )
                Text(
                    "AppMCP",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    if (en) "Version $versionName (versionCode $versionCode)"
                    else "版本 $versionName (versionCode $versionCode)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    tr("Android 应用清单 + 内置 MCP 服务器", "Android app inventory + built-in MCP server"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }

        // ---------------- 应用更新
        Card(Modifier.fillMaxWidth()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // 头部：图标 + 标题 + 当前版本
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(36.dp)
                            .background(
                                MaterialTheme.colorScheme.primaryContainer,
                                RoundedCornerShape(10.dp),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Default.SystemUpdate,
                            null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(
                        tr("应用更新", "App updates"),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        if (en) "Current v$versionName" else "当前 v$versionName",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                // 状态区
                when {
                    state.checking -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(tr("正在检查更新…", "Checking for updates…"), style = MaterialTheme.typography.bodySmall)
                    }
                    state.error != null -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.ErrorOutline,
                            null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            state.error ?: "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    state.updateAvailable -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            if (en) "New version v${state.latestVersion} available"
                            else "发现新版本 v${state.latestVersion}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        if (state.latestNotes.isNotBlank()) {
                            Text(
                                state.latestNotes,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 6,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    state.latestVersion != null -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.CheckCircle,
                            null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(tr("已是最新版本", "Up to date"), style = MaterialTheme.typography.bodyMedium)
                    }
                }

                // 下载进度区
                if (state.downloading) {
                    val fraction = if (state.totalBytes > 0) {
                        (state.downloadedBytes.toFloat() / state.totalBytes).coerceIn(0f, 1f)
                    } else 0f
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (en) "Downloading ${(fraction * 100).toInt()}%"
                            else "下载中 ${(fraction * 100).toInt()}%",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            "${Format.bytes(state.downloadedBytes)} / ${Format.bytes(state.totalBytes)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        if (en) "Saving to public Downloads · Download/${state.fileName}"
                        else "保存到公共下载文件夹 · Download/${state.fileName}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (state.readyToInstall && !state.downloading) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.CheckCircle,
                            null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (en) "Downloaded to Download/${state.fileName}"
                            else "下载完成，已保存到 Download/${state.fileName}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }

                state.message?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                // 操作按钮行：等宽排布
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { UpdateManager.checkForUpdate(context) },
                        enabled = !state.checking && !state.downloading,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(if (state.checking) tr("检查中…", "Checking…") else tr("检查更新", "Check"))
                    }
                    if (state.updateAvailable) {
                        when {
                            state.downloading -> Button(
                                onClick = { },
                                enabled = false,
                                modifier = Modifier.weight(1f),
                            ) { Text(tr("下载中…", "Downloading…")) }
                            state.readyToInstall -> Button(
                                onClick = { UpdateManager.installUpdate(context) },
                                modifier = Modifier.weight(1f),
                            ) { Text(tr("安装更新", "Install")) }
                            else -> Button(
                                onClick = { startDownload() },
                                modifier = Modifier.weight(1f),
                            ) { Text(tr("下载更新", "Download")) }
                        }
                    }
                }

                Text(
                    tr(
                        "更新包会下载到公共「下载」文件夹（Download/），下载完成后自动调起安装。",
                        "Updates are saved to the public Downloads folder (Download/) and the installer opens automatically.",
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                // 自动更新设置
                HorizontalDivider()
                SwitchRow(
                    title = tr("自动检查更新", "Auto check for updates"),
                    desc = tr("每次打开应用时检查（每天最多一次）", "Check on app launch (at most once a day)"),
                    checked = settings.autoCheckUpdate,
                    enabled = true,
                ) { checked -> AppSettings.set { it.copy(autoCheckUpdate = checked) } }
                SwitchRow(
                    title = tr("静默下载更新", "Auto download updates"),
                    desc = tr(
                        "发现新版本后自动下载到公共下载文件夹（需已允许安装未知应用）",
                        "Download new versions automatically to public Downloads (needs install permission)",
                    ),
                    checked = settings.autoDownloadUpdate,
                    enabled = true,
                ) { checked -> AppSettings.set { it.copy(autoDownloadUpdate = checked) } }
            }
        }

        // ---------------- 外观
        Card(Modifier.fillMaxWidth()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SectionText(tr("外观", "Appearance"))
                Text(tr("主题模式", "Theme mode"), style = MaterialTheme.typography.bodyMedium)
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ThemeChip("system", tr("跟随系统", "Follow system"), settings.themeMode)
                    ThemeChip("light", tr("浅色", "Light"), settings.themeMode)
                    ThemeChip("dark", tr("深色", "Dark"), settings.themeMode)
                }
                SwitchRow(
                    title = tr("动态取色（Material You）", "Dynamic color (Material You)"),
                    desc = if (sdkAtLeast12) tr("跟随壁纸取色（Android 12+）", "Colors from wallpaper (Android 12+)")
                    else tr("需要 Android 12 及以上", "Requires Android 12+"),
                    checked = settings.dynamicColor && sdkAtLeast12,
                    enabled = sdkAtLeast12,
                ) { checked -> AppSettings.set { it.copy(dynamicColor = checked) } }
            }
        }

        // ---------------- 语言
        Card(Modifier.fillMaxWidth()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SectionText(tr("语言", "Language"))
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LanguageChip("system", tr("跟随系统", "System"), settings.language)
                    LanguageChip("zh", "简体中文", settings.language)
                    LanguageChip("en", "English", settings.language)
                }
            }
        }

        // ---------------- 引导
        Card(Modifier.fillMaxWidth()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SectionText(tr("引导", "Onboarding"))
                OutlinedButton(
                    onClick = { AppSettings.set { it.copy(onboardingDone = false) } },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(tr("重新查看首次启动引导", "Show onboarding again")) }
            }
        }

        // ---------------- 功能说明
        Card(Modifier.fillMaxWidth()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FeatureRow(
                    tr("应用列表", "App list"),
                    tr("查看设备上的应用、版本与完整大小，支持搜索 / 过滤 / 排序，点开可看详情", "View installed apps, versions and full size; search / filter / sort; tap for details"),
                )
                FeatureRow(
                    tr("MCP 服务器", "MCP server"),
                    tr("Streamable HTTP + SSE 双传输，可选令牌鉴权，局域网供 AI 客户端调用", "Streamable HTTP + SSE dual transport, optional token auth, LAN access for AI clients"),
                )
                FeatureRow(
                    tr("操作日志", "Logs"),
                    tr("记录 MCP 调用 / 连接 / 服务状态 / 扫描，支持筛选、搜索与导出", "MCP calls / connections / service / scans; filter, search and export"),
                )
                FeatureRow(
                    tr("应用内更新", "In-app update"),
                    tr("检查 GitHub Release 最新版本，下载到公共下载文件夹（带进度）并安装", "Check the latest GitHub Release, download to public Downloads (with progress) and install"),
                )
            }
        }

        // ---------------- 仓库链接
        Card(Modifier.fillMaxWidth()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable {
                        runCatching {
                            context.startActivity(
                                Intent(
                                    Intent.ACTION_VIEW,
                                    Uri.parse("https://github.com/ming-a1/AppMCP"),
                                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    }
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.OpenInNew, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        tr("GitHub 仓库", "GitHub repository"),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        "github.com/ming-a1/AppMCP",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        Text(
            "AppMCP · Kotlin + Jetpack Compose + Ktor",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
    }
}

@Composable
private fun SectionText(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun FeatureRow(title: String, desc: String) {
    Column {
        Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        Text(
            desc,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ThemeChip(value: String, label: String, current: String) {
    FilterChip(
        selected = current == value,
        onClick = { AppSettings.set { it.copy(themeMode = value) } },
        label = { Text(label) },
    )
}

@Composable
private fun LanguageChip(value: String, label: String, current: String) {
    FilterChip(
        selected = current == value,
        onClick = { AppSettings.set { it.copy(language = value) } },
        label = { Text(label) },
    )
}

@Composable
private fun SwitchRow(
    title: String,
    desc: String,
    checked: Boolean,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(
                desc,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onToggle, enabled = enabled)
    }
}
