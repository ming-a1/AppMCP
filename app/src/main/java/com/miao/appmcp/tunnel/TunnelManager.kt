package com.miao.appmcp.tunnel

import android.content.Context
import android.os.Build
import com.jcraft.jsch.Channel
import com.jcraft.jsch.ChannelShell
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import com.jcraft.jsch.UIKeyboardInteractive
import com.jcraft.jsch.UserInfo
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

private data class SshProvider(
    val name: String,
    val host: String,
    val port: Int,
    val user: String,
    val remotePort: Int,
    val urlRegex: Regex,
)

/**
 * 应用内临时公网隧道，提供方按顺序回退：
 *  1) Cloudflare Quick Tunnel（内置 cloudflared，jniLibs/arm64-v8a/libcloudflared.so）
 *  2) localhost.run（SSH 反向隧道，JSch 纯 Java，匿名 none 认证）
 *  3) serveo（SSH 反向隧道，JSch，keyboard-interactive 空响应认证）
 * 任意一个成功即显示 https 地址；关闭开关 / 停止服务后断开失效。
 */
object TunnelManager {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(TunnelState())
    val state: StateFlow<TunnelState> = _state

    @Volatile
    private var process: Process? = null

    @Volatile
    private var sshSession: Session? = null

    @Volatile
    private var sshChannel: Channel? = null

    private var watchJob: Job? = null

    private const val CF_MAX_ATTEMPTS = 2
    private const val CF_RETRY_DELAY_MS = 2000L
    private const val SSH_TIMEOUT_MS = 15_000
    private const val SSH_URL_WAIT_MS = 20_000L
    private const val FIXED_MAX_ATTEMPTS = 3
    private const val FIXED_RETRY_DELAY_MS = 3000L
    private const val FIXED_HOST = "mcp.zxc123.asia"
    private val ANSI_REGEX = Regex("\u001B\\[[0-9;?]*[a-zA-Z]")
    private val CF_URL_REGEX = Regex("https://[a-z0-9-]+\\.trycloudflare\\.com")

    private val SSH_PROVIDERS = listOf(
        SshProvider(
            name = "localhost.run",
            host = "localhost.run",
            port = 22,
            user = "nokey",
            remotePort = 80,
            urlRegex = Regex("https://[a-z0-9-]+(?:\\.[a-z0-9-]+)*\\.lhr\\.life"),
        ),
        SshProvider(
            name = "serveo",
            host = "serveo.net",
            port = 22,
            user = "serveo.net",
            remotePort = 80,
            urlRegex = Regex("https://[a-z0-9-]+(?:\\.[a-z0-9-]+)*\\.(?:serveousercontent\\.com|serveo\\.net)"),
        ),
    )

    fun isSupported(): Boolean = Build.SUPPORTED_ABIS.any { it == "arm64-v8a" }

    fun start(context: Context, port: Int) {
        val cur = _state.value
        if (cur.starting || cur.running) return
        val ctx = context.applicationContext
        if (!isSupported()) {
            _state.value = TunnelState(error = "当前设备不是 arm64，暂不支持内置临时隧道")
            return
        }
        _state.value = TunnelState(starting = true)
        watchJob?.cancel()
        watchJob = scope.launch {
            // 0) 固定域名隧道（配置了 token 时优先，稳定不受 429 限流影响）
            val fixedToken = com.miao.appmcp.util.AppSettings.state.value.fixedTunnelToken
            if (fixedToken.isNotBlank()) {
                val fixedOk = runCatching { tryFixed(ctx, fixedToken) }.getOrElse { e ->
                    if (e is CancellationException) throw e
                    LogStore.add("连接", "固定域名隧道异常", e.message ?: "未知错误", error = true)
                    false
                }
                if (fixedOk) return@launch
            }

            // 1) Cloudflare Quick Tunnel（被限流 429 时会快速失败）
            val cf = runCatching { tryCloudflare(ctx, port) }.getOrElse { e ->
                if (e is CancellationException) throw e
                LogStore.add("连接", "Cloudflare 隧道异常", e.message ?: "未知错误", error = true)
                false
            }
            if (cf) return@launch

            // 2) SSH 回退：localhost.run → serveo
            for (provider in SSH_PROVIDERS) {
                if (!coroutineContext.isActive) return@launch
                _state.update { it.copy(starting = true, running = false, message = "尝试 ${provider.name}…") }
                val ok = runCatching { runSsh(provider, port) }.getOrElse { e ->
                    if (e is CancellationException) throw e
                    LogStore.add("连接", "临时隧道 ${provider.name} 失败", e.message ?: "未知错误", error = true)
                    _state.update { it.copy(message = "${provider.name} 失败：${e.message?.take(80)}") }
                    false
                }
                if (ok) return@launch
            }
            if (coroutineContext.isActive) {
                _state.update {
                    it.copy(
                        starting = false,
                        running = false,
                        error = "隧道启动失败：Cloudflare 被限流/不可用，localhost.run 与 serveo 也未成功",
                    )
                }
            }
        }
    }

