package com.miao.appmcp.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.miao.appmcp.R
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

private fun categoryLabelText(key: String, en: Boolean): String = when (key) {
    "all" -> tri(en, "全部", "All")
    "call" -> tri(en, "调用", "Calls")
    "conn" -> tri(en, "连接", "Connections")
    "service" -> tri(en, "服务", "Service")
    "scan" -> tri(en, "扫描", "Scan")
    else -> tri(en, "权限", "Permissions")
}

private fun timeLabelText(key: String, en: Boolean): String = when (key) {
    "all" -> tri(en, "全部时间", "All time")
    "1h" -> tri(en, "1 小时内", "Last hour")
    "24h" -> tri(en, "24 小时内", "Last 24h")
    else -> tri(en, "今天", "Today")
}

/**
 * 操作日志页：
 *  - 搜索框 + 筛选按钮（弹窗里选 分类 / 时间 / 仅错误）+ 导出图标按钮
 *  - 标题副标题显示条数与各类调用次数统计
 *  - 有筛选时显示一行激活筛选摘要 + 清除按钮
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
    var showFilter by remember { mutableStateOf(false) }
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

    val filterCount = (if (category != "all") 1 else 0) +
        (if (timeRange != "all") 1 else 0) +
        (if (onlyErrors) 1 else 0)

    val activeSummary = buildList {
        if (category != "all") add(categoryLabelText(category, en))
        if (timeRange != "all") add(timeLabelText(timeRange, en))
        if (onlyErrors) add(tri(en, "仅错误", "Errors only"))
    }.joinToString(" · ")

    val subtitle = buildString {
        if (filtered.size == logs.size) {
            append(if (en) "${logs.size} logs" else "${logs.size} 条记录")
        } else {
            append(if (en) "${filtered.size} / ${logs.size} logs" else "筛选后 ${filtered.size} / ${logs.size} 条")
        }
        append(" · ")
        append(tri(en, "调用", "calls")).append(" ${stats["调用"] ?: 0}")
        append(" · ")
        append(tri(en, "连接", "conn")).append(" ${stats["连接"] ?: 0}")
        append(" · ")
        append(tri(en, "服务", "svc")).append(" ${stats["服务"] ?: 0}")
        append(" · ")
        append(tri(en, "扫描", "scans")).append(" ${stats["扫描"] ?: 0}")
        append(" · ")
        append(tri(en, "权限", "perm")).append(" ${stats["权限"] ?: 0}")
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
        // 标题 + 统计 + 清空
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
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(
                shape = SquareCornerShape,
                onClick = { LogStore.clear() },
                enabled = logs.isNotEmpty(),
            ) {
                Icon(painterResource(R.drawable.ic_delete_sweep), null)
                Spacer(Modifier.width(4.dp))
                Text(tr("清空", "Clear"))
            }
        }

        // 搜索 + 筛选 + 导出
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp),
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    modifier = Modifier.fillMaxSize(),
                    decorationBox = { innerTextField ->
                        Row(
                            Modifier
                                .fillMaxSize()
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                painterResource(R.drawable.ic_search),
                                null,
                                modifier = Modifier.size(20.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.width(8.dp))
                            Box(
                                Modifier.weight(1f),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                if (query.isEmpty()) {
                                    Text(
                                        tr("搜索日志关键字", "Search logs"),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                innerTextField()
                            }
                        }
                    },
                )
            }
            IconButton(
                onClick = { showFilter = true },
                modifier = Modifier.size(40.dp),
            ) {
                Icon(
                    painterResource(R.drawable.ic_tune),
                    tr("筛选", "Filter"),
                    modifier = Modifier.size(22.dp),
                    tint = if (filterCount > 0) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(
                onClick = {
                    val needPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
                        context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
                    if (needPermission) writePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) else doExport()
                },
                enabled = filtered.isNotEmpty() && !exporting,
                modifier = Modifier.size(40.dp),
            ) {
                if (exporting) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Icon(
                        painterResource(R.drawable.ic_file_download),
                        tr("导出", "Export"),
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))

        // 激活的筛选摘要
        if (filterCount > 0) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    tri(en, "筛选（$filterCount）：", "Filters ($filterCount): ") + activeSummary,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                TextButton(shape = SquareCornerShape, onClick = {
                    category = "all"
                    timeRange = "all"
                    onlyErrors = false
                }) { Text(tr("清除筛选", "Clear")) }
            }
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

    // 筛选弹窗
    if (showFilter) {
        LogFilterDialog(
            category = category,
            timeRange = timeRange,
            onlyErrors = onlyErrors,
            onCategory = { category = it },
            onTime = { timeRange = it },
            onErrors = { onlyErrors = it },
            onReset = {
                category = "all"
                timeRange = "all"
                onlyErrors = false
            },
            onDismiss = { showFilter = false },
        )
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LogFilterDialog(
    category: String,
    timeRange: String,
    onlyErrors: Boolean,
    onCategory: (String) -> Unit,
    onTime: (String) -> Unit,
    onErrors: (Boolean) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    val en = LocalEnglish.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("筛选", "Filter")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    tr("分类", "Category"),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    CATEGORY_KEYS.forEach { key ->
                        FilterChip(
                            shape = SquareCornerShape,
                            selected = category == key,
                            onClick = { onCategory(key) },
                            label = { Text(categoryLabelText(key, en)) },
                        )
                    }
                }
                Text(
                    tr("时间", "Time range"),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    TIME_KEYS.forEach { key ->
                        FilterChip(
                            shape = SquareCornerShape,
                            selected = timeRange == key,
                            onClick = { onTime(key) },
                            label = { Text(timeLabelText(key, en)) },
                        )
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        tr("仅显示错误日志", "Errors only"),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(checked = onlyErrors, onCheckedChange = onErrors)
                }
            }
        },
        confirmButton = {
            TextButton(shape = SquareCornerShape, onClick = onDismiss) { Text(tr("完成", "Done")) }
        },
        dismissButton = {
            TextButton(shape = SquareCornerShape, onClick = onReset) { Text(tr("重置", "Reset")) }
        },
    )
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
            TextButton(shape = SquareCornerShape, onClick = onCopy) { Text(tr("复制", "Copy")) }
        },
        dismissButton = {
            TextButton(shape = SquareCornerShape, onClick = onDismiss) { Text(tr("关闭", "Close")) }
        },
    )
}