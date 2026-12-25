package com.miao.appmcp.mcp

import com.miao.appmcp.util.LogStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * MCP 协议处理器：把收到的 JSON-RPC 请求分发给“工具注册表”，
 * 与传输方式（HTTP/SSE/stdio）完全解耦，便于单元测试。
 */
class McpProtocol(
    private val serverInfo: ServerIdentity,
    private val registry: ToolRegistry,
) {

    /** 处理一条请求，返回应答（通知类请求返回 null）。 */
    suspend fun handle(request: JsonRpcRequest): JsonObject? {
        // JSON-RPC 通知（没有 id）按规范不应有任何回应
        if (request.id == null) return null
        return when (request.method) {
        "initialize" -> {
            logInitialize(request)
            val requested = request.params?.stringParam("protocolVersion")
            rpcResult(request.id, initialize(negotiateVersion(requested)))
        }
        "notifications/initialized", "initialized" -> null // 通知，不回应
        "ping" -> rpcResult(request.id, buildJsonObject { })
        "tools/list" -> rpcResult(request.id, toolsList())
        "tools/call" -> toolsCall(request)
        "prompts/list" -> rpcResult(request.id, buildJsonObject {
            putJsonArray("prompts") { }
        })
        "resources/list", "resources/templates/list" -> rpcResult(request.id, buildJsonObject {
            putJsonArray(keyOf(request.method)) { }
        })
        "resources/read" -> rpcError(request.id, JsonRpcError.INVALID_PARAMS, "本服务器未提供 resources")
        "logging/setLevel" -> rpcResult(request.id, buildJsonObject { })
            else -> rpcError(request.id, JsonRpcError.METHOD_NOT_FOUND, "未知方法: ${request.method}")
        }
    }

    private fun keyOf(method: String): String = when (method) {
        "resources/templates/list" -> "resourceTemplates"
        else -> "resources"
    }

    private fun logInitialize(request: JsonRpcRequest) {
        val client = request.params?.get("clientInfo")
        val name = runCatching { client?.jsonObject?.get("name")?.jsonPrimitive?.content }.getOrNull()
        val version = runCatching { client?.jsonObject?.get("version")?.jsonPrimitive?.content }.getOrNull()
        val detail = if (name != null) "客户端：$name ${version ?: ""}".trim() else "客户端：未知"
        LogStore.add("连接", "MCP 初始化", detail)
    }

    /** 客户端请求的版本若在支持列表内则回显，否则回退到基础版本。 */
    private fun negotiateVersion(requested: String?): String =
        if (requested != null && requested in SUPPORTED_VERSIONS) requested else PROTOCOL_VERSION

    /** 官方 Inspector 常用 serverInfo 名称，保持一致。 */
    private fun initialize(version: String): JsonObject = buildJsonObject {
        put("protocolVersion", version)
        putJsonObject("capabilities") {
            putJsonObject("tools") { }
            putJsonObject("logging") { }
        }
        putJsonObject("serverInfo") {
            put("name", serverInfo.name)
            put("version", serverInfo.version)
        }
        put(
            "instructions",
            "AppMCP: Android app inventory MCP server. Tools: app_list, app_detail, app_search, storage_overview, " +
                "app_launch, apk_export, app_permissions, device_info. " +
                "Sizes = APK + data + cache (exact data/cache requires Usage Access permission on the phone).",
        )
    }

    private fun toolsList(): JsonObject = buildJsonObject {
        putJsonArray("tools") {
            registry.tools().forEach { tool ->
                add(buildJsonObject {
                    put("name", tool.name)
                    put("description", tool.description)
                    put("inputSchema", tool.inputSchema)
                })
            }
        }
    }

    private suspend fun toolsCall(request: JsonRpcRequest): JsonObject {
        val params = request.params ?: return rpcError(
            request.id, JsonRpcError.INVALID_PARAMS, "缺少 params",
        )
        val name = params.stringParam("name")
            ?: return rpcError(request.id, JsonRpcError.INVALID_PARAMS, "缺少工具名 name")
        val tool = registry.find(name)
            ?: return rpcError(request.id, JsonRpcError.INVALID_PARAMS, "未注册的工具: $name")
        val args = params["arguments"] as? JsonObject ?: JsonObject(emptyMap())
        val startedAt = System.currentTimeMillis()
        // 工具里全是阻塞 IO（扫描、复制 APK），挪到 IO 调度器，避免占满 Ktor 线程
        return runCatching { withContext(Dispatchers.IO) { tool.call(args) } }
            .fold(
                onSuccess = { content ->
                    val cost = System.currentTimeMillis() - startedAt
                    LogStore.add(
                        category = "调用",
                        title = "tools/call · $name",
                        detail = "参数：${args.toString()}\n" +
                            "结果：${contentText(content)}\n" +
                            "耗时：${cost} ms",
                    )
                    rpcResult(request.id, content)
                },
                onFailure = { e ->
                    val cost = System.currentTimeMillis() - startedAt
                    LogStore.add(
                        category = "调用",
                        title = "tools/call · $name",
                        detail = "参数：${args.toString()}\n" +
                            "失败：${e.message}\n" +
                            "耗时：${cost} ms",
                        error = true,
                    )
                    // 工具执行错误按 MCP 规范放进 isError 结果，而不是 JSON-RPC error
                    rpcResult(request.id, buildJsonObject {
                        putJsonArray("content") {
                            add(buildJsonObject {
                                put("type", "text")
                                put("text", "工具执行失败: ${e.message}")
                            })
                        }
                        put("isError", true)
                    })
                },
            )
    }

    private fun contentText(result: JsonObject): String =
        runCatching {
            result["content"]?.jsonArray?.firstOrNull()?.jsonObject?.get("text")?.jsonPrimitive?.content
        }.getOrNull().orEmpty()

    /** 当前注册的工具数量（给 /health 等展示用）。 */
    fun toolCount(): Int = registry.tools().size

    companion object {
        const val PROTOCOL_VERSION = "2024-11-05"
        val SUPPORTED_VERSIONS = listOf("2024-11-05", "2025-03-26", "2025-06-18")
    }
}

data class ServerIdentity(val name: String, val version: String)
