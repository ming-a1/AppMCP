package com.miao.appmcp.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.NotificationManagerCompat
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.miao.appmcp.R
import com.miao.appmcp.service.McpService
import com.miao.appmcp.service.ServerBus

/** MCP 服务控制页（二维码接入 + 8 个工具说明 + 双语）。 */
@Composable
fun McpScreen(vm: AppListViewModel) {
    val context = LocalContext.current
    val en = LocalEnglish.current
    val state by ServerBus.state.collectAsState()
    var port by remember { mutableStateOf(if (state.running) state.port.toString() else McpService.DEFAULT_PORT.toString()) }
    var token by remember { mutableStateOf(if (state.running) state.token else "") }
    var showQr by remember { mutableStateOf(false) }
    var pendingStart by remember { mutableStateOf(false) }

    val notifPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { _ ->
        if (pendingStart) {
            pendingStart = false
            McpService.start(context, port.toIntOrNull() ?: McpService.DEFAULT_PORT, token)
            vm.refresh()
        }
    }
    val notificationsEnabled = NotificationManagerCompat.from(context).areNotificationsEnabled()

    // 电池优化白名单状态（从系统设置返回时刷新）
    val lifecycleOwner = LocalLifecycleOwner.current
    var batteryOptIgnored by remember { mutableStateOf(true) }
    DisposableEffect(lifecycleOwner) {
        fun refreshBatteryOpt() {
            val pm = context.getSystemService(PowerManager::class.java)
            batteryOptIgnored = pm?.isIgnoringBatteryOptimizations(context.packageName) == true
        }
        refreshBatteryOpt()
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshBatteryOpt()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val ip = state.lanIp
    val base = if (ip != null) "http://$ip:${state.port}" else null
    val hostPlaceholder = if (en) "http://PHONE_IP:8765" else "http://手机IP:8765"
    // 服务器运行中时以服务端实际令牌为准（App 重启后输入框为空，但旧令牌仍生效）
    val effectiveToken = if (state.running) state.token else token
    val tokenSuffix = if (effectiveToken.isNotBlank()) "?token=$effectiveToken" else ""

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // ---- 状态卡片
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = if (state.running) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceVariant,
            ),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(10.dp)
                            .background(
                                if (state.running) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outline,
                                CircleShape,
                            ),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (state.running) tr("MCP 服务器运行中", "MCP server running")
                        else tr("服务器未启动", "Server not started"),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                if (state.running) {
                    Text(
                        if (en) "LAN IP: ${ip ?: "not connected to Wi-Fi (adb reverse works)"}"
                        else "局域网 IP：${ip ?: "未连接 Wi-Fi（可用 adb 反向端口）"}",
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        if (en) "Port: ${state.port}" else "端口：${state.port}",
                        fontFamily = FontFamily.Monospace,
                        textAlign = TextAlign.Center,
                    )
                    if (effectiveToken.isNotBlank()) {
                        Text(
                            if (en) "Token: $effectiveToken" else "鉴权令牌：$effectiveToken",
                            fontFamily = FontFamily.Monospace,
                            textAlign = TextAlign.Center,
                        )
                    }
                    OutlinedButton(
                        shape = SquareCornerShape,
                        onClick = { showQr = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(painterResource(R.drawable.ic_qr_code), null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(tr("显示接入二维码", "Show connection QR"))
                    }
                } else {
                    Text(
                        tr(
                            "启动后，同一 Wi-Fi 下的 AI 客户端即可连接本机。",
                            "Start the server, then AI clients on the same Wi-Fi can connect.",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }

        // ---- 启动控制
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!state.running) {
                OutlinedTextField(
                    value = port,
                    onValueChange = { port = it.filter { c -> c.isDigit() }.take(5) },
                    label = { Text(tr("端口", "Port")) },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                )
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it.trim() },
                    label = { Text(tr("令牌(可选)", "Token (optional)")) },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                shape = SquareCornerShape,
                onClick = {
                    val needsNotif = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                    if (needsNotif) {
                        pendingStart = true
                        notifPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        McpService.start(context, port.toIntOrNull() ?: McpService.DEFAULT_PORT, token)
                        vm.refresh()
                    }
                },
                enabled = !state.running,
                modifier = Modifier.weight(1f),
            ) { Text(tr("启动服务器", "Start server")) }
            OutlinedButton(
                shape = SquareCornerShape,
                onClick = { McpService.stop(context) },
                enabled = state.running,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.error,
                ),
            ) { Text(tr("停止", "Stop")) }
        }

        // 通知权限未开提示
        if (!notificationsEnabled) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
            ) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            tr("通知权限未开启，状态栏不会显示服务器横幅", "Notifications are disabled — the status bar banner will not show"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                    TextButton(shape = SquareCornerShape, onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    }) { Text(tr("去开启", "Enable")) }
                }
            }
        }

        // 息屏保活引导：未加入电池优化白名单时显示
        if (state.running && !batteryOptIgnored) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
            ) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            tr(
                                "息屏后 MCP 可能被系统断网/清理：请允许 AppMCP 后台运行",
                                "MCP may stop when the screen is off — allow AppMCP to run in background",
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        Text(
                            tr(
                                "MIUI / HyperOS 还需：省电策略「无限制」+ 允许自启动",
                                "On MIUI/HyperOS also set battery saver to No restrictions and allow auto-start",
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                    TextButton(shape = SquareCornerShape, onClick = {
                        val ok = runCatching {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                    Uri.parse("package:${context.packageName}"),
                                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }.isSuccess
                        if (!ok) {
                            runCatching {
                                context.startActivity(
                                    Intent(
                                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        Uri.parse("package:${context.packageName}"),
                                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                        }
                    }) { Text(tr("去设置", "Settings")) }
                }
            }
        }

        // ---- 连接地址
        if (state.running) {
            val localBase = "http://127.0.0.1:${state.port}"
            val sseBase = base ?: localBase
            UrlCard(tr("本机地址", "Local address"), "$localBase/mcp$tokenSuffix")
            if (base != null) {
                UrlCard(tr("局域网地址", "LAN address"), "$base/mcp$tokenSuffix")
            } else {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                        Text(tr("局域网地址", "LAN address"), style = MaterialTheme.typography.labelMedium)
                        Text(
                            tr("暂无可用局域网地址", "No LAN address available"),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            UrlCard(tr("传统 SSE", "Legacy SSE"), "$sseBase/sse$tokenSuffix")
            UrlCard(tr("健康检查", "Health check"), "$sseBase/health")
        }

        // ---- 接入配置示例
        SectionTitle(tr("接入配置示例", "Client config examples"))
        CodeCard(
            title = tr("Claude Desktop / 其它 Streamable HTTP 客户端", "Claude Desktop / other Streamable HTTP clients"),
            code = """
{
  "mcpServers": {
    "android-apps": {
      "url": "${base ?: hostPlaceholder}/mcp$tokenSuffix"
    }
  }
}
""".trimIndent(),
        )
        CodeCard(
            title = tr("Cursor / Cline / Windsurf（SSE 传输）", "Cursor / Cline / Windsurf (SSE transport)"),
            code = """
{
  "mcpServers": {
    "android-apps": {
      "url": "${base ?: hostPlaceholder}/sse$tokenSuffix"
    }
  }
}
""".trimIndent(),
        )

        // ---- 工具说明
        SectionTitle(tr("提供 8 个工具", "8 tools available"))
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ToolRow("app_list", tr("应用列表（过滤/排序/分页，含完整大小）", "List apps (filter/sort/paging, full size)"))
                ToolRow("app_detail", tr("按包名查应用详情", "App details by package"))
                ToolRow("app_search", tr("按名称/包名模糊搜索", "Fuzzy search by name/package"))
                ToolRow("storage_overview", tr("存储概览与 Top N", "Storage overview & Top N"))
                ToolRow("app_launch", tr("启动指定应用", "Launch an app"))
                ToolRow("apk_export", tr("导出 APK 到公共下载文件夹", "Export APK to public Downloads"))
                ToolRow("app_permissions", tr("查询应用权限（标注敏感）", "List app permissions (flag sensitive)"))
                ToolRow("device_info", tr("设备/存储/电池/网络信息", "Device/storage/battery/network info"))
            }
        }

        Text(
            tr(
                "提示：手机与 AI 软件所在电脑必须在同一局域网；数据目录大小仅用户应用可精确统计，系统应用会按 APK 体积计。",
                "Tip: phone and the computer running the AI client must be on the same LAN. Exact data/cache size needs Usage Access; system apps are counted by APK size.",
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    // ---- 二维码弹窗
    val publicBase = base
    if (showQr && publicBase != null) {
        val qrUrl = "$publicBase/mcp$tokenSuffix"
        val qr = remember(qrUrl) { com.miao.appmcp.util.QrCode.generate(qrUrl, 600) }
        AlertDialog(
            onDismissRequest = { showQr = false },
            title = { Text(tr("扫码接入", "Scan to connect")) },
            text = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (qr != null) {
                        Image(
                            bitmap = qr,
                            contentDescription = "QR",
                            modifier = Modifier
                                .size(240.dp)
                                .clip(RoundedCornerShape(12.dp)),
                        )
                    } else {
                        Text(tr("生成二维码失败", "Failed to generate QR code"))
                    }
                    Text(
                        qrUrl,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        textAlign = TextAlign.Center,
                    )
                }
            },
            confirmButton = {
                TextButton(shape = SquareCornerShape, onClick = {
                    val cm = context.getSystemService(ClipboardManager::class.java)
                    cm.setPrimaryClip(ClipData.newPlainText("mcp-url", qrUrl))
                }) { Text(tr("复制链接", "Copy link")) }
            },
            dismissButton = {
                TextButton(shape = SquareCornerShape, onClick = { showQr = false }) { Text(tr("关闭", "Close")) }
            },
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
    )
    HorizontalDivider()
}

@Composable
private fun UrlCard(label: String, url: String) {
    val context = LocalContext.current
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelMedium)
                Text(
                    url,
                    style = MaterialTheme.typography.bodyMedium,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium,
                )
            }
            IconButton(onClick = {
                val cm = context.getSystemService(ClipboardManager::class.java)
                cm.setPrimaryClip(ClipData.newPlainText("mcp-url", url))
            }) {
                Icon(painterResource(R.drawable.ic_content_copy), null)
            }
        }
    }
}

@Composable
private fun CodeCard(title: String, code: String) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.labelMedium)
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(
                        MaterialTheme.colorScheme.surfaceVariant,
                        RoundedCornerShape(8.dp),
                    )
                    .padding(12.dp),
            ) {
                Text(
                    code,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }
    }
}

@Composable
private fun ToolRow(name: String, desc: String) {
    Row {
        Text(
            name,
            style = MaterialTheme.typography.bodyMedium,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.width(10.dp))
        Text(desc, style = MaterialTheme.typography.bodyMedium)
    }
}
