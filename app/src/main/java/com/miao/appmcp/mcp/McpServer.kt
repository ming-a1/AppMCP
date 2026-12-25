package com.miao.appmcp.mcp

import com.miao.appmcp.util.LogStore
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.ApplicationEngine
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.cors.routing.CORS
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.UUID

/** 简单鉴权：token 为空表示局域网开放；否则要求 Bearer 头或 ?token=。 */
class AuthGuard(@Volatile var token: String) {
    fun check(call: ApplicationCall): Boolean {
        if (token.isBlank()) return true
        val header = call.request.header(HttpHeaders.Authorization)
            ?.removePrefix("Bearer ")?.trim()
        val query = call.request.queryParameters["token"]
        return header == token || query == token
    }
}

/** 传统 SSE 会话：POST /messages 收到请求后，把应答推到这条 SSE 流上。 */
class SseSession(val id: String) {
    val queue = LinkedBlockingQueue<String>()
    val open = AtomicBoolean(true)
}

/**
 * MCP 服务器（Ktor CIO）。同一端口暴露三组入口：
 *  - POST /mcp                  Streamable HTTP（推荐；Claude Desktop / 官方 Inspector 新版）
 *  - GET  /sse + POST /messages 传统 SSE（Cursor / Cline / 老版客户端）
 *  - GET  /health               健康检查（无鉴权，浏览器可直接访问确认）
 */
class McpServer(
    private val port: Int,
    private val protocol: McpProtocol,
    private val auth: AuthGuard,
) {
    private var engine: ApplicationEngine? = null
    private val sseSessions = ConcurrentHashMap<String, SseSession>()

    fun start() {
        if (engine != null) return
        engine = embeddedServer(CIO, host = "0.0.0.0", port = port) { module() }
            .start(wait = false)
    }

    fun stop() {
        sseSessions.values.forEach {
            it.open.set(false)
            it.queue.offer(CLOSE_MARKER)
        }
        sseSessions.clear()
        engine?.stop(gracePeriodMillis = 500, timeoutMillis = 2000)
        engine = null
    }

    fun isRunning(): Boolean = engine != null

    // ------------------------------------------------------------------ routes

    private fun Application.module() {
        install(CORS) {
            anyHost()
            allowHeader(HttpHeaders.ContentType)
            allowHeader(HttpHeaders.Authorization)
            allowHeader("Mcp-Session-Id")
            allowHeader("Mcp-Protocol-Version")
            allowHeader("Last-Event-ID")
            allowNonSimpleContentTypes = true
        }

        routing {
            get("/health") {
                call.respondText(
                    "AppMCP MCP server OK | port=$port | tools=app_list,app_detail,app_search,storage_overview",
                    ContentType.Text.Plain,
                )
            }

            post("/mcp") {
                if (!auth.check(call)) return@post unauthorized(call)
                val body = call.receiveText()
                if (body.isBlank()) {
                    call.respondText(
                        errorJson(JsonRpcError.INVALID_REQUEST, "空请求体"),
                        ContentType.Application.Json,
                    )
                    return@post
                }
                val responses = withContext(Dispatchers.Default) { handleBatch(body) }
                when {
                    responses.isEmpty() ->
                        // 通知类请求：202 Accepted，无正文（符合规范）
                        call.respondText("", ContentType.Application.Json, HttpStatusCode.Accepted)
                    responses.size == 1 ->
                        call.respondText(
                            McpJson.encodeToString(JsonObject.serializer(), responses[0]),
                            ContentType.Application.Json,
                        )
                    else ->
                        call.respondText(
                            McpJson.encodeToString(JsonArray.serializer(), JsonArray(responses)),
                            ContentType.Application.Json,
                        )
                }
            }
            get("/mcp") {
                // 不提供服务器主动推送流：405 是 Streamable HTTP 规范允许的应答
                call.respondText("", ContentType.Application.Json, HttpStatusCode.MethodNotAllowed)
            }
            delete("/mcp") {
                call.respondText("", ContentType.Application.Json, HttpStatusCode.OK)
            }

            get("/sse") {
                if (!auth.check(call)) return@get unauthorized(call)
                val session = SseSession(UUID.randomUUID().toString().replace("-", "").take(16))
                sseSessions[session.id] = session
                LogStore.add("连接", "SSE 客户端已连接", "session ${session.id}")
                try {
                    call.respondTextWriter(contentType = ContentType.Text.EventStream) {
                        write("event: endpoint\ndata: /messages?sessionId=${session.id}\n\n")
                        flush()
                        while (session.open.get()) {
                            val msg = session.queue.poll(15, TimeUnit.SECONDS)
                            when {
                                msg == CLOSE_MARKER -> break
                                msg == null -> { write(": ping\n\n"); flush() }
                                else -> { write("event: message\ndata: $msg\n\n"); flush() }
                            }
                        }
                    }
                } finally {
                    session.open.set(false)
                    sseSessions.remove(session.id)
                    LogStore.add("连接", "SSE 连接已断开", "session ${session.id}")
                }
            }
            post("/messages") {
                if (!auth.check(call)) return@post unauthorized(call)
                val sessionId = call.request.queryParameters["sessionId"]
                    ?: return@post call.respondText(
                        errorJson(JsonRpcError.INVALID_REQUEST, "缺少 sessionId"),
                        ContentType.Application.Json, HttpStatusCode.BadRequest,
                    )
                val session = sseSessions[sessionId]
                    ?: return@post call.respondText(
                        errorJson(JsonRpcError.INVALID_REQUEST, "SSE 会话不存在或已关闭"),
                        ContentType.Application.Json, HttpStatusCode.NotFound,
                    )
                val body = call.receiveText()
                val responses = withContext(Dispatchers.Default) { handleBatch(body) }
                responses.forEach { resp ->
                    session.queue.offer(McpJson.encodeToString(JsonObject.serializer(), resp))
                }
                call.respondText("Accepted", ContentType.Text.Plain, HttpStatusCode.Accepted)
            }
        }
    }

    // ----------------------------------------------------------------- helpers

    /** 解析并处理单条或批量 JSON-RPC；通知类请求返回空列表。 */
    private fun handleBatch(body: String): List<JsonObject> {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) {
            return listOf(rpcError(null, JsonRpcError.INVALID_REQUEST, "空请求"))
        }
        val requests: List<JsonRpcRequest> = if (trimmed.startsWith("[")) {
            runCatching {
                McpJson.decodeFromString<List<JsonRpcRequest>>(trimmed)
            }.getOrElse {
                return listOf(rpcError(null, JsonRpcError.PARSE_ERROR, "批量请求解析失败: ${it.message}"))
            }
        } else {
            val single = parseRequest(trimmed)
                ?: return listOf(rpcError(null, JsonRpcError.PARSE_ERROR, "JSON 解析失败"))
            listOf(single)
        }
        if (requests.isEmpty()) {
            return listOf(rpcError(null, JsonRpcError.INVALID_REQUEST, "请求列表为空"))
        }
        return requests.mapNotNull { protocol.handle(it) }
    }

    private suspend fun unauthorized(call: ApplicationCall) {
        call.respondText(
            errorJson(
                JsonRpcError.INTERNAL_ERROR,
                "鉴权失败：请在 URL 追加 ?token=你的令牌，或携带 Authorization: Bearer 头",
            ),
            ContentType.Application.Json, HttpStatusCode.Unauthorized,
        )
    }

    private fun errorJson(code: Int, message: String): String =
        McpJson.encodeToString(JsonObject.serializer(), rpcError(null, code, message))

    private companion object {
        const val CLOSE_MARKER = "__close__"
    }
}
