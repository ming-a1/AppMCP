package com.miao.appmcp.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.sp
import com.miao.appmcp.util.LogEntry
import com.miao.appmcp.util.LogStore
import com.miao.appmcp.util.PublicDownloads
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val CATEGORY_KEYS = listOf("all", "call", "conn", "service", "scan", "perm")
private val TIME_KEYS = listOf("all", "1h", "24h", "today")

private fun categoryOfKey(key: String): String? = when (key) {
    "call" -> "调用"
    "conn" -> "连接"
    "service" -> "服务"
    "scan" -> "扫描"
    "perm" -> "权限"
    else -> null
}

@Composable
private fun categoryLabel(key: String): String = when (key) {
    "all" -> tr("全部", "All")
    "call" -> tr("调用", "Calls")
    "conn" -> tr("连接", "Connections")
    "service" -> tr("服务", "Service")
    "scan" -> tr("扫描", "Scan")
    else -> tr("权限", "Permissions")
}

@Composable
private fun timeLabel(key: String): String = when (key) {
    "all" -> tr("全部时间", "All time")
    "1h" -> tr("1 小时内", "Last hour")
    "24h" -> tr("24 小时内", "Last 24h")
    else -> tr("今天", "Today")
}

/**
 * 操作日志页：
 *  - 分类筛选（全部/调用/连接/服务/扫描/权限）+ 仅错误 + 时间范围 + 关键字搜索
 *  - 调用次数统计
 *  - 导出当前筛选结果到公共下载文件夹
 *  - 点击日志查看完整内容
 */
