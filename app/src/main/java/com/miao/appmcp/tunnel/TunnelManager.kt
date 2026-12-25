package com.miao.appmcp.tunnel

import android.content.Context
import android.os.Build
import com.miao.appmcp.util.LogStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

data class TunnelState(
    val starting: Boolean = false,
    val running: Boolean = false,
    val url: String? = null,
    val error: String? = null,
)

/**
 * 应用内临时公网隧道：
 * 调用打包在 jniLibs/arm64-v8a/libcloudflared.so 的 cloudflared（Termux aarch64 构建），
 * 以 `cloudflared tunnel --url http://127.0.0.1:port` 创建 trycloudflare 临时公网地址。
 * 关闭开关 / 停止服务 / 进程退出后地址立即失效。
 */
object TunnelManager {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(TunnelState())
    val state: StateFlow<TunnelState> = _state

    @Volatile
    private var process: Process? = null
    private var watchJob: Job? = null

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
                _state.update { it.copy(running = true) }
                LogStore.add("连接", "临时公网隧道启动中", "cloudflared → 127.0.0.1:$port")

                val urlRegex = Regex("https://[a-z0-9-]+\\.trycloudflare\\.com")
                withContext(Dispatchers.IO) {
                    proc.inputStream.bufferedReader().useLines { lines ->
                        for (line in lines) {
                            val m = urlRegex.find(line)
                            if (m != null && _state.value.url == null) {
                                _state.update { it.copy(url = m.value, starting = false) }
                                LogStore.add("连接", "临时公网隧道已开启", m.value)
                            }
                        }
                    }
                }
                val code = runCatching {
                    proc.waitFor(1, TimeUnit.SECONDS)
                    proc.exitValue()
                }.getOrDefault(-1)
                if (_state.value.running) {
                    _state.update {
                        it.copy(
                            running = false,
                            starting = false,
                            error = if (it.url == null) "隧道进程退出（code=$code）" else "隧道已断开",
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(running = false, starting = false, error = "隧道启动失败：${e.message}")
                }
            } finally {
                process = null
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
