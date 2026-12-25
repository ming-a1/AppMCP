package com.miao.appmcp.mcp

import com.miao.appmcp.data.AppInfo
import com.miao.appmcp.data.AppRepository
import com.miao.appmcp.data.Format
import com.miao.appmcp.data.StorageOverview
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

    fun build(repository: AppRepository): ToolRegistry = ToolRegistry(
        listOf(
            appListTool(repository),
            appDetailTool(repository),
            appSearchTool(),
            storageOverviewTool(repository),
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
