package com.miao.appmcp.update

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.Settings
import androidx.annotation.RequiresApi
import androidx.core.content.FileProvider
import com.miao.appmcp.util.VersionCompare
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL

data class UpdateState(
    val checking: Boolean = false,
    val currentVersion: String = "",
    val updateAvailable: Boolean = false,
    val latestVersion: String? = null,
    val latestNotes: String = "",
    val latestUrl: String? = null,
    val latestSize: Long = 0L,
    val error: String? = null,
    val downloading: Boolean = false,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val fileName: String = "",
    val readyToInstall: Boolean = false,
    val savedUri: Uri? = null,
    val message: String? = null,
)

/**
 * 应用内更新：
 *  1) 请求 GitHub Release 最新版本（公开仓库 ming-a1/AppMCP）并比较版本；
 *  2) 下载 APK 到**公共下载文件夹**（Android 10+ 用 MediaStore.Downloads，8/9 用公共目录 + FileProvider），
 *     下载过程中持续更新进度；
 *  3) 下载完成后自动调起系统安装器（含「安装未知应用」权限引导）。
 */
object UpdateManager {

    private const val REPO = "ming-a1/AppMCP"
    private const val LATEST_RELEASE_API = "https://api.github.com/repos/$REPO/releases/latest"
    const val MIME_APK = "application/vnd.android.package-archive"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(UpdateState())
    val state: StateFlow<UpdateState> = _state

    @Volatile
    private var pendingDownload = false

    @Volatile
    private var pendingInstall = false

    fun currentVersion(context: Context): String =
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: ""

