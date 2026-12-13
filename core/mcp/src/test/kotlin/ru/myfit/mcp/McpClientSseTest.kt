package ru.myfit.mcp

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Транспорт MCP без сети: SSE-строки «event: message / data: {...}»
 * и чистый JSON разбираются одинаково; structuredContent приоритетнее
 * content[0].text; isError -> failure (порт McpClientSseTest).
 */
class McpClientSseTest {

    @Test
    fun `sse data_строка парсится как чистый json`() {
        val sse = "event: message\r\ndata: {\"jsonrpc\":\"2.0\",\"id\":1,\"result\":{\"serverInfo\":{\"name\":\"demo\"}}}\r\n\r\n"
        val json = parseMcpBody(sse)
        assertEquals("demo", json.getJSONObject("result").getJSONObject("serverInfo").getString("name"))
    }

    @Test
    fun `чистый json парсится без изменений`() {
        val json = parseMcpBody("{\"result\":{\"ok\":true}}")
        assertTrue(json.getJSONObject("result").getBoolean("ok"))
    }

    @Test
    fun `из нескольких data_сообщений берётся последнее с result`() {
        val sse = """
            data: {"jsonrpc":"2.0","id":1,"result":{"step":1}}
            data: {"jsonrpc":"2.0","id":1,"result":{"step":2}}
        """.trimIndent()
        assertEquals(2, parseMcpBody(sse).getJSONObject("result").getInt("step"))
    }

    @Test
    fun `structuredContent приоритетнее content_текста`() {
        val result = JSONObject()
            .put("content", JSONArray().put(JSONObject().put("type", "text").put("text", "PLAIN")))
            .put("structuredContent", JSONObject().put("chats", JSONArray()))
        val read = readToolCallResult(result)
        assertTrue(read.contains("\"chats\""))
    }

    @Test
    fun `без structuredContent работает фолбэк content_текста`() {
        val result = JSONObject()
            .put("content", JSONArray().put(JSONObject().put("type", "text").put("text", "ТЕКСТ")))
        assertEquals("ТЕКСТ", readToolCallResult(result))
    }

    @Test
    fun `isError даёт failure с текстом ответа`() {
        val result = JSONObject()
            .put("isError", true)
            .put("content", JSONArray().put(JSONObject().put("type", "text").put("text", "Слишком часто")))
        val error = assertThrows(McpToolException::class.java) { readToolCallResult(result) }
        assertTrue(error.message!!.contains("часто"))
    }

    @Test
    fun `заголовок oauth и bearer резолвятся по authScheme`() {
        assertEquals("OAuth", authHeader("oauth"))
        assertEquals("OAuth", authHeader("OAUTH"))
        assertEquals("Bearer", authHeader("bearer"))
        assertEquals("Bearer", authHeader(""))
    }

    @Test
    fun `сериализация сервера сохраняет новые поля и совместима со старым json`() {
        val server = McpServer(
            id = "demo-mcp", name = "Демо сервер",
            url = "https://example.net/v1/demo/mcp",
            token = "y0tok", authScheme = "oauth",
            chatReadToolsOnly = true, exposedToChat = false,
        )
        assertEquals(server, server.toJson().toMcpServer())
        // Старый JSON без новых полей — дефолты bearer/true/true + версия протокола.
        val legacy = JSONObject()
            .put("id", "a").put("name", "n").put("url", "u").put("token", "t")
        val restored = legacy.toMcpServer()
        assertEquals("bearer", restored.authScheme)
        assertTrue(restored.exposedToChat)
        assertTrue(restored.chatReadToolsOnly)
        assertEquals("2025-03-26", restored.protocolVersion)
    }

    @Test
    fun `generic_мост отдаёт только read_инструменты exposed_сервера`() {
        val cache = JSONArray()
        listOf(
            "list_items", "search_items", "get_item",
            "create_item", "update_item", "remove_item",
        ).forEach { toolName ->
            cache.put(JSONObject().put("name", toolName).put("description", "Демо $toolName"))
        }
        val demo = McpServer(
            id = "demo-mcp", name = "Демо", url = "https://example.net/v1/demo/mcp",
            authScheme = "oauth", exposedToChat = true,
            toolsCache = cache.toString(),
        )
        val bridge = McpChatTools(servers = { listOf(demo) })
        val names = (0 until bridge.definitions().length()).map {
            bridge.definitions().getJSONObject(it).getJSONObject("function").getString("name")
        }
        // write-инструменты в чат не выставляются, read — да.
        assertTrue(names.toString(), names.any { it.endsWith("list_items") })
        assertTrue(names.toString(), names.none { it.contains("create_item") })
        // exposedToChat=false -> generic-мост не отдаёт ничего.
        val hidden = McpChatTools(servers = { listOf(demo.copy(exposedToChat = false)) })
        assertEquals(0, hidden.definitions().length())
    }
}
