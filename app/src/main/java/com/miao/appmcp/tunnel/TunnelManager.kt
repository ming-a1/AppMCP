package com.miao.appmcp.tunnel

import android.content.Context
import android.os.Build
import com.miao.appmcp.util.AppSettings
import com.miao.appmcp.util.LogStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel as CoroutineChannel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.coroutineContext
import java.io.File
import java.util.concurrent.TimeUnit

data class TunnelState(
    val starting: Boolean = false,
    val running: Boolean = false,
    val url: String? = null,
    val error: String? = null,
    val message: String? = null,
    val provider: String? = null,
)

/**
 * 固定域名隧道（Cloudflare 命名隧道）：
 * 读取设置里的 TUNNEL_TOKEN，调用打包在 jniLibs/arm64-v8a/libcloudflared.so 的 cloudflared
 * 执行 `cloudflared tunnel run`，对外地址固定为 https://mcp.zxc123.asia。
 */
object TunnelManager {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(TunnelState())
    val state: StateFlow<TunnelState> = _state

    @Volatile
    private var process: Process? = null

    private var watchJob: Job? = null

    private const val MAX_ATTEMPTS = 3
    private const val RETRY_DELAY_MS = 3000L
    private const val CONNECT_TIMEOUT_MS = 25_000L
    private const val FIXED_HOST = "mcp.zxc123.asia"
    private const val INGRESS_PORT = 8765
    private val WHITESPACE = Regex("\\s")

    fun isSupported(): Boolean = Build.SUPPORTED_ABIS.any { it == "arm64-v8a" }

    /** 固定隧道入口（Cloudflare ingress）转发到的本机端口，MCP 服务器端口需与之一致。 */
    fun ingressPort(): Int = INGRESS_PORT

    fun start(context: Context, port: Int) {
        val cur = _state.value
        if (cur.starting || cur.running) return
        val ctx = context.applicationContext
        if (!isSupported()) {
            _state.value = TunnelState(error = "当前设备不是 arm64，暂不支持内置隧道")
            return
        }
        val binary = File(ctx.applicationInfo.nativeLibraryDir, "libcloudflared.so")
        if (!binary.exists()) {
            _state.value = TunnelState(error = "内置 cloudflared 不存在：${binary.absolutePath}")
            return
        }
        val token = AppSettings.state.value.fixedTunnelToken.replace(WHITESPACE, "")
        if (token.isBlank()) {
            _state.value = TunnelState(error = "请先配置固定域名隧道 Token")
            return
        }
        _state.value = TunnelState(starting = true)
        watchJob?.cancel()
        watchJob = scope.launch {
            val tail = ArrayDeque<String>()
            fun remember(line: String) {
                if (line.isNotBlank()) {
                    if (tail.size >= 4) tail.removeFirst()
                    tail.add(line)
                }
            }
            // Android 上子进程可能拿不到环境变量，改用私有文件传 token（0600，不在进程列表暴露）
            val tokenFile = File(ctx.filesDir, "tunnel_token.txt")
            runCatching {
                tokenFile.writeText(token)
                tokenFile.setReadable(true, true)
                tokenFile.setWritable(false, false)
                tokenFile.setExecutable(false, false)
            }
            for (attempt in 1..MAX_ATTEMPTS) {
                if (!coroutineContext.isActive) return@launch
                var proc: Process? = null
                var reader: Job? = null
                var connected = false
                var exitCode = -1
                try {
                    val pb = ProcessBuilder(
                        binary.absolutePath,
                        "tunnel",
                        "--no-autoupdate",
                        "--edge-ip-version", "4",
                        "run",
                        "--token-file", tokenFile.absolutePath,
                    )
                    pb.environment().apply {
                        put("HOME", ctx.filesDir.absolutePath)
                        put("TMPDIR", ctx.cacheDir.absolutePath)
                        // 保留环境变量兜底
                        put("TUNNEL_TOKEN", token)
                    }
                    pb.redirectErrorStream(true)
                    proc = withContext(Dispatchers.IO) { pb.start() }
                    process = proc
                    _state.update { it.copy(running = true, starting = true) }
                    if (attempt == 1) {
                        LogStore.add("连接", "固定域名隧道启动中", "https://$FIXED_HOST → 127.0.0.1:$port")
                    }
                    val lines = CoroutineChannel<String>(CoroutineChannel.UNLIMITED)
                    val p = proc
                    reader = scope.launch(Dispatchers.IO) {
                        runCatching {
                            p.inputStream.bufferedReader().useLines { seq ->
                                seq.forEach { line -> lines.trySend(line) }
                            }
                        }
                        lines.close()
                    }

                    // 等待注册成功（或超时 / 进程退出）
                    withTimeoutOrNull(CONNECT_TIMEOUT_MS) {
                        for (line in lines) {
                            remember(line)
                            if (line.contains("Registered tunnel connection")) {
                                connected = true
                                break
                            }
                        }
                    }
                    if (connected) {
                        _state.update {
                            it.copy(
                                url = "https://$FIXED_HOST",
                                starting = false,
                                error = null,
                                message = null,
                                provider = "固定域名 $FIXED_HOST",
                            )
                        }
                        LogStore.add("连接", "固定域名隧道已开启", "https://$FIXED_HOST")
                        // 持续消费输出，直到进程退出（隧道断开）
                        for (line in lines) {
                            remember(line)
                        }
                        exitCode = runCatching {
                            p.waitFor(1, TimeUnit.SECONDS)
                            p.exitValue()
                        }.getOrDefault(-1)
                        reader.cancel()
                        if (coroutineContext.isActive) {
                            _state.update {
                                it.copy(
                                    running = false,
                                    starting = false,
                                    url = null,
                                    message = null,
                                    error = "固定域名隧道已断开（code=$exitCode）${tail.lastOrNull().orEmpty().take(100)}",
                                )
                            }
                        }
                        return@launch
                    }
                    reader.cancel()
                    exitCode = runCatching {
                        p.waitFor(1, TimeUnit.SECONDS)
                        p.exitValue()
                    }.getOrDefault(-1)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    remember(e.message ?: "启动失败")
                } finally {
                    runCatching { proc?.destroy() }
                    process = null
                    reader?.cancel()
                }

                LogStore.add(
                    "连接", "固定域名隧道尝试 $attempt/$MAX_ATTEMPTS 失败",
                    "code=$exitCode · ${tail.joinToString(" | ").take(350)}",
                    error = true,
                )
                if (attempt < MAX_ATTEMPTS) {
                    _state.update {
                        it.copy(
                            starting = true,
                            running = false,
                            message = "第 $attempt 次失败（${tail.lastOrNull().orEmpty().take(100)}），3 秒后重试…",
                        )
                    }
                    delay(RETRY_DELAY_MS)
                }
            }
            if (coroutineContext.isActive) {
                _state.update {
                    it.copy(
                        starting = false,
                        running = false,
                        message = null,
                        error = "固定域名隧道启动失败（已重试 $MAX_ATTEMPTS 次）：${tail.joinToString(" | ").take(300)}",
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
        if (wasOn) LogStore.add("连接", "固定域名隧道已关闭")
    }
}
