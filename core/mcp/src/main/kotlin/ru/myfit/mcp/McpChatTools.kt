package ru.myfit.mcp

import org.json.JSONArray
import org.json.JSONObject

/**
 * Мост MCP-серверов в цикл инструментов чата (порт McpChatTools из MyAssist):
 * инструменты включённых серверов становятся доступны модели под именами
 * `mcp_<slug>_<инструмент>` (≤64 символов), вызовы маршрутизируются обратно
 * в [McpClient] (ТЗ §7.3).
 *
 * Описания берутся из кэша `tools_cache` (обновляется на экране MCP): definitions()
 * вызывается на каждое сообщение и не должен делать сеть.
 *
 * Read-only фильтр (ТЗ §6.3/§7.3, заморожено v1.1): по умолчанию чат-тулы —
 * только чтение; write-подобные отсекаются эвристикой [looksWriteLike].
 * Яственное исключение-whitelist корзины ВкусВилла УБРАН (решение владельца
 * 13.12: корзина вырезана из продукта, ВкусВилл — только справочник) — набор
 * пуст, но механизм оставлен для будущих write-тулов BYO-серверов.
 */
class McpChatTools(
    servers: () -> List<McpServer>,
    private val rateLimiter: TokenBucketRateLimiter? = null,
) {

    // Флаг включённости проверяем здесь, а не на входе: выключенный сервер
    // не должен «протекать» в чат ни через одно из трёх обращений.
    // exposedToChat=false — сервер исключается из generic-моста.
    private val enabledServers: () -> List<McpServer> =
        { servers().filter { it.enabled && it.exposedToChat } }

    /** Допустим ли инструмент сервера в чат. */
    private fun isToolAllowed(server: McpServer, toolName: String, description: String): Boolean {
        // Явное write-исключение (whitelist пуст с 13.12 — корзина вырезана):
        // набор точных имён разрешён даже когда chatReadToolsOnly=true.
        if (toolName in WRITE_WHITELIST) return true
        return !server.chatReadToolsOnly || !looksWriteLike(toolName, description)
    }

    /** Инструменты сервера из кэша; пустой список, если кэш не обновлён. */
    private fun cachedTools(server: McpServer): List<Pair<String, JSONObject>> {
        if (server.toolsCache.isBlank()) return emptyList()
        val array = runCatching { JSONArray(server.toolsCache) }.getOrNull() ?: return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val name = item.optString("name")
                if (name.isBlank()) continue
                add(name to item)
            }
        }
    }

    /** Описания для OpenAI-совместимого `tools`. */
    fun definitions(): JSONArray = JSONArray().apply {
        val seen = HashSet<String>()
        enabledServers().forEach { server ->
            cachedTools(server).forEach { (toolName, item) ->
                val description = item.optString("description")
                    .ifBlank { "Инструмент MCP-сервера ${server.name}" }
                if (!isToolAllowed(server, toolName, description)) return@forEach
                val qualified = server.qualifiedToolName(toolName)
                // Два сервера с одинаковым слагом не должны удваивать имя.
                if (!seen.add(qualified)) return@forEach
                val schema = item.optJSONObject("inputSchema")
                    ?: JSONObject().put("type", "object")
                put(
                    JSONObject()
                        .put("type", "function")
                        .put(
                            "function",
                            JSONObject()
                                .put("name", qualified)
                                .put("description", "[${server.name}] $description")
                                .put("parameters", schema),
                        ),
                )
            }
        }
    }

    /** Есть ли вообще кэшированные инструменты (для сообщения «не настроено»). */
    fun hasTools(): Boolean = enabledServers().any { cachedTools(it).isNotEmpty() }

    suspend fun execute(qualifiedName: String, arguments: JSONObject): String {
        MfMcpLog.i("McpBridge", "вызов $qualifiedName args=${arguments}")
        for (server in enabledServers()) {
            val matched = cachedTools(server)
                .firstOrNull { server.qualifiedToolName(it.first) == qualifiedName } ?: continue
            // Страховка: write/вне-белого-списка инструмент недоступен, даже если
            // модель угадала имя.
            if (!isToolAllowed(server, matched.first, matched.second.optString("description"))) {
                return "Инструмент $qualifiedName отклонён: MCP в чате работает только на чтение."
            }
            // Токен-бакет (ВкусВилл 60/мин) — перед сетевым вызовом сервера.
            rateLimiter?.acquire()
            val client = McpClient(server)
            client.initialize().getOrElse { error ->
                MfMcpLog.w("McpBridge", "initialize failed server=${server.name}: ${error.message}")
                return "Ошибка MCP-сервера «${server.name}»: ${error.message}"
            }
            return client.callTool(matched.first, arguments).fold(
                onSuccess = { text ->
                    MfMcpLog.i("McpBridge", "ответ $qualifiedName: ${text.length} симв.")
                    text
                },
                onFailure = { error ->
                    MfMcpLog.w("McpBridge", "callTool failed $qualifiedName: ${error.message}")
                    "Ошибка MCP-сервера «${server.name}»: ${error.message}"
                },
            )
        }
        MfMcpLog.w("McpBridge", "не найден сервер для $qualifiedName")
        return "Инструмент $qualifiedName не найден: обновите список инструментов " +
            "сервера кнопкой «Проверить» в разделе «MCP-серверы»."
    }

    companion object {
        /** Только чтение: серверные write-инструменты в чат не выставляются. */
        private val WRITE_MARKERS = listOf(
            "send", "create", "delete", "remove", "update", "write", "post",
            "отправ", "создат", "удал", "измен", "запис",
        )

        /**
         * Явные write-исключения (набор из ТЗ, а НЕ общий write-пропуск).
         * Пуст с 13.12.2026: корзина ВкусВилла вырезана из продукта (решение
         * владельца), иных write-тулов в контракте нет. Механизм оставлен для
         * будущих BYO-серверов. Совпадение — по точному имени инструмента.
         */
        val WRITE_WHITELIST: Set<String> = emptySet()

        /**
         * Признак побочного эффекта по имени и описанию инструмента.
         * ВкусВилл/DaData в основном read-only; фильтр — страховка на будущие серверы.
         */
        fun looksWriteLike(name: String, description: String): Boolean {
            val haystack = (name + " " + description).lowercase()
            return WRITE_MARKERS.any { haystack.contains(it) }
        }
    }
}
