package com.miao.appmcp.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.miao.appmcp.R
import com.miao.appmcp.service.McpService
import com.miao.appmcp.service.ServerBus
import com.miao.appmcp.tunnel.TunnelManager
import com.miao.appmcp.util.AppSettings

/** MCP 服务控制页（二维码接入 + 8 个工具说明 + 双语）。 */
@Composable
fun McpScreen(vm: AppListViewModel) {
    val context = LocalContext.current
    val en = LocalEnglish.current
    val state by ServerBus.state.collectAsState()
    val tunnel by TunnelManager.state.collectAsState()
    val appSettings by AppSettings.state.collectAsState()
    var port by remember { mutableStateOf(McpService.DEFAULT_PORT.toString()) }
    var token by remember { mutableStateOf("") }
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

    val ip = state.lanIp
    val base = if (ip != null) "http://$ip:${state.port}" else null
    val hostPlaceholder = if (en) "http://PHONE_IP:8765" else "http://手机IP:8765"
    val tokenSuffix = if (token.isNotBlank()) "?token=$token" else ""
    val configBase = tunnel.url ?: base ?: hostPlaceholder
    val fixedToken = appSettings.fixedTunnelToken
    var showTokenDialog by remember { mutableStateOf(false) }
    var tokenInput by remember { mutableStateOf("") }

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
                    if (token.isNotBlank()) {
                        Text(
                            if (en) "Token: $token" else "鉴权令牌：$token",
                            fontFamily = FontFamily.Monospace,
                            textAlign = TextAlign.Center,
                        )
                    }
                    OutlinedButton(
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
                    TextButton(onClick = {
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

        // ---- 连接地址
        if (state.running && base != null) {
            UrlCard(tr("Streamable HTTP（推荐）", "Streamable HTTP (recommended)"), "$base/mcp$tokenSuffix")
            UrlCard(tr("传统 SSE", "Legacy SSE"), "$base/sse$tokenSuffix")
            UrlCard(tr("健康检查", "Health check"), "$base/health")
        }

        // ---- 固定域名隧道
        Card(Modifier.fillMaxWidth()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        painterResource(R.drawable.ic_public),
                        null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            tr("固定域名隧道", "Fixed-domain tunnel"),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            tr("mcp.zxc123.asia · 稳定不失效", "mcp.zxc123.asia · stable"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = tunnel.starting || tunnel.running,
                        onCheckedChange = { on ->
                            if (on) TunnelManager.start(context, state.port) else TunnelManager.stop()
                        },
                        enabled = state.running && TunnelManager.isSupported() && fixedToken.isNotBlank(),
                    )
                }
                if (!TunnelManager.isSupported()) {
                    Text(
                        tr("当前设备架构不支持内置隧道（仅 arm64）", "This device ABI is not supported (arm64 only)"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                } else if (fixedToken.isBlank()) {
                    Text(
                        tr("先配置隧道 Token（点下方按钮粘贴），再打开开关", "Configure a tunnel token first (button below), then turn this on"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else if (!state.running) {
                    Text(
                        tr("先启动服务器，再打开此开关", "Start the server first, then turn this on"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else if (state.port != TunnelManager.ingressPort()) {
                    Text(
                        tr(
                            "固定隧道转发目标是 127.0.0.1:${TunnelManager.ingressPort()}，请把服务器端口改为 ${TunnelManager.ingressPort()}（当前 ${state.port}）",
                            "The fixed tunnel forwards to 127.0.0.1:${TunnelManager.ingressPort()} — set the server port to ${TunnelManager.ingressPort()} (now ${state.port})",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (tunnel.starting) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(tr("正在连接固定域名隧道…", "Connecting fixed tunnel…"), style = MaterialTheme.typography.bodySmall)
                    }
                }
                tunnel.error?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                tunnel.message?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                tunnel.url?.let { pub ->
                    tunnel.provider?.let { provider ->
                        Text(
                            tr("来源：$provider", "Provider: $provider"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    UrlCard(tr("公网 MCP 地址", "Public MCP URL"), "$pub/mcp$tokenSuffix")
                    UrlCard(tr("公网 SSE 地址", "Public SSE URL"), "$pub/sse$tokenSuffix")
                }
                TextButton(
                    onClick = {
                        tokenInput = fixedToken
                        showTokenDialog = true
                    },
                    modifier = Modifier.align(Alignment.End),
                ) {
                    Text(
                        if (fixedToken.isNotBlank()) tr("更换 / 清除固定隧道 Token", "Change / clear tunnel token")
                        else tr("配置固定隧道 Token", "Configure tunnel token"),
                    )
                }
            }
        }

        // ---- 固定隧道 Token 对话框
        if (showTokenDialog) {
            AlertDialog(
                onDismissRequest = { showTokenDialog = false },
                title = { Text(tr("固定域名隧道 Token", "Fixed-domain tunnel token")) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            tr(
                                "粘贴 Cloudflare 命名隧道的 token（创建隧道后获得）。当前固定地址：https://mcp.zxc123.asia",
                                "Paste the Cloudflare named-tunnel token. Fixed URL: https://mcp.zxc123.asia",
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedTextField(
                            value = tokenInput,
                            onValueChange = { tokenInput = it.trim() },
                            label = { Text(tr("隧道 Token", "Tunnel token")) },
                            singleLine = false,
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        AppSettings.set { it.copy(fixedTunnelToken = tokenInput.filterNot { c -> c.isWhitespace() }) }
                        showTokenDialog = false
                    }) { Text(tr("保存", "Save")) }
                },
                dismissButton = {
                    Row {
                        if (fixedToken.isNotBlank()) {
                            TextButton(onClick = {
                                AppSettings.set { it.copy(fixedTunnelToken = "") }
                                showTokenDialog = false
                            }) { Text(tr("清除", "Clear")) }
                        }
                        TextButton(onClick = { showTokenDialog = false }) { Text(tr("取消", "Cancel")) }
                    }
                },
            )
        }

        // ---- 接入配置示例
        SectionTitle(tr("接入配置示例", "Client config examples"))
        CodeCard(
            title = tr("Claude Desktop / 其它 Streamable HTTP 客户端", "Claude Desktop / other Streamable HTTP clients"),
            code = """
{
  "mcpServers": {
    "android-apps": {
      "url": "${configBase}/mcp$tokenSuffix"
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
      "url": "${configBase}/sse$tokenSuffix"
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
    val publicBase = tunnel.url ?: base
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
                TextButton(onClick = {
                    val cm = context.getSystemService(ClipboardManager::class.java)
                    cm.setPrimaryClip(ClipData.newPlainText("mcp-url", qrUrl))
                }) { Text(tr("复制链接", "Copy link")) }
            },
            dismissButton = {
                TextButton(onClick = { showQr = false }) { Text(tr("关闭", "Close")) }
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