    fun currentVersionCode(context: Context): Long =
        runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode
            else @Suppress("DEPRECATION") info.versionCode.toLong()
        }.getOrNull() ?: 0L

    // ------------------------------------------------------------ 检查更新

    fun checkForUpdate(context: Context, autoDownload: Boolean = false) {
        val ctx = context.applicationContext
        if (_state.value.checking || _state.value.downloading) return
        val current = currentVersion(ctx)
        _state.update { it.copy(checking = true, error = null, message = null, currentVersion = current) }
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { fetchLatestRelease() } }
            result.onSuccess { info ->
                val newer = VersionCompare.isNewer(info.tag, current)
                _state.update {
                    it.copy(
                        checking = false,
                        updateAvailable = newer,
                        latestVersion = info.tag.removePrefix("v").removePrefix("V"),
                        latestNotes = info.notes,
                        latestUrl = info.apkUrl,
                        latestSize = info.apkSize,
                        error = null,
                        message = null,
                    )
                }
                // 静默下载：仅在已允许「安装未知应用」时自动开始，避免弹设置页打扰
                if (newer && autoDownload && ctx.packageManager.canRequestPackageInstalls()) {
                    downloadUpdate(ctx)
                }
            }.onFailure { e ->
                _state.update {
                    it.copy(
                        checking = false,
                        error = "检查更新失败：${e.message ?: "网络异常"}",
                    )
                }
            }
        }
    }

    /** 启动/回到前台时调用：自动检查更新（每天最多一次）；开启自动下载时静默下载。 */
    fun autoCheckIfDue(context: Context) {
        val ctx = context.applicationContext
        val settings = com.miao.appmcp.util.AppSettings.state.value
        if (!settings.autoCheckUpdate) return
        val last = com.miao.appmcp.util.AppSettings.lastAutoCheck(ctx)
        if (System.currentTimeMillis() - last < 24 * 3600 * 1000L) return
        com.miao.appmcp.util.AppSettings.markAutoChecked(ctx)
        checkForUpdate(ctx, autoDownload = settings.autoDownloadUpdate)
    }

    private data class ReleaseInfo(
        val tag: String,
        val notes: String,
        val apkUrl: String,
        val apkSize: Long,
    )

    private fun fetchLatestRelease(): ReleaseInfo {
        val conn = (URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "AppMCP")
        }
        try {
            val code = conn.responseCode
            if (code != 200) error("GitHub API HTTP $code")
            val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val json = Json.parseToJsonElement(text).jsonObject
            val tag = json["tag_name"]?.jsonPrimitive?.contentOrNull ?: error("缺少 tag_name")
            val notes = json["body"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val assets: JsonArray = json["assets"]?.jsonArray ?: JsonArray(emptyList())
            val apkAsset: JsonObject = assets.firstOrNull {
                it.jsonObject["name"]?.jsonPrimitive?.contentOrNull?.endsWith(".apk") == true
            }?.jsonObject ?: error("最新 Release 没有 APK 附件")
            val url = apkAsset["browser_download_url"]?.jsonPrimitive?.contentOrNull
                ?: error("缺少下载地址")
            val size = apkAsset["size"]?.jsonPrimitive?.longOrNull ?: 0L
            return ReleaseInfo(tag, notes, url, size)
        } finally {
            conn.disconnect()
        }
    }

    // ------------------------------------------------------------ 下载更新

    fun downloadUpdate(context: Context) {
        val ctx = context.applicationContext
        val st = _state.value
        val urlStr = st.latestUrl ?: run {
            _state.update { it.copy(message = "请先点击「检查更新」") }
            return
        }
        if (st.downloading) return

        // 安装未知来源应用权限（Android 8+ 必须）
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            pendingDownload = true
            _state.update { it.copy(message = "请允许「安装未知应用」，授权返回后会自动开始下载") }
            openUnknownSourcesSettings(ctx)
            return
        }

        val version = st.latestVersion ?: "update"
        val fileName = "AppMCP-$version.apk"
        _state.update {
            it.copy(
                downloading = true,
                downloadedBytes = 0L,
                totalBytes = st.latestSize,
                fileName = fileName,
                readyToInstall = false,
                savedUri = null,
                error = null,
                message = null,
            )
        }
        scope.launch {
            try {
                val uri = withContext(Dispatchers.IO) {
                    downloadToDownloads(ctx, downloadCandidates(urlStr), fileName)
                }
                _state.update {
                    it.copy(
                        downloading = false,
                        readyToInstall = true,
                        savedUri = uri,
                        message = null,
                    )
                }
                // 下载完成自动调起安装
                installUpdate(ctx)
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        downloading = false,
                        error = "下载失败：${e.message ?: "未知错误"}",
                    )
                }
            }
        }
    }

    /** 直连 + 常用 GitHub 下载镜像回退（国内网络 github.com 可能连不上）。 */
    private fun downloadCandidates(url: String): List<String> {
        val mirrors = listOf(
            "https://gh-proxy.com/",
            "https://gh-proxy.org/",
            "https://ghproxy.net/",
        )
        return listOf(url) + mirrors.map { it + url }
    }

    private fun downloadToDownloads(ctx: Context, urls: List<String>, fileName: String): Uri {
        var lastError: Exception? = null
        urls.forEachIndexed { index, url ->
            try {
                _state.update {
                    it.copy(
                        message = if (index == 0) null
                        else "直连失败，尝试下载镜像 $index/${urls.size - 1}…",
                    )
                }
                return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    downloadToMediaStore(ctx, url, fileName)
                } else {
                    downloadToPublicDir(ctx, url, fileName)
                }
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: error("没有可用的下载地址")
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun downloadToMediaStore(ctx: Context, urlStr: String, fileName: String): Uri {
        val resolver = ctx.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, MIME_APK)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = resolver.insert(collection, values) ?: error("无法在公共下载文件夹创建文件")
        try {
            val out = resolver.openOutputStream(uri) ?: error("无法写入下载文件")
            httpCopy(urlStr, out)
            val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
            return uri
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
    }

    private fun downloadToPublicDir(ctx: Context, urlStr: String, fileName: String): Uri {
        @Suppress("DEPRECATION")
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        if (!dir.exists()) dir.mkdirs()
        val file = File(dir, fileName)
        try {
            httpCopy(urlStr, file.outputStream())
        } catch (e: Exception) {
            runCatching { file.delete() }
            throw e
        }
        return FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
    }

    /** HTTP 下载并带进度写入 out（out 由内部关闭）。 */
    private fun httpCopy(urlStr: String, out: OutputStream) {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "AppMCP")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) error("HTTP $code")
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: _state.value.latestSize
            _state.update { it.copy(totalBytes = total, downloadedBytes = 0L) }
            conn.inputStream.use { input ->
                out.use { o ->
                    val buf = ByteArray(16 * 1024)
                    var done = 0L
                    var last = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        o.write(buf, 0, n)
                        done += n
                        val now = SystemClock.elapsedRealtime()
                        if (now - last >= 100) {
                            last = now
                            _state.update { it.copy(downloadedBytes = done) }
                        }
                    }
                    o.flush()
                    _state.update {
                        it.copy(downloadedBytes = done, totalBytes = if (total > 0) total else done)
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    // ------------------------------------------------------------ 安装更新

    fun installUpdate(context: Context) {
        val ctx = context.applicationContext
        val st = _state.value
        val uri = st.savedUri
        if (uri == null) {
            _state.update { it.copy(message = "请先下载更新包") }
            return
        }
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            pendingInstall = true
            _state.update { it.copy(message = "请允许「安装未知应用」，授权返回后会自动继续安装") }
            openUnknownSourcesSettings(ctx)
            return
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, MIME_APK)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { ctx.startActivity(intent) }.onFailure { e ->
            _state.update { it.copy(error = "无法启动安装程序：${e.message}") }
        }
    }

    private fun openUnknownSourcesSettings(ctx: Context) {
        runCatching {
            ctx.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${ctx.packageName}"),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    /** Activity.onResume 时调用：从系统设置授权返回后自动继续。 */
    fun onResume(context: Context) {
        val ctx = context.applicationContext
        if (ctx.packageManager.canRequestPackageInstalls()) {
            if (pendingDownload && !_state.value.downloading) {
                pendingDownload = false
                downloadUpdate(ctx)
            } else if (pendingInstall && _state.value.readyToInstall) {
                pendingInstall = false
                installUpdate(ctx)
            }
        }
    }
}