@Composable
fun LogScreen() {
    val context = LocalContext.current
    val en = LocalEnglish.current
    val logs by LogStore.logs.collectAsState()
    val timeFormat = remember { SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()) }
    var selected by remember { mutableStateOf<LogEntry?>(null) }
    var category by remember { mutableStateOf("all") }
    var timeRange by remember { mutableStateOf("all") }
    var onlyErrors by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var exporting by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val filtered = remember(logs, category, timeRange, onlyErrors, query) {
        val q = query.trim()
        val now = System.currentTimeMillis()
        val cutoff = when (timeRange) {
            "1h" -> now - 3600_000L
            "24h" -> now - 24 * 3600_000L
            "today" -> Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            else -> 0L
        }
        val cat = categoryOfKey(category)
        logs.filter { e ->
            (cat == null || e.category == cat) &&
                (!onlyErrors || e.error) &&
                (cutoff == 0L || e.time >= cutoff) &&
                (q.isEmpty() || e.title.contains(q, true) || e.detail.contains(q, true) || e.category.contains(q, true))
        }
    }

    val stats = remember(logs) {
        val counts = mutableMapOf<String, Int>()
        logs.forEach { counts[it.category] = (counts[it.category] ?: 0) + 1 }
        counts
    }

    fun buildExportText(): String {
        val df = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
        val sb = StringBuilder()
        sb.appendLine("AppMCP log export · ${df.format(Date())}")
        sb.appendLine("total ${logs.size} · filtered ${filtered.size}")
        sb.appendLine("==================================================")
        filtered.forEach { e ->
            sb.appendLine("[${df.format(Date(e.time))}] [${e.category}] ${e.title}${if (e.error) " [ERROR]" else ""}")
            if (e.detail.isNotBlank()) sb.appendLine(e.detail)
            sb.appendLine()
        }
        return sb.toString()
    }

    fun doExport() {
        if (exporting) return
        exporting = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val name = "AppMCP-logs-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.getDefault()).format(Date()) + ".txt"
                    PublicDownloads.writeText(context, name, buildExportText())
                    name
                }
            }
            exporting = false
            result.onSuccess {
                Toast.makeText(context, tri(en, "已导出到 Download/$it", "Exported to Download/$it"), Toast.LENGTH_LONG).show()
            }.onFailure {
                Toast.makeText(context, tri(en, "导出失败：${it.message}", "Export failed: ${it.message}"), Toast.LENGTH_LONG).show()
            }
        }
    }

    val writePermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) doExport()
        else Toast.makeText(
            context,
            tri(en, "需要存储权限才能导出到公共下载文件夹", "Storage permission is needed to export"),
            Toast.LENGTH_SHORT,
        ).show()
    }

    Column(Modifier.fillMaxSize()) {
        // 标题 + 清空
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    tr("操作日志", "Logs"),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    if (filtered.size == logs.size) {
                        if (en) "${logs.size} records · MCP calls / connections / service / scans"
                        else "${logs.size} 条记录 · MCP 调用 / 连接 / 服务状态 / 扫描"
                    } else {
                        if (en) "total ${logs.size} · filtered ${filtered.size}"
                        else "共 ${logs.size} 条 · 筛选后 ${filtered.size} 条"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(
                onClick = { LogStore.clear() },
                enabled = logs.isNotEmpty(),
            ) {
                Icon(Icons.Default.DeleteSweep, null)
                Spacer(Modifier.width(4.dp))
                Text(tr("清空", "Clear"))
            }
        }

        // 搜索 + 导出
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text(tr("搜索日志关键字", "Search logs")) },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
            )
            Spacer(Modifier.width(8.dp))
            OutlinedButton(
                onClick = {
                    val needPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
                        context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
                    if (needPermission) writePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) else doExport()
                },
                enabled = filtered.isNotEmpty() && !exporting,
            ) { Text(if (exporting) tr("导出中…", "Exporting…") else tr("导出", "Export")) }
        }

        // 分类筛选
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CATEGORY_KEYS.forEach { key ->
                FilterChip(
                    selected = category == key,
                    onClick = { category = key },
                    label = { Text(categoryLabel(key)) },
                )
            }
            FilterChip(
                selected = onlyErrors,
                onClick = { onlyErrors = !onlyErrors },
                label = { Text(tr("仅错误", "Errors only")) },
            )
        }

        // 时间筛选
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TIME_KEYS.forEach { key ->
                FilterChip(
                    selected = timeRange == key,
                    onClick = { timeRange = key },
                    label = { Text(timeLabel(key)) },
                )
            }
        }

        // 统计
        if (logs.isNotEmpty()) {
            val statsText = buildString {
                append(tr("统计", "Stats"))
                append(" · ")
                val order = listOf(
                    "调用" to tr("调用", "calls"),
                    "连接" to tr("连接", "connections"),
                    "服务" to tr("服务", "service"),
                    "扫描" to tr("扫描", "scans"),
                    "权限" to tr("权限", "permissions"),
                )
                order.forEachIndexed { i, (cat, label) ->
                    if (i > 0) append(" · ")
                    append("$label ${stats[cat] ?: 0}")
                }
            }
            Text(
                statsText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }

        if (logs.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    tr("暂无日志\n启动服务器并调用工具后会出现在这里", "No logs yet\nStart the server and call tools to see logs here"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else if (filtered.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    tr("没有符合筛选条件的日志", "No logs match the filters"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(filtered, key = { it.id }) { entry ->
                    LogRow(
                        entry = entry,
                        timeText = timeFormat.format(Date(entry.time)),
                        hint = tr("点击查看完整日志 ›", "Tap for full log ›"),
                    ) { selected = entry }
                }
            }
        }
    }

    selected?.let { entry ->
        LogDetailDialog(
            entry = entry,
            timeText = timeFormat.format(Date(entry.time)),
            onDismiss = { selected = null },
            onCopy = {
                val cm = context.getSystemService(ClipboardManager::class.java)
                cm.setPrimaryClip(ClipData.newPlainText("log", entry.detail))
                Toast.makeText(context, tri(en, "完整日志已复制", "Full log copied"), Toast.LENGTH_SHORT).show()
            },
        )
    }
}

@Composable
private fun LogRow(entry: LogEntry, timeText: String, hint: String, onClick: () -> Unit) {
    val container = if (entry.error) MaterialTheme.colorScheme.errorContainer
    else MaterialTheme.colorScheme.surfaceVariant
    val contentColor = if (entry.error) MaterialTheme.colorScheme.onErrorContainer
    else MaterialTheme.colorScheme.onSurfaceVariant

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = container),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    entry.category,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier
                        .background(
                            MaterialTheme.colorScheme.primaryContainer,
                            RoundedCornerShape(4.dp),
                        )
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    timeText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (entry.error) {
                    Spacer(Modifier.weight(1f))
                    Text(
                        tr("错误", "Error"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            Text(
                entry.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (entry.error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            )
            if (entry.detail.isNotBlank()) {
                Text(
                    entry.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = contentColor,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                hint,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.align(Alignment.End),
            )
        }
    }
}

@Composable
private fun LogDetailDialog(
    entry: LogEntry,
    timeText: String,
    onDismiss: () -> Unit,
    onCopy: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    entry.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "${entry.category} · $timeText",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        text = {
            SelectionContainer {
                Column(
                    Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        entry.detail.ifBlank { tr("（无详情）", "(no details)") },
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        lineHeight = 18.sp,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onCopy) { Text(tr("复制", "Copy")) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(tr("关闭", "Close")) }
        },
    )
}
