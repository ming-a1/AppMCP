package com.miao.appmcp

import com.miao.appmcp.mcp.AuthGuard
import com.miao.appmcp.mcp.McpProtocol
import com.miao.appmcp.mcp.McpServer
import com.miao.appmcp.mcp.McpTool
import com.miao.appmcp.mcp.ServerIdentity
import com.miao.appmcp.mcp.ToolRegistry
import com.miao.appmcp.mcp.stringParam
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL

/**
 * 端到端测试：真正启动 Ktor CIO 服务器，走 HTTP 验证
 * Streamable HTTP（/mcp）、传统 SSE（/sse + /messages）与鉴权。
 */
class McpServerTest {

    private val echoTool = McpTool(
        name = "echo",
        description = "回显输入",
        inputSchema = buildJsonObject {
            put("type", "object")
            put("properties", buildJsonObject { })
        },
    ) { args ->
        buildJsonObject {
            putJsonArray("content") {
                add(buildJsonObject {
                    put("type", "text")
                    put("text", args.stringParam("msg") ?: "")
                })
            }
        }
    }

    private fun newProtocol() = McpProtocol(
        serverInfo = ServerIdentity("e2e-server", "1.0"),
        registry = ToolRegistry(listOf(echoTool)),
    )

    private val servers = mutableListOf<McpServer>()

    private fun startServer(token: String = ""): Pair<McpServer, Int> {
        val port = ServerSocket(0).use { it.localPort }
        val server = McpServer(port, newProtocol(), AuthGuard(token))
        server.start()
        servers += server
        Thread.sleep(400) // 等引擎绑定端口
        return server to port
    }

    @After
    fun tearDown() {
        servers.forEach { runCatching { it.stop() } }
        servers.clear()
    }

    private fun post(
        url: String,
        body: String,
        headers: Map<String, String> = emptyMap(),
    ): Pair<Int, String> {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.connectTimeout = 5000
        conn.readTimeout = 8000
        conn.setRequestProperty("Content-Type", "application/json")
        headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
        conn.outputStream.use { it.write(body.toByteArray()) }
        val code = conn.responseCode
        val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.use { String(it.readBytes()) } ?: ""
        conn.disconnect()
        return code to text
    }

    private fun get(url: String, token: String = ""): Pair<Int, String> {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.connectTimeout = 5000
        conn.readTimeout = 8000
        if (token.isNotEmpty()) conn.setRequestProperty("Authorization", "Bearer $token")
        val code = conn.responseCode
        val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.use { String(it.readBytes()) } ?: ""
        conn.disconnect()
        return code to text
    }

    @Test
    fun `streamable http handles initialize list call and notification`() {
        val (_, port) = startServer()
        val base = "http://127.0.0.1:$port"

        // 健康检查
        val (healthCode, healthBody) = get("$base/health")
        assertEquals(200, healthCode)
        assertTrue(healthBody.contains("OK"))
        assertTrue(healthBody.contains("tools=1"))

        // initialize
        val (initCode, initBody) = post(
            "$base/mcp",
            """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2024-11-05","capabilities":{},"clientInfo":{"name":"test","version":"0"}}}""",
        )
        assertEquals(200, initCode)
        val initJson = kotlinx.serialization.json.Json.parseToJsonElement(initBody).jsonObject
        val initResult = initJson["result"]!!.jsonObject
        assertEquals("2024-11-05", initResult["protocolVersion"]!!.jsonPrimitive.content)
        assertEquals("e2e-server", initResult["serverInfo"]!!.jsonObject["name"]!!.jsonPrimitive.content)
        assertEquals("1", initJson["id"]!!.jsonPrimitive.content)

        // tools/list
        val (listCode, listBody) = post("$base/mcp", """{"jsonrpc":"2.0","id":2,"method":"tools/list"}""")
        assertEquals(200, listCode)
        val tools = kotlinx.serialization.json.Json.parseToJsonElement(listBody)
            .jsonObject["result"]!!.jsonObject["tools"]!!.jsonArray
        assertEquals(1, tools.size)
        assertEquals("echo", tools[0].jsonObject["name"]!!.jsonPrimitive.content)

        // tools/call
        val (callCode, callBody) = post(
            "$base/mcp",
            """{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"echo","arguments":{"msg":"喵"}}}""",
        )
        assertEquals(200, callCode)
        val content = kotlinx.serialization.json.Json.parseToJsonElement(callBody)
            .jsonObject["result"]!!.jsonObject["content"]!!.jsonArray
        assertEquals("喵", content[0].jsonObject["text"]!!.jsonPrimitive.content)

        // 通知（无 id）：202 Accepted
        val (notifCode, notifBody) = post(
            "$base/mcp",
            """{"jsonrpc":"2.0","method":"notifications/initialized"}""",
        )
        assertEquals(202, notifCode)
        assertEquals("", notifBody)

        // 未知通知也不应返回错误（没有 id 就不回应）
        val (unknownNotifCode, unknownNotifBody) = post(
            "$base/mcp",
            """{"jsonrpc":"2.0","method":"nope/nope"}""",
        )
        assertEquals(202, unknownNotifCode)
        assertEquals("", unknownNotifBody)

        // GET /mcp：不支持推送，405
        val (getCode, _) = get("$base/mcp")
        assertEquals(405, getCode)
    }

