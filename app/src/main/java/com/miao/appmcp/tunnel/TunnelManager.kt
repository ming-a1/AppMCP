package com.miao.appmcp.tunnel

import android.content.Context
import android.os.Build
import com.miao.appmcp.util.LogStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

data class TunnelState(
    val starting: Boolean = false,
    val running: Boolean = false,
    val url: String? = null,
    val error: String? = null,
    val message: String? = null,
)

/**
 * 应用内临时公网隧道：
 * 调用打包在 jniLibs/arm64-v8a/libcloudflared.so 的 cloudflared（Termux aarch64 构建），
 * 以 `cloudflared tunnel --url http://127.0.0.1:port` 创建 trycloudflare 临时公网地址。
 * quick tunnel 申请可能被限流（429）或网络波动，失败会自动重试，并把 cloudflared 最后输出显示出来。
 */
object TunnelManager {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(TunnelState())
    val state: StateFlow<TunnelState> = _state

    @Volatile
    private var process: Process? = null
    private var watchJob: Job? = null

    private const val MAX_ATTEMPTS = 4
    private const val RETRY_DELAY_MS = 3000L

    fun isSupported(): Boolean = Build.SUPPORTED_ABIS.any { it == "arm64-v8a" }

    fun start(context: Context, port: Int) {
        val cur = _state.value
        if (cur.starting || cur.running) return
        val ctx = context.applicationContext
        if (!isSupported()) {
            _state.value = TunnelState(error = "当前设备不是 arm64，暂不支持内置临时隧道")
            return
        }
        val binary = File(ctx.applicationInfo.nativeLibraryDir, "libcloudflared.so")
        if (!binary.exists()) {
            _state.value = TunnelState(error = "内置 cloudflared 不存在：${binary.absolutePath}")
            return
        }
        _state.value = TunnelState(starting = true)
        watchJob?.cancel()
        watchJob = scope.launch {
            val urlRegex = Regex("https://[a-z0-9-]+\\.trycloudflare\\.com")
            var lastOutput = ""
            var success = false
            var finalCode = -1

            for (attempt in 1..MAX_ATTEMPTS) {
                if (!isActive) return@launch
                var url: String? = null
                var exitCode = -1
                try {
                    val pb = ProcessBuilder(
                        binary.absolutePath,
                        "tunnel",
                        "--no-autoupdate",
                        "--edge-ip-version", "4",
                        "--url", "http://127.0.0.1:$port",
                    )
                    pb.environment().apply {
                        put("HOME", ctx.filesDir.absolutePath)
                        put("TMPDIR", ctx.cacheDir.absolutePath)
                    }
                    pb.redirectErrorStream(true)
                    val proc = pb.start()
                    process = proc
                    _state.update { it.copy(running = true, starting = true) }
                    if (attempt == 1) {
                        LogStore.add("连接", "临时公网隧道启动中", "cloudflared → 127.0.0.1:$port")
                    }
                    withContext(Dispatchers.IO) {
                        proc.inputStream.bufferedReader().useLines { lines ->
                            for (line in lines) {
                                if (line.isNotBlank()) lastOutput = line
                                val m = urlRegex.find(line)
                                if (m != null && url == null) {
                                    url = m.value
                                    _state.update {
                                        it.copy(url = m.value, starting = false, error = null, message = null)
                                    }
                                    LogStore.add("连接", "临时公网隧道已开启", m.value)
                                }
                            }
                        }
                    }
                    exitCode = runCatching {
                        proc.waitFor(1, TimeUnit.SECONDS)
                        proc.exitValue()
                    }.getOrDefault(-1)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastOutput = e.message ?: "启动失败"
                } finally {
                    process = null
                }

                if (url != null) {
                    success = true
                    finalCode = exitCode
                    break
                }

                LogStore.add(
                    "连接", "临时隧道尝试 $attempt/$MAX_ATTEMPTS 失败",
                    "code=$exitCode · ${lastOutput.take(300)}",
                    error = true,
                )
                if (attempt < MAX_ATTEMPTS) {
                    _state.update {
                        it.copy(
                            starting = true,
                            running = false,
                            message = "第 $attempt 次失败（${lastOutput.take(80)}），3 秒后重试…",
                        )
                    }
                    delay(RETRY_DELAY_MS)
                }
            }

            if (!isActive) return@launch
            if (success) {
                // 隧道曾经建立，但进程退出/断开了
                _state.update {
                    it.copy(
                        running = false,
                        starting = false,
                        url = null,
                        message = null,
                        error = "隧道已断开（code=$finalCode）",
                    )
                }
            } else {
                _state.update {
                    it.copy(
                        running = false,
                        starting = false,
                        error = "隧道启动失败（已重试 $MAX_ATTEMPTS 次）：${lastOutput.take(200)}",
                    )
                }
            }
        }
    }

    fun stop() {
        val proc = process
        process = null
        runCatching { proc?.destroy() }
        watchJob?.cancel()
        watchJob = null
        val wasOn = _state.value.running || _state.value.url != null || _state.value.starting
        _state.value = TunnelState()
        if (wasOn) LogStore.add("连接", "临时公网隧道已关闭")
    }
}