    fun stop() {
        val proc = process
        process = null
        runCatching { proc?.destroy() }
        val ch = sshChannel
        sshChannel = null
        runCatching { ch?.disconnect() }
        val ses = sshSession
        sshSession = null
        runCatching { ses?.disconnect() }
        watchJob?.cancel()
        watchJob = null
        val wasOn = _state.value.running || _state.value.url != null || _state.value.starting
        _state.value = TunnelState()
        if (wasOn) LogStore.add("连接", "临时公网隧道已关闭")
    }

    // ------------------------------------------------------------ Cloudflare

    private suspend fun tryFixed(ctx: Context, token: String): Boolean {
        val binary = File(ctx.applicationInfo.nativeLibraryDir, "libcloudflared.so")
        if (!binary.exists()) return false
        var lastOutput = ""
        for (attempt in 1..FIXED_MAX_ATTEMPTS) {
            var connected = false
            var exitCode = -1
            try {
                val pb = ProcessBuilder(
                    binary.absolutePath,
                    "tunnel",
                    "--no-autoupdate",
                    "--edge-ip-version", "4",
                    "run",
                )
                pb.environment().apply {
                    put("HOME", ctx.filesDir.absolutePath)
                    put("TMPDIR", ctx.cacheDir.absolutePath)
                    // 用环境变量传 token，避免出现在 ps 进程列表里
                    put("TUNNEL_TOKEN", token)
                }
                pb.redirectErrorStream(true)
                val proc = pb.start()
                process = proc
                _state.update { it.copy(running = true, starting = true) }
                if (attempt == 1) {
                    LogStore.add("连接", "固定域名隧道启动中", "https://$FIXED_HOST → 127.0.0.1")
                }
                withContext(Dispatchers.IO) {
                    proc.inputStream.bufferedReader().useLines { lines ->
                        for (line in lines) {
                            if (line.contains("Registered tunnel connection") && !connected) {
                                connected = true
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
                            }
                            if (line.isNotBlank()) lastOutput = line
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

            if (connected) {
                if (coroutineContext.isActive) {
                    _state.update {
                        it.copy(
                            running = false,
                            starting = false,
                            url = null,
                            message = null,
                            error = "固定域名隧道已断开（code=$exitCode）",
                        )
                    }
                }
                return true
            }
            LogStore.add(
                "连接", "固定域名隧道尝试 $attempt/$FIXED_MAX_ATTEMPTS 失败",
                "code=$exitCode · ${lastOutput.take(300)}",
                error = true,
            )
            if (attempt < FIXED_MAX_ATTEMPTS) {
                _state.update {
                    it.copy(
                        starting = true,
                        running = false,
                        message = "固定隧道第 $attempt 次失败，3 秒后重试…",
                    )
                }
                delay(FIXED_RETRY_DELAY_MS)
            }
        }
        return false
    }

    private suspend fun tryCloudflare(ctx: Context, port: Int): Boolean {
        val binary = File(ctx.applicationInfo.nativeLibraryDir, "libcloudflared.so")
        if (!binary.exists()) return false
        var lastOutput = ""
        for (attempt in 1..CF_MAX_ATTEMPTS) {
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
                            val m = CF_URL_REGEX.find(line)
                            if (m != null && url == null) {
                                url = m.value
                                _state.update {
                                    it.copy(
                                        url = m.value,
                                        starting = false,
                                        error = null,
                                        message = null,
                                        provider = "Cloudflare",
                                    )
                                }
                                LogStore.add("连接", "临时公网隧道已开启", "${m.value}（Cloudflare）")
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
                if (coroutineContext.isActive) {
                    _state.update {
                        it.copy(
                            running = false,
                            starting = false,
                            url = null,
                            message = null,
                            error = "隧道已断开（Cloudflare, code=$exitCode）",
                        )
                    }
                }
                return true
            }
            LogStore.add(
                "连接", "Cloudflare 隧道尝试 $attempt/$CF_MAX_ATTEMPTS 失败",
                "code=$exitCode · ${lastOutput.take(300)}",
                error = true,
            )
            if (attempt < CF_MAX_ATTEMPTS) {
                _state.update {
                    it.copy(
                        starting = true,
                        running = false,
                        message = "Cloudflare 失败（${lastOutput.take(80)}），稍后重试…",
                    )
                }
                delay(CF_RETRY_DELAY_MS)
            }
        }
        return false
    }

    // ------------------------------------------------------------ SSH 回退

    private suspend fun runSsh(provider: SshProvider, port: Int): Boolean {
        val session = JSch().getSession(provider.user, provider.host, provider.port).apply {
            setConfig("StrictHostKeyChecking", "no")
            setConfig("PreferredAuthentications", "none,keyboard-interactive,password,publickey")
            userInfo = SshUserInfo()
            timeout = SSH_TIMEOUT_MS
        }
        var channel: ChannelShell? = null
        var readerJob: Job? = null
        try {
            session.connect(SSH_TIMEOUT_MS)
            session.setPortForwardingR(provider.remotePort, "127.0.0.1", port)
            sshSession = session
            LogStore.add("连接", "临时隧道启动中", "${provider.name}（SSH → 127.0.0.1:$port）")

            val ch = session.openChannel("shell") as ChannelShell
            ch.setPty(false)
            val input = ch.inputStream
            // localhost.run 不回 shell 请求的确认，但 URL 数据会先到：忽略 connect 超时直接读
            runCatching { ch.connect(1200) }
            channel = ch
            sshChannel = ch

            val lines = CoroutineChannel<String>(CoroutineChannel.UNLIMITED)
            readerJob = scope.launch(Dispatchers.IO) {
                runCatching {
                    input.bufferedReader(Charsets.UTF_8).useLines { seq ->
                        seq.forEach { line ->
                            lines.trySend(line.replace(ANSI_REGEX, "").trim())
                        }
                    }
                }
                lines.close()
            }

            var url: String? = null
            withTimeoutOrNull(SSH_URL_WAIT_MS) {
                for (line in lines) {
                    if (line.isEmpty()) continue
                    val m = provider.urlRegex.find(line)
                    if (m != null) {
                        url = m.value
                        break
                    }
                }
            }
            if (url == null) {
                LogStore.add("连接", "临时隧道 ${provider.name} 失败", "等待地址超时", error = true)
                return false
            }

            _state.update {
                it.copy(
                    running = true,
                    starting = false,
                    url = url,
                    error = null,
                    message = null,
                    provider = provider.name,
                )
            }
            LogStore.add("连接", "临时公网隧道已开启", "${url}（${provider.name}）")

            // 持续消费输出直到会话断开
            for (line in lines) {
                // 仅消费；隧道断开时 channel 关闭
            }
            if (coroutineContext.isActive) {
                _state.update {
                    it.copy(
                        running = false,
                        starting = false,
                        url = null,
                        message = null,
                        error = "隧道已断开（${provider.name}）",
                    )
                }
            }
            return true
        } finally {
            readerJob?.cancel()
            runCatching { channel?.disconnect() }
            runCatching { session.disconnect() }
            if (sshSession === session) sshSession = null
            if (sshChannel === channel) sshChannel = null
        }
    }

    private class SshUserInfo : UserInfo, UIKeyboardInteractive {
        override fun getPassphrase(): String? = null
        override fun getPassword(): String? = ""
        override fun promptPassword(message: String?): Boolean = true
        override fun promptPassphrase(message: String?): Boolean = false
        override fun promptYesNo(message: String?): Boolean = true
        override fun showMessage(message: String?) {}

        /** serveo 用 keyboard-interactive，答案全给空字符串即可 */
        override fun promptKeyboardInteractive(
            destination: String?,
            name: String?,
            instruction: String?,
            prompt: Array<String>?,
            echo: BooleanArray?,
        ): Array<String> = Array(prompt?.size ?: 0) { "" }
    }
}
