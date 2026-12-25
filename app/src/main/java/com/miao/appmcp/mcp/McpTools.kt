package com.miao.appmcp.mcp

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import com.miao.appmcp.data.AppInfo
import com.miao.appmcp.data.AppRepository
import com.miao.appmcp.data.Format
import com.miao.appmcp.data.StorageOverview
import com.miao.appmcp.util.Net
import com.miao.appmcp.util.PublicDownloads
import java.io.File
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** 一个 MCP 工具 = 名称 + 描述 + JSON Schema + 执行函数。 */
class McpTool(
    val name: String,
    val description: String,
    val inputSchema: JsonObject,
    val call: (args: JsonObject) -> JsonObject,
)

/** 工具注册表。 */
class ToolRegistry(private val tools: List<McpTool>) {
    fun tools(): List<McpTool> = tools
    fun find(name: String): McpTool? = tools.firstOrNull { it.name == name }
}

/**
 * 本应用的 MCP 工具集合（4 个）：
 *  app_list / app_detail / app_search / storage_overview。
 *
 * 缓存上一次扫描结果，避免每次调用都全盘扫描（扫描是 O(N×目录大小) 的 IO）。
 */
object McpTools {

    @Volatile
    private var cachedApps: List<AppInfo> = emptyList()

    fun updateCache(apps: List<AppInfo>) {
        cachedApps = apps
    }

    fun build(repository: AppRepository, context: Context): ToolRegistry = ToolRegistry(
        listOf(
            appListTool(repository),
            appDetailTool(repository),
            appSearchTool(),
            storageOverviewTool(repository),
            appLaunchTool(context),
            apkExportTool(repository, context),
            appPermissionsTool(repository),
            deviceInfoTool(context),
            appCleanCacheTool(context),
        ),
    )

    // ------------------------------------------------------------------ tools

    private fun appListTool(repo: AppRepository) = McpTool(
        name = "app_list",
        description = "列出设备上已安装的应用。可按 system/user 过滤、排序与分页。返回应用名、包名、版本与完整大小。",
        inputSchema = schema(
            required = emptyList(),
            strProp("filter", "过滤范围：all（默认）| user（仅用户应用）| system（仅系统应用）"),
            strProp("sort", "排序字段：size（默认，按完整大小降序）| name | install_time"),
            intProp("limit", "每页数量，默认 50"),
            intProp("offset", "偏移量，默认 0"),
        ),
    ) { args ->
        val apps = ensureFresh(repo)
        val filter = args.stringParam("filter") ?: "all"
        val sort = args.stringParam("sort") ?: "size"
        val limit = args.intParam("limit") ?: 50
        val offset = args.intParam("offset") ?: 0

        val filtered = when (filter) {
            "user" -> apps.filterNot { it.isSystemApp }
            "system" -> apps.filter { it.isSystemApp }
            else -> apps
        }
        val sorted = when (sort) {
            "name" -> filtered.sortedBy { it.appName.lowercase() }
            "install_time" -> filtered.sortedByDescending { it.firstInstallTime }
            else -> filtered // scan() 已按完整大小降序
        }
        val page = sorted.drop(offset).take(limit)
        textResult(buildJsonObject {
            put("total", sorted.size)
            put("offset", offset)
            put("limit", limit)
            put("returned", page.size)
            putJsonArray("apps") { page.forEach { add(appJson(it)) } }
        })
    }

    private fun appDetailTool(repo: AppRepository) = McpTool(
        name = "app_detail",
        description = "按包名查询单个应用的详细信息（版本、大小构成 APK/数据/缓存、安装时间、SDK 等）。",
        inputSchema = schema(
            required = listOf("package_name"),
            strProp("package_name", "应用包名，例如 com.tencent.mm"),
        ),
    ) { args ->
        val pkg = args.stringParam("package_name")
            ?: throw IllegalArgumentException("缺少参数 package_name")
        val app = repo.findByPackage(pkg)
            ?: throw IllegalArgumentException("未找到应用: $pkg")
        textResult(appJson(app))
    }

    private fun appSearchTool() = McpTool(
        name = "app_search",
        description = "按名称或包名模糊搜索应用（大小写不敏感，最多返回 20 条）。",
        inputSchema = schema(
            required = listOf("query"),
            strProp("query", "搜索关键词，例如 微信、chrome"),
        ),
    ) { args ->
        val q = args.stringParam("query")?.trim()
            ?: throw IllegalArgumentException("缺少参数 query")
        val hits = cachedApps.filter {
            it.appName.contains(q, ignoreCase = true) ||
                it.packageName.contains(q, ignoreCase = true)
        }.take(20)
        textResult(buildJsonObject {
            put("query", q)
            put("matches", hits.size)
            putJsonArray("apps") { hits.forEach { add(appJson(it)) } }
        })
    }