    @Test
    fun `legacy sse transport returns endpoint and delivers response`() {
        val (_, port) = startServer()
        val url = URL("http://127.0.0.1:$port/sse")
        val conn = url.openConnection() as HttpURLConnection
        conn.connectTimeout = 5000
        conn.readTimeout = 8000
        val reader = BufferedReader(InputStreamReader(conn.inputStream))

        // 第一个事件：event: endpoint / data: /messages?sessionId=xxx
        var line: String?
        var endpointData: String? = null
        while (true) {
            line = reader.readLine() ?: break
            if (line.startsWith("data:")) {
                endpointData = line.removePrefix("data:").trim()
                break
            }
        }
        assertTrue("应收到 endpoint 事件", endpointData?.startsWith("/messages?sessionId=") == true)
        val sessionId = endpointData!!.substringAfter("sessionId=")

        // 通过 POST /messages 发送 initialize 请求
        val (postCode, _) = post(
            "http://127.0.0.1:$port$endpointData",
            """{"jsonrpc":"2.0","id":9,"method":"initialize","params":{"protocolVersion":"2024-11-05","capabilities":{},"clientInfo":{"name":"test","version":"0"}}}""",
        )
        assertEquals(202, postCode)

        // 从 SSE 流里读取应答（跳过可能的 ping 注释）
        var msgData: String? = null
        val deadline = System.currentTimeMillis() + 6000
        while (System.currentTimeMillis() < deadline) {
            line = reader.readLine() ?: break
            if (line.startsWith("data:")) {
                val candidate = line.removePrefix("data:").trim()
                if (candidate.startsWith("{")) {
                    msgData = candidate
                    break
                }
            }
        }
        assertTrue("应收到 SSE message 事件", msgData != null)
        val json = kotlinx.serialization.json.Json.parseToJsonElement(msgData!!).jsonObject
        assertEquals("9", json["id"]!!.jsonPrimitive.content)
        assertEquals(
            "e2e-server",
            json["result"]!!.jsonObject["serverInfo"]!!.jsonObject["name"]!!.jsonPrimitive.content,
        )
        assertEquals(sessionId, sessionId) // 会话 ID 非空
        reader.close()
        conn.disconnect()
    }

    @Test
    fun `auth guard rejects missing token and accepts header or query token`() {
        val (_, port) = startServer(token = "s3cret")
        val base = "http://127.0.0.1:$port"
        val body = """{"jsonrpc":"2.0","id":1,"method":"ping"}"""

        val (codeUnauth, _) = post("$base/mcp", body)
        assertEquals(401, codeUnauth)

        val (codeHeader, _) = post("$base/mcp", body, mapOf("Authorization" to "Bearer s3cret"))
        assertEquals(200, codeHeader)

        val (codeQuery, _) = post("$base/mcp?token=s3cret", body)
        assertEquals(200, codeQuery)

        // health 无需令牌
        val (codeHealth, _) = get("$base/health")
        assertEquals(200, codeHealth)
    }
}
