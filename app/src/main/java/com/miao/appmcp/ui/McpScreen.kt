package com.miao.appmcp.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.miao.appmcp.service.McpService
import com.miao.appmcp.service.ServerBus

/** MCP 服务控制页。 */
@Composable
fun McpScreen(vm: AppListViewModel) {
    val context = LocalContext.current
    val state by ServerBus.state.collectAsState()
    var port by remember { mutableStateOf(McpService.DEFAULT_PORT.toString()) }
    var token by remember { mutableStateOf("") }

    val ip = state.lanIp
    val base = if (ip != null) "http://$ip:${state.port}" else null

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
                        if (state.running) "MCP 服务器运行中" else "服务器未启动",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                if (state.running) {
                    Text(
                        "局域网 IP：${ip ?: "未连接 Wi-Fi（可用 adb 反向端口）"}",
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        "端口：${state.port}",
                        fontFamily = FontFamily.Monospace,
                        textAlign = TextAlign.Center,
                    )
                    if (token.isNotBlank()) {
                        Text(
                            "鉴权令牌：$token",
                            fontFamily = FontFamily.Monospace,
                            textAlign = TextAlign.Center,
                        )
                    }
                } else {
                    Text(
                        "启动后，同一 Wi-Fi 下的 AI 客户端即可连接本机。",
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
                    label = { Text("端口") },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                )
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it.trim() },
                    label = { Text("令牌(可选)") },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    McpService.start(context, port.toIntOrNull() ?: McpService.DEFAULT_PORT, token)
                    vm.refresh()
                },
                enabled = !state.running,
                modifier = Modifier.weight(1f),
            ) { Text("启动服务器") }
            OutlinedButton(
                onClick = { McpService.stop(context) },
                enabled = state.running,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.error,
                ),
            ) { Text("停止") }
        }

        // ---- 连接地址
        if (state.running && base != null) {
            UrlCard("Streamable HTTP（推荐）", "$base/mcp")
            if (token.isNotBlank()) UrlCard("带令牌 URL", "$base/mcp?token=$token")
            UrlCard("传统 SSE", "$base/sse")
            UrlCard("健康检查", "$base/health")
        }

        // ---- 接入配置示例
        SectionTitle("接入配置示例")
        CodeCard(
            title = "Claude Desktop / 其它 Streamable HTTP 客户端",
            code = """
{
  "mcpServers": {
    "android-apps": {
      "url": "${base ?: "http://手机IP:8765"}/mcp"
    }
  }
}
""".trimIndent(),
        )
        CodeCard(
            title = "Cursor / Cline / Windsurf（SSE 传输）",
            code = """
{
  "mcpServers": {
    "android-apps": {
      "url": "${base ?: "http://手机IP:8765"}/sse"
    }
  }
}
""".trimIndent(),
        )

        // ---- 工具说明
        SectionTitle("提供 4 个工具")
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ToolRow("app_list", "应用列表（过滤/排序/分页，含完整大小）")
                ToolRow("app_detail", "按包名查应用详情")
                ToolRow("app_search", "按名称/包名模糊搜索")
                ToolRow("storage_overview", "存储概览与 Top N")
            }
        }

        Text(
            "提示：手机与 AI 软件所在电脑必须在同一局域网；数据目录大小仅用户应用可精确统计，系统应用会按 APK 体积计。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                Icon(Icons.Default.ContentCopy, "复制")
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