    private fun storageOverviewTool(repo: AppRepository) = McpTool(
        name = "storage_overview",
        description = "设备存储概览：应用总数、用户/系统应用数、总占用与 Top N 最大应用。",
        inputSchema = schema(
            required = emptyList(),
            intProp("top_n", "Top 列表长度，默认 10"),
        ),
    ) { args ->
        val apps = ensureFresh(repo)
        val topN = args.intParam("top_n") ?: 10
        val overview = repo.overview(apps, topN)
        textResult(overviewJson(overview))
    }

    private fun appLaunchTool(ctx: Context) = McpTool(
        name = "app_launch",
        description = "启动指定包名的应用（打开其主界面）。",
        inputSchema = schema(required = listOf("package_name"), strProp("package_name", "应用包名")),
    ) { args ->
        val pkg = args.stringParam("package_name") ?: throw IllegalArgumentException("缺少参数 package_name")
        val intent = ctx.packageManager.getLaunchIntentForPackage(pkg)
            ?: throw IllegalArgumentException("找不到可启动的应用或它没有启动界面: $pkg")
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(intent)
        textResult(buildJsonObject {
            put("launched", true)
            put("packageName", pkg)
        })
    }

    private fun apkExportTool(repo: AppRepository, ctx: Context) = McpTool(
        name = "apk_export",
        description = "把已安装应用的 APK 导出到公共下载文件夹（Download/），返回保存路径与大小。",
        inputSchema = schema(required = listOf("package_name"), strProp("package_name", "应用包名")),
    ) { args ->
        val pkg = args.stringParam("package_name") ?: throw IllegalArgumentException("缺少参数 package_name")
        val app = repo.findByPackage(pkg) ?: throw IllegalArgumentException("未找到应用: $pkg")
        val src = File(app.apkPath)
        if (!src.exists()) throw IllegalArgumentException("APK 文件不存在: ${app.apkPath}")
        val safeName = "${app.appName}-${app.versionName}.apk"
            .replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_")
        val size = src.inputStream().use { input ->
            PublicDownloads.write(ctx, safeName, PublicDownloads.MIME_APK, input)
        }
        textResult(buildJsonObject {
            put("exported", true)
            put("path", "Download/$safeName")
            put("bytes", size)
            put("human", Format.bytes(size))
        })
    }

    private fun appPermissionsTool(repo: AppRepository) = McpTool(
        name = "app_permissions",
        description = "查询指定应用申请的权限列表（标注危险权限）。",
        inputSchema = schema(required = listOf("package_name"), strProp("package_name", "应用包名")),
    ) { args ->
        val pkg = args.stringParam("package_name") ?: throw IllegalArgumentException("缺少参数 package_name")
        val perms = repo.permissionsOf(pkg)
        textResult(buildJsonObject {
            put("packageName", pkg)
            put("count", perms.size)
            putJsonArray("permissions") {
                perms.forEach { (name, dangerous) ->
                    add(buildJsonObject {
                        put("name", name)
                        put("dangerous", dangerous)
                    })
                }
            }
        })
    }

    private fun deviceInfoTool(ctx: Context) = McpTool(
        name = "device_info",
        description = "设备信息：机型、系统版本、屏幕分辨率、内存、存储、电池、网络、局域网 IP。",
        inputSchema = schema(required = emptyList()),
    ) { _ ->
        textResult(deviceInfoJson(ctx))
    }

    private fun deviceInfoJson(ctx: Context): JsonObject {
        val metrics = ctx.resources.displayMetrics
        val am = ctx.getSystemService(ActivityManager::class.java)
        val mi = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(mi)
        val stat = StatFs(Environment.getDataDirectory().path)
        val battery = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val batteryPercent = if (level >= 0 && scale > 0) level * 100 / scale else -1
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val caps = cm?.let { c -> c.activeNetwork?.let { n -> c.getNetworkCapabilities(n) } }
        val network = when {
            caps == null -> "none"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
            else -> "other"
        }
        return buildJsonObject {
            put("manufacturer", Build.MANUFACTURER)
            put("brand", Build.BRAND)
            put("model", Build.MODEL)
            put("androidRelease", Build.VERSION.RELEASE)
            put("sdkInt", Build.VERSION.SDK_INT)
            put("screenWidth", metrics.widthPixels)
            put("screenHeight", metrics.heightPixels)
            put("densityDpi", metrics.densityDpi)
            put("totalMemoryBytes", mi.totalMem)
            put("availMemoryBytes", mi.availMem)
            put("totalMemoryHuman", Format.bytes(mi.totalMem))
            put("storageTotalBytes", stat.totalBytes)
            put("storageAvailableBytes", stat.availableBytes)
            put("batteryPercent", batteryPercent)
            put("network", network)
            put("lanIp", Net.lanIp() ?: "")
        }
    }

