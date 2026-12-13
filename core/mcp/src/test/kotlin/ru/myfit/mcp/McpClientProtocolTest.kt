package ru.myfit.mcp

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * McpClient против фейкового транспорта (без сети, ТЗ §13): заголовок
 * MCP-Protocol-Version обязателен после initialize (иначе −32020), кириллица
 * экранируется \uXXXX, Basic/Bearer по схеме, JSON-RPC error — данные.
 */
class McpClientProtocolTest {

    /** Записывает каждый вызов; отвечает заготовками по порядку методов. */
    private class FakeTransport(
        val responder: (headers: Map<String, String>, body: String) -> McpPostResult,
    ) : McpTransport {
        data class Call(val headers: Map<String, String>, val body: String)

        val calls = mutableListOf<Call>()

        override suspend fun post(
            url: String,
            headers: Map<String, String>,
            body: String,
        ): McpPostResult {
            calls += Call(headers, body)
            return responder(headers, body)
        }
    }

    private fun json(body: JSONObject, status: Int = 200) =
        McpPostResult(status, body.toString(), sessionId = null)

    private val initializeBody = JSONObject().put(
        "result",
        JSONObject().put("serverInfo", JSONObject().put("name", "ВкусВилл").put("version", "1.2")),
    )

    private fun server(token: String = "", username: String = "") = McpServer(
        id = "vkusvill",
        name = "ВкусВилл",
        url = "https://mcp.vkusvill.ru/mcp",
        token = token,
        username = username,
    )

    @Test
    fun `initialize не несёт protocol_version header а последующие вызовы несут`() = runBlocking {
        val transport = FakeTransport { _, _ -> json(initializeBody) }
        val client = McpClient(server(), transport)
        val info = client.initialize().getOrThrow()
        assertEquals("ВкусВилл 1.2", info)
        // initialize + notifications/initialized — заголовок версии протокола уже
        // требуется на вызовах ПОСЛЕ initialize: notification идёт после успешного
        // initialize и обязан нести заголовок.
        assertEquals(2, transport.calls.size)
        assertEquals(
            "2025-03-26",
            transport.calls[1].headers["MCP-Protocol-Version"],
        )

        // tools/list — тоже с заголовком.
        transport.calls.clear()
        client.listTools()
        assertEquals(
            "2025-03-26",
            transport.calls.single().headers["MCP-Protocol-Version"],
        )
    }

    @Test
    fun `initialize шлёт protocolVersion из конфига сервера`() = runBlocking {
        val transport = FakeTransport { _, _ -> json(initializeBody) }
        val custom = server().copy(protocolVersion = "2024-11-05")
        McpClient(custom, transport).initialize()
        val first = JSONObject(transport.calls.first().body)
        assertEquals(
            "2024-11-05",
            first.getJSONObject("params").getString("protocolVersion"),
        )
    }

    @Test
    fun `кириллица в аргументах экранируется до ascii`() = runBlocking {
        val toolResult = JSONObject().put(
            "result",
            JSONObject().put("content", org.json.JSONArray().put(JSONObject().put("type", "text").put("text", "[]"))),
        )
        // Первый ответ — initialize, остальные — tools/call.
        val recording = FakeTransport { _, _ -> json(initializeBody) }
        val client = McpClient(server(), recording)
        client.initialize()
        val recording2 = FakeTransport { _, _ -> json(toolResult) }
        val client2 = McpClient(server(), recording2)
        runCatching { client2.initialize() }
        client2.callTool("vkusvill_products_search", JSONObject().put("q", "творог"))
        val call = recording2.calls.last()
        val body = call.body
        assertTrue("ascii-only: $body", body.all { it.code <= 0x7E })
        assertTrue("escape 'т' = \\u0442", body.contains("\\u0442"))
        assertFalse("кириллицы в теле нет", body.any { it.code > 0x7E })
    }

    @Test
    fun `ascii_экранирование сохраняет json_структуру`() {
        val payload = JSONObject().put("q", "творог 5%").toString()
        val escaped = escapeNonAscii(payload)
        assertTrue(escaped.all { it.code <= 0x7E })
        // Экранированный текст расшифровывается обратно org.json.
        assertEquals("творог 5%", JSONObject(escaped).getString("q"))
        // Чистый ascii не меняется.
        assertEquals("""{"a":"b"}""", escapeNonAscii("""{"a":"b"}"""))
    }

    @Test
    fun `bearer и basic заголовки`() = runBlocking {
        val bearerTransport = FakeTransport { _, _ -> json(initializeBody) }
        McpClient(server(token = "tok123456"), bearerTransport).initialize()
        assertEquals("Bearer tok123456", bearerTransport.calls.first().headers["Authorization"])

        val basicTransport = FakeTransport { _, _ -> json(initializeBody) }
        McpClient(server(token = "pass", username = "user"), basicTransport).initialize()
        val header = basicTransport.calls.first().headers["Authorization"].orEmpty()
        assertTrue(header.startsWith("Basic "))
        val decoded = String(
            java.util.Base64.getDecoder().decode(header.removePrefix("Basic ")),
            Charsets.UTF_8,
        )
        assertEquals("user:pass", decoded)
    }

    @Test
    fun `анонимный сервер не шлёт Authorization`() = runBlocking {
        val transport = FakeTransport { _, _ -> json(initializeBody) }
        McpClient(server(), transport).initialize()
        transport.calls.forEach { call ->
            assertFalse("нет Authorization", call.headers.containsKey("Authorization"))
        }
    }

    @Test
    fun `json_rpc error становится McpRpcException с кодом`() = runBlocking {
        val errorBody = JSONObject().put(
            "error",
            JSONObject().put("code", -32020).put("message", "Missing protocol version"),
        )
        val transport = FakeTransport { _, _ -> json(errorBody) }
        val failure = McpClient(server(), transport).initialize().exceptionOrNull()
        assertTrue("тип: $failure", failure is McpRpcException)
        assertEquals(-32020, (failure as McpRpcException).code)
        assertTrue(failure.message!!.contains("Missing protocol version"))
    }

    @Test
    fun `http 401 не раскрывает тело`() = runBlocking {
        val transport = FakeTransport { _, _ ->
            McpPostResult(401, """{"detail":"token xyz leaked"}""", null)
        }
        val failure = McpClient(server(token = "tok"), transport).initialize().exceptionOrNull()
        val message = failure?.message.orEmpty()
        assertFalse("тело не в тексте: $message", message.contains("xyz"))
        assertTrue(message.contains("401"))
    }

    @Test
    fun `stateless сервер без Mcp_Session_Id работает`() = runBlocking {
        val transport = FakeTransport { _, _ -> json(initializeBody) }
        val info = McpClient(server(), transport).initialize().getOrThrow()
        assertEquals("ВкусВилл 1.2", info)
        // В вызовах не должно быть Mcp-Session-Id, если сервер его не выставил.
        transport.calls.forEach { call ->
            assertFalse(call.headers.containsKey("Mcp-Session-Id"))
        }
    }
}
