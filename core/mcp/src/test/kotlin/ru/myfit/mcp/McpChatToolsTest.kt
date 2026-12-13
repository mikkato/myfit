package ru.myfit.mcp

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Логика моста MCP→чат: имена инструментов, кэш описаний, фильтр побочных
 * эффектов и пустой write-whitelist (корзина ВкусВилла вырезана 13.12). Сеть здесь не
 * участвует — execute() проверяется на устройстве (порт McpChatToolsTest).
 */
class McpChatToolsTest {

    private fun server(
        id: String = "11111111-2222-3333-4444-555555555555",
        name: String = "1С ERP (RSV)",
        username: String = "reader",
        token: String = "secret",
        enabled: Boolean = true,
        chatReadToolsOnly: Boolean = true,
        tools: List<Pair<String, String>> = listOf(
            "query" to "Чтение данных одной таблицы",
            "execute_query" to "Выполнение готового запроса на языке 1С",
            "reveal" to "Расшифровка анонимизации: заменяет токены реальными значениями",
        ),
    ): McpServer {
        val cache = JSONArray()
        tools.forEach { (toolName, description) ->
            cache.put(
                JSONObject()
                    .put("name", toolName)
                    .put("description", description)
                    .put("inputSchema", JSONObject().put("type", "object")),
            )
        }
        return McpServer(
            id = id,
            name = name,
            url = "https://example.invalid/mcp",
            token = token,
            username = username,
            enabled = enabled,
            chatReadToolsOnly = chatReadToolsOnly,
            toolsCache = cache.toString(),
        )
    }

    @Test
    fun `slug латиницей и fallback для кириллицы`() {
        assertEquals("1_erp_rsv", server(name = "1С ERP (RSV)").slug())
        val cyrillic = McpServer("abcdef01-2345", "Склад", "u")
        assertEquals("srvabcdef", cyrillic.slug())
    }

    @Test
    fun `qualified name — только допустимые символы и не длиннее 64`() {
        val s = server()
        val qualified = s.qualifiedToolName("Execute_Query")
        assertTrue(qualified.matches(Regex("[A-Za-z0-9_-]{1,64}")))
        assertTrue(qualified.startsWith("mcp_"))
        assertTrue(qualified.endsWith("execute_query"))
    }

    @Test
    fun `qualified имя очень длинного инструмента усекается до 64`() {
        val s = server(name = "Очень длинное имя сервера для проверки")
        val qualified = s.qualifiedToolName("a".repeat(100))
        assertEquals(64, qualified.length)
        assertTrue(qualified.matches(Regex("[A-Za-z0-9_-]{64}")))
    }

    @Test
    fun `definitions отдаёт read_инструменты с префиксом сервера`() {
        val tools = McpChatTools(servers = { listOf(server()) })
        val definitions = tools.definitions()
        val names = (0 until definitions.length())
            .map { definitions.getJSONObject(it).getJSONObject("function").getString("name") }
        assertEquals(
            listOf("mcp_1_erp_rsv_query", "mcp_1_erp_rsv_execute_query", "mcp_1_erp_rsv_reveal"),
            names,
        )
    }

    @Test
    fun `write_подобные инструменты не выставляются`() {
        val s = server(
            tools = listOf(
                "query" to "чтение",
                "send_letter" to "отправка письма",
                "doc_create" to "Создание документа",
            ),
        )
        val tools = McpChatTools(servers = { listOf(s) })
        val names = (0 until tools.definitions().length())
            .map { tools.definitions().getJSONObject(it).getJSONObject("function").getString("name") }
        assertEquals(listOf("mcp_1_erp_rsv_query"), names)
        assertTrue(McpChatTools.looksWriteLike("mail_send", ""))
        assertTrue(McpChatTools.looksWriteLike("anything", "всегда подтверждение отправки"))
        assertFalse(McpChatTools.looksWriteLike("query", "чтение данных"))
        // Кириллические маркеры (порт донора): «создат…», «удал…».
        assertTrue(McpChatTools.looksWriteLike("что-угодно", "удаление записей"))
    }

    @Test
    fun `v1_1_корзина ВкусВилла вырезана — whitelist пуст, write_подобное отсекается`() {
        // Решение владельца 13.12.2026: корзина убрана из продукта, WRITE_WHITELIST
        // пуст — vkusvill_cart_link_create («create» — write-подобно) отсекается
        // read-фильтром, как и прочий write.
        val vv = server(
            name = "ВкусВилл",
            tools = listOf(
                "vkusvill_products_search" to "Поиск товаров, КБЖУ в properties",
                "vkusvill_cart_link_create" to "Создание ссылки на корзину (до 100 позиций)",
                "vkusvill_cart_clear" to "Удаление всех позиций корзины",
            ),
        )
        val tools = McpChatTools(servers = { listOf(vv) })
        val names = (0 until tools.definitions().length())
            .map { tools.definitions().getJSONObject(it).getJSONObject("function").getString("name") }
        assertTrue("поиск есть", names.any { it.endsWith("vkusvill_products_search") })
        assertTrue("корзина отсечена (whitelist пуст)", names.none { it.contains("cart_link_create") })
        assertTrue("прочий create остаётся отсечён", names.none { it.contains("cart_clear") })
        assertTrue(McpChatTools.WRITE_WHITELIST.isEmpty())
    }

    @Test
    fun `выключенный сервер и пустой кэш не дают инструментов`() {
        val disabled = McpChatTools(servers = { listOf(server(enabled = false)) })
        assertFalse(disabled.hasTools())
        assertEquals(0, disabled.definitions().length())
        val noCache = McpChatTools(
            servers = { listOf(server(tools = emptyList()).copy(toolsCache = "")) },
        )
        assertFalse(noCache.hasTools())
    }

    @Test
    fun `сериализация сервера сохраняет логин и кэш`() {
        val original = server()
        val restored = original.toJson().toMcpServer()
        assertEquals(original, restored)
    }

    @Test
    fun `toString маскирует токен`() {
        val s = server(token = "secret-token-value")
        val printed = s.toString()
        assertTrue("маска: $printed", printed.contains("secr…"))
        assertFalse("ключа нет", printed.contains("secret-token-value"))
        // Пустой токен — явное «не задан».
        assertTrue(server(token = "").toString().contains("не задан"))
    }
}
