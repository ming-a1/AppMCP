package com.miao.appmcp.util

import android.content.Context
import com.miao.appmcp.mcp.McpJson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/** 一条操作日志。 */
@Serializable
data class LogEntry(
    val id: Long,
    val time: Long,
    /** 分类：调用 / 连接 / 服务 / 扫描 */
    val category: String,
    val title: String,
    val detail: String = "",
    val error: Boolean = false,
)

/**
 * 全局操作日志仓库：
 *  - 内存中保留最近 300 条（最新在前），StateFlow 供界面观察；
 *  - 持久化到 filesDir/mcp_logs.json，应用被杀后仍保留；
 *  - 无可写文件时（如单元测试）退化为纯内存。
 */
object LogStore {

    private const val MAX_ENTRIES = 300
    /** 单条日志最大保留字符数（完整存储，足够放下大号工具返回） */
    private const val MAX_DETAIL_CHARS = 50_000

    private val _logs = MutableStateFlow<List<LogEntry>>(emptyList())
    val logs: StateFlow<List<LogEntry>> = _logs

    private val lock = Any()
    private val seq = AtomicLong(System.currentTimeMillis() * 1000)
    private val writeExecutor = Executors.newSingleThreadExecutor()

    @Volatile
    private var file: File? = null

    /** 应用启动时调用一次：加载历史日志。 */
    fun init(context: Context) {
        if (file != null) return
        val f = File(context.applicationContext.filesDir, "mcp_logs.json")
        file = f
        if (f.exists()) {
            runCatching {
                val loaded = McpJson.decodeFromString<List<LogEntry>>(f.readText())
                synchronized(lock) { _logs.value = loaded.take(MAX_ENTRIES) }
            }
        }
    }

    fun add(category: String, title: String, detail: String = "", error: Boolean = false) {
        val entry = LogEntry(
            id = seq.incrementAndGet(),
            time = System.currentTimeMillis(),
            category = category,
            title = title,
            detail = detail.take(MAX_DETAIL_CHARS),
            error = error,
        )
        val snapshot: List<LogEntry>
        synchronized(lock) {
            snapshot = (listOf(entry) + _logs.value).take(MAX_ENTRIES)
            _logs.value = snapshot
        }
        persist(snapshot)
    }

    fun clear() {
        val snapshot: List<LogEntry>
        synchronized(lock) {
            _logs.value = emptyList()
            snapshot = emptyList()
        }
        persist(snapshot)
    }

    private fun persist(entries: List<LogEntry>) {
        val f = file ?: return
        writeExecutor.execute {
            runCatching { f.writeText(McpJson.encodeToString(entries)) }
        }
    }
}