    private fun appCleanCacheTool(ctx: Context) = McpTool(
        name = "app_clean_cache",
        description = "清理指定应用的缓存。受 Android 限制，仅能清理本应用（com.miao.appmcp）的缓存；其它应用会返回系统限制说明。",
        inputSchema = schema(required = listOf("package_name"), strProp("package_name", "应用包名")),
    ) { args ->
        val pkg = args.stringParam("package_name") ?: throw IllegalArgumentException("缺少参数 package_name")
        if (pkg != ctx.packageName) {
            throw IllegalArgumentException(
                "Android 限制：普通应用无法清理其它应用的缓存，可在系统「应用信息 → 存储」中手动清理；本工具只对本应用有效",
            )
        }
        val before = cacheSizeOf(ctx)
        ctx.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
        val after = cacheSizeOf(ctx)
        textResult(buildJsonObject {
            put("packageName", pkg)
            put("freedBytes", before - after)
            put("freedHuman", Format.bytes(before - after))
        })
    }

    private fun cacheSizeOf(ctx: Context): Long =
        ctx.cacheDir.walkBottomUp().filter { it.isFile }.sumOf { it.length() }

    // ----------------------------------------------------------------- helpers

    /** 若 UI 从未扫描过（如服务单独启动），就地扫描一次并缓存。 */
    private fun ensureFresh(repo: AppRepository): List<AppInfo> {
        if (cachedApps.isEmpty()) updateCache(repo.scan())
        return cachedApps
    }

    private fun appJson(app: AppInfo): JsonObject = buildJsonObject {
        put("appName", app.appName)
        put("packageName", app.packageName)
        put("versionName", app.versionName)
        put("versionCode", app.versionCode)
        put("isSystemApp", app.isSystemApp)
        put("isEnabled", app.isEnabled)
        put("apkSizeBytes", app.apkSizeBytes)
        put("dataSizeBytes", app.dataSizeBytes)
        put("cacheSizeBytes", app.cacheSizeBytes)
        put("totalSizeBytes", app.totalSizeBytes)
        put("totalSizeHuman", Format.bytes(app.totalSizeBytes))
        put("firstInstallTime", app.firstInstallTime)
        put("lastUpdateTime", app.lastUpdateTime)
        put("targetSdk", app.targetSdk)
        put("minSdk", app.minSdk)
        put("category", app.category)
    }

    private fun overviewJson(o: StorageOverview): JsonObject = buildJsonObject {
        put("totalApps", o.totalApps)
        put("userApps", o.userApps)
        put("systemApps", o.systemApps)
        put("grandTotalBytes", o.grandTotalBytes)
        put("grandTotalHuman", Format.bytes(o.grandTotalBytes))
        put("userAppsTotalBytes", o.userAppsTotalBytes)
        put("totalApkBytes", o.totalApkBytes)
        put("totalDataBytes", o.totalDataBytes)
        put("totalCacheBytes", o.totalCacheBytes)
        putJsonArray("topAppsBySize") {
            o.topAppsBySize.forEach { rank ->
                add(buildJsonObject {
                    put("appName", rank.appName)
                    put("packageName", rank.packageName)
                    put("totalSizeBytes", rank.totalSizeBytes)
                    put("totalSizeHuman", Format.bytes(rank.totalSizeBytes))
                })
            }
        }
    }

    /** 包装为 MCP content（text 块，正文为 JSON 字符串）。 */
    private fun textResult(payload: JsonObject): JsonObject = buildJsonObject {
        putJsonArray("content") {
            add(buildJsonObject {
                put("type", "text")
                put("text", McpJson.encodeToString(JsonElement.serializer(), payload))
            })
        }
    }

    // ------------------------------------------------------------ JSON Schema

    private fun schema(required: List<String>, vararg props: Pair<String, JsonObject>): JsonObject =
        buildJsonObject {
            put("type", "object")
            putJsonArray("required") { required.forEach { add(JsonPrimitive(it)) } }
            putJsonObject("properties") { props.forEach { (key, value) -> put(key, value) } }
        }

    private fun strProp(name: String, desc: String): Pair<String, JsonObject> =
        prop(name, "string", desc)

    private fun intProp(name: String, desc: String): Pair<String, JsonObject> =
        prop(name, "integer", desc)

    private fun prop(name: String, type: String, desc: String): Pair<String, JsonObject> =
        name to buildJsonObject {
            put("type", type)
            put("description", desc)
        }
}

/** 供测试等处复用的空 JsonArray。 */
fun emptyJsonArray(): JsonArray = buildJsonArray { }
