package com.miao.appmcp.mcp

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** JSON-RPC 2.0 请求（客户端 -> 服务器）。 */
@Serializable
data class JsonRpcRequest(
    val jsonrpc: String = "2.0",
    val id: JsonElement? = null,
    val method: String,
    val params: JsonObject? = null,
)

/** JSON-RPC 2.0 错误码。 */
object JsonRpcError {
    const val PARSE_ERROR = -32700
    const val INVALID_REQUEST = -32600
    const val METHOD_NOT_FOUND = -32601
    const val INVALID_PARAMS = -32602
    const val INTERNAL_ERROR = -32603
}

/** 协议层 JSON 解析器：忽略未知字段，兼容各客户端。 */
val McpJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    isLenient = true
    classDiscriminator = "type"
}

/** 构造成功响应。 */
fun rpcResult(id: JsonElement?, result: JsonObject): JsonObject = buildJsonObject {
    put("jsonrpc", "2.0")
    id?.let { put("id", it) }
    put("result", result)
}

/** 构造错误响应。 */
fun rpcError(id: JsonElement?, code: Int, message: String): JsonObject = buildJsonObject {
    put("jsonrpc", "2.0")
    id?.let { put("id", it) }
    put("error", buildJsonObject {
        put("code", code)
        put("message", message)
    })
}

/** 从请求 params 里取字符串参数。 */
fun JsonObject.stringParam(key: String): String? {
    val v = this[key] ?: return null
    return runCatching { v.jsonPrimitive.content }.getOrNull()
}

/** 从请求 params 里取整数参数。 */
fun JsonObject.intParam(key: String): Int? {
    val v = this[key] ?: return null
    return runCatching { v.jsonPrimitive.intOrNull }.getOrNull()
}

/** 解析一行 JSON-RPC 请求；失败返回 null。 */
fun parseRequest(line: String): JsonRpcRequest? = runCatching {
    McpJson.decodeFromString(JsonRpcRequest.serializer(), line)
}.getOrNull()
