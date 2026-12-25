package com.miao.appmcp.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.miao.appmcp.MainActivity
import com.miao.appmcp.R
import com.miao.appmcp.data.AppRepository
import com.miao.appmcp.mcp.AuthGuard
import com.miao.appmcp.mcp.McpProtocol
import com.miao.appmcp.mcp.McpServer
import com.miao.appmcp.mcp.McpTools
import com.miao.appmcp.mcp.ServerIdentity
import com.miao.appmcp.util.Net
import com.miao.appmcp.util.LogStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** 服务器运行状态总线：UI 直接观察，避免复杂的绑定通信。 */
object ServerBus {
    data class State(
        val running: Boolean = false,
        val port: Int = 8765,
        val token: String = "",
        val lanIp: String? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    fun update(transform: (State) -> State) {
        _state.value = transform(_state.value)
    }
}

/**
 * 前台服务：承载 MCP 服务器，保证应用退到后台后 AI 客户端仍可连接。
 */
class McpService : Service() {

    private var server: McpServer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                // 系统杀进程后 START_STICKY 重启时 intent 为 null：用上次的端口/令牌，避免重启后连不上
                val port = intent?.getIntExtra(EXTRA_PORT, -1)?.takeIf { it > 0 }
                    ?: prefs.getInt("port", DEFAULT_PORT)
                val token = intent?.getStringExtra(EXTRA_TOKEN)
                    ?: prefs.getString("token", "").orEmpty()
                prefs.edit().putInt("port", port).putString("token", token).apply()
                startForegroundWithNotification(port)
                startServer(port, token)
                return START_STICKY
            }
        }
    }

    private fun startServer(port: Int, token: String) {
        if (server?.isRunning() == true) return
        LogStore.init(applicationContext)
        val repository = AppRepository(applicationContext)
        val registry = McpTools.build(repository, applicationContext)
        // 从包管理读取真实版本号，避免和 build.gradle.kts 脱节
        val appVersion = runCatching {
            packageManager.getPackageInfo(packageName, 0).versionName
        }.getOrNull() ?: "1.1.0"
        val protocol = McpProtocol(
            serverInfo = ServerIdentity(name = "android-app-mcp", version = appVersion),
            registry = registry,
        )
        val guard = AuthGuard(token)
        val newServer = McpServer(port, protocol, guard)
        runCatching {
            // 端口占用预检：被占用时直接抛出，避免后台线程静默失败
            java.net.ServerSocket(port).use { }
            newServer.start()
        }
            .onSuccess {
                server = newServer
                acquireLocks()
                ServerBus.update {
                    it.copy(running = true, port = port, token = token, lanIp = Net.lanIp())
                }
                updateNotification(port)
                LogStore.add(
                    "服务", "MCP 服务器已启动",
                    "http://${Net.lanIp() ?: "0.0.0.0"}:$port · 工具 ${registry.tools().size} 个",
                )
            }
            .onFailure {
                ServerBus.update { state -> state.copy(running = false) }
                LogStore.add("服务", "MCP 服务器启动失败", "端口 $port 可能被占用", error = true)
            }
    }

    override fun onDestroy() {
        val wasRunning = server?.isRunning() == true
        releaseLocks()
        server?.stop()
        server = null
        ServerBus.update { it.copy(running = false) }
        if (wasRunning) LogStore.add("服务", "MCP 服务器已停止")
        super.onDestroy()
    }

    // ------------------------------------------------------------ notification

    /** 保持 CPU 与 WiFi 唤醒：前台服务并不自动持有唤醒锁，息屏后 CPU 休眠会导致 MCP 无响应。 */
    private fun acquireLocks() {
        runCatching {
            if (wakeLock == null) {
                val pm = getSystemService(PowerManager::class.java)
                wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AppMCP:mcp-server")?.apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
        }
        runCatching {
            if (wifiLock == null) {
                val wm = applicationContext.getSystemService(WifiManager::class.java)
                @Suppress("DEPRECATION")
                wifiLock = wm?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "AppMCP:mcp-wifi")?.apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
        }
    }

    private fun releaseLocks() {
        runCatching { wakeLock?.release() }
        wakeLock = null
        runCatching { wifiLock?.release() }
        wifiLock = null
    }

    private fun startForegroundWithNotification(port: Int) {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, getString(R.string.notif_channel_name), NotificationManager.IMPORTANCE_HIGH),
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFY_ID, buildNotification(port), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFY_ID, buildNotification(port))
        }
    }

    private fun updateNotification(port: Int) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIFY_ID, buildNotification(port))
    }

    private fun buildNotification(port: Int): Notification {
        val tapIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopIntent = PendingIntent.getService(
            this, 1,
            Intent(this, McpService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val ip = ServerBus.state.value.lanIp ?: Net.lanIp() ?: "…"
        val url = "http://$ip:$port/mcp"
        val en = !java.util.Locale.getDefault().language.startsWith("zh")
        val hasToken = ServerBus.state.value.token.isNotBlank()
        val expanded = buildString {
            if (en) {
                append("AI apps can connect via:\n").append(url)
                if (hasToken) append("\nToken auth is enabled")
            } else {
                append("AI 软件可通过该地址连接本机：\n").append(url)
                if (hasToken) append("\n已开启令牌鉴权")
            }
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_dns)
            .setContentTitle(if (en) "MCP server running" else getString(R.string.notif_title))
            .setContentText(url)
            .setStyle(NotificationCompat.BigTextStyle().bigText(expanded))
            .setContentIntent(tapIntent)
            .addAction(R.drawable.ic_stop, if (en) "Stop" else "停止", stopIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .build()
    }

    companion object {
        const val DEFAULT_PORT = 8765
        const val PREFS = "mcp_service"
        // v2：渠道重要性升级为 HIGH（旧的 LOW 渠道无法修改重要性，换新 id 生效）
        const val CHANNEL_ID = "mcp_server_v2"
        const val NOTIFY_ID = 1001
        const val ACTION_STOP = "com.miao.appmcp.STOP"
        const val EXTRA_PORT = "port"
        const val EXTRA_TOKEN = "token"

        /** 启动服务（自动请求前台权限由调用方处理）。 */
        fun start(context: Context, port: Int, token: String) {
            val intent = Intent(context, McpService::class.java)
                .putExtra(EXTRA_PORT, port)
                .putExtra(EXTRA_TOKEN, token)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.startService(
                Intent(context, McpService::class.java).setAction(ACTION_STOP),
            )
        }
    }
}
