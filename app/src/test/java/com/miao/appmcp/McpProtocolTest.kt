package com.miao.appmcp

import com.miao.appmcp.mcp.JsonRpcError
import com.miao.appmcp.mcp.JsonRpcRequest
import com.miao.appmcp.mcp.McpProtocol
import com.miao.appmcp.mcp.McpTool
import com.miao.appmcp.mcp.ServerIdentity
import com.miao.appmcp.mcp.ToolRegistry
import com.miao.appmcp.mcp.parseRequest
import com.miao.appmcp.mcp.rpcError
import com.miao.appmcp.mcp.rpcResult
import com.miao.appmcp.mcp.stringParam
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class McpProtocolTest {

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

    private val protocol = McpProtocol(
        serverInfo = ServerIdentity("test-server", "0.1"),
        registry = ToolRegistry(listOf(echoTool)),
    )

    private fun call(request: JsonRpcRequest): JsonObject? = runBlocking { protocol.handle(request) }

    @Test
    fun `initialize returns server info and capabilities`() {
        val resp = call(JsonRpcRequest(id = JsonPrimitive(1), method = "initialize"))
        assertNotNull(resp)
        val result = resp!!["result"]!!.jsonObject
        assertEquals(McpProtocol.PROTOCOL_VERSION, result["protocolVersion"]!!.jsonPrimitive.content)
        assertEquals("test-server", result["serverInfo"]!!.jsonObject["name"]!!.jsonPrimitive.content)
        assertTrue(result["capabilities"]!!.jsonObject.containsKey("tools"))
        assertEquals(JsonPrimitive(1), resp["id"])
    }

    @Test
    fun `tools list exposes registered tools`() {
        val resp = call(JsonRpcRequest(id = JsonPrimitive("abc"), method = "tools/list"))
        val tools = resp!!["result"]!!.jsonObject["tools"]!!.jsonArray
        assertEquals(1, tools.size)
        assertEquals("echo", tools[0].jsonObject["name"]!!.jsonPrimitive.content)
        assertEquals("回显输入", tools[0].jsonObject["description"]!!.jsonPrimitive.content)
        assertTrue(tools[0].jsonObject.containsKey("inputSchema"))
    }

    @Test
    fun `tools call returns content`() {
        val resp = call(
            JsonRpcRequest(
                id = JsonPrimitive(2),
                method = "tools/call",
                params = buildJsonObject {
                    put("name", "echo")
                    put("arguments", buildJsonObject { put("msg", "喵！") })
                },
            ),
        )
        val content = resp!!["result"]!!.jsonObject["content"]!!.jsonArray
        assertEquals("text", content[0].jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals("喵！", content[0].jsonObject["text"]!!.jsonPrimitive.content)
    }

    @Test
    fun `unknown tool returns invalid params error`() {
        val resp = call(
            JsonRpcRequest(
                id = JsonPrimitive(3),
                method = "tools/call",
                params = buildJsonObject { put("name", "no_such_tool") },
            ),
        )
        val error = resp!!["error"]!!.jsonObject
        assertEquals(JsonRpcError.INVALID_PARAMS, error["code"]!!.jsonPrimitive.content.toInt())
    }

    @Test
    fun `unknown method returns method not found`() {
        val resp = call(JsonRpcRequest(id = JsonPrimitive(4), method = "nope/nope"))
        val error = resp!!["error"]!!.jsonObject
        assertEquals(JsonRpcError.METHOD_NOT_FOUND, error["code"]!!.jsonPrimitive.content.toInt())
    }

    @Test
    fun `notification gets no response`() {
        assertNull(call(JsonRpcRequest(id = null, method = "notifications/initialized")))
        assertNull(call(JsonRpcRequest(id = null, method = "initialized")))
    }

    @Test
    fun `unknown notification gets no response`() {
        assertNull(call(JsonRpcRequest(id = null, method = "nope/nope")))
        assertNull(call(JsonRpcRequest(id = null, method = "tools/call")))
    }

    @Test
    fun `ping returns empty result`() {
        val resp = call(JsonRpcRequest(id = JsonPrimitive(5), method = "ping"))
        assertTrue(resp!!["result"]!!.jsonObject.isEmpty())
    }

    @Test
    fun `initialize echoes supported protocol version`() {
        val resp = call(
            JsonRpcRequest(
                id = JsonPrimitive(6),
                method = "initialize",
                params = buildJsonObject { put("protocolVersion", "2025-03-26") },
            ),
        )
        val result = resp!!["result"]!!.jsonObject
        assertEquals("2025-03-26", result["protocolVersion"]!!.jsonPrimitive.content)
        assertTrue(result.containsKey("instructions"))

        val unknown = call(
            JsonRpcRequest(
                id = JsonPrimitive(7),
                method = "initialize",
                params = buildJsonObject { put("protocolVersion", "1999-01-01") },
            ),
        )
        assertEquals(
            McpProtocol.PROTOCOL_VERSION,
            unknown!!["result"]!!.jsonObject["protocolVersion"]!!.jsonPrimitive.content,
        )
    }

    @Test
    fun `parse request roundtrip and error helpers`() {
        val req = parseRequest("""{"jsonrpc":"2.0","id":7,"method":"tools/list"}""")
        assertNotNull(req)
        assertEquals("tools/list", req!!.method)
        assertNull(parseRequest("not json"))

        val err = rpcError(JsonPrimitive(7), JsonRpcError.PARSE_ERROR, "bad")
        assertEquals(-32700, err["error"]!!.jsonObject["code"]!!.jsonPrimitive.content.toInt())
        assertEquals(JsonPrimitive(7), err["id"])

        val ok = rpcResult(JsonNull, JsonObject(emptyMap()))
        assertTrue(ok.containsKey("result"))
        assertEquals(JsonNull, ok["id"])
    }
}
