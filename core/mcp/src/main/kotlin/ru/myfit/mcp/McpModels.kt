package ru.myfit.mcp

import org.json.JSONArray
import org.json.JSONObject

/**
 * Конфигурация MCP-сервера (порт McpServer из MyAssist; персист — таблица
 * `mcp_servers` ТЗ §4.9, не SharedPreferences донора).
 */
data class McpServer(
    /** Стабильный строковый id: у предзаполненных — человекочитаемый ("vkusvill"), у ручных — UUID. */
    val id: String,
    val name: String,
    val url: String,
    /** Plaintext только в памяти per-request; в БД — token_cipher (SecretCipher, enc:v1:). */
    val token: String = "",
    /** Логин Basic-авторизации; пусто — Bearer/OAuth по token. */
    val username: String = "",
    val enabled: Boolean = true,
    /**
     * Кэш tools/list (JSON-массив {name, description, inputSchema}); обновляется
     * кнопкой «Проверить» на экране MCP. Чат строит definitions() из кэша без сети.
     */
    val toolsCache: String = "",
    /** Схема заголовка Authorization при пустом username: `bearer` (default) или `oauth`. */
    val authScheme: String = "bearer",
    /**
     * Заголовок `MCP-Protocol-Version` для вызовов после initialize
     * (ТЗ §6.3: обязателен, иначе −32020). Дефолт схемы — 2025-03-26.
     */
    val protocolVersion: String = DEFAULT_PROTOCOL_VERSION,
    /**
     * Только чтение для чата: write-подобные инструменты отсекаются эвристикой
     * `looksWriteLike` плюс явный whitelist (см. McpChatTools.WRITE_WHITELIST).
     */
    val chatReadToolsOnly: Boolean = true,
    /** false — сервер полностью исключается из generic-моста `McpChatTools`. */
    val exposedToChat: Boolean = true,
) {
    /**
     * Токен в toString маскируется (ТЗ §4.9/§10): датаклассы попадают в логи и
     * отладочные печати — открытый токен туда попасть не должен.
     */
    override fun toString(): String =
        "McpServer(id=$id, name=$name, url=$url, token=${maskToken(token)}, " +
            "username=$username, enabled=$enabled, authScheme=$authScheme, " +
            "protocolVersion=$protocolVersion, " +
            "chatReadToolsOnly=$chatReadToolsOnly, exposedToChat=$exposedToChat, " +
            "toolsCache=${toolsCache.length} chars)"

    companion object {
        /** Версия протокола из контракта ВкусВилла/DaData (ТЗ §6.3/§6.5). */
        const val DEFAULT_PROTOCOL_VERSION = "2025-03-26"
    }
}

/**
 * Маска токена для UI/логов/состояний (ТЗ §10): первые 4 символа + «…»;
 * пустой токен — явное «не задан».
 */
fun maskToken(token: String): String =
    if (token.isBlank()) "не задан" else token.take(4) + "…"

/** Заголовок Authorization по схеме: oauth → «OAuth», иначе «Bearer». */
fun authHeader(scheme: String): String =
    if (scheme.equals("oauth", ignoreCase = true)) "OAuth" else "Bearer"

/**
 * Латинская короткая имя сервера для префиксов инструментов (`mcp_<slug>_<tool>`):
 * имена tools OpenAI-совместимого протокола ограничены [A-Za-z0-9_-].
 * Кириллическое имя даёт пустую основу — тогда хвост идентификатора.
 */
fun McpServer.slug(): String {
    val base = name.lowercase()
        .replace(Regex("[^a-z0-9]+"), "_")
        .trim('_')
    return if (base.isBlank()) {
        "srv" + id.filter { it.isLetterOrDigit() }.lowercase().take(6)
    } else {
        base.take(24)
    }
}

/** Полное имя инструмента чата для инструмента MCP-сервера (≤64 символа, ТЗ §7.3). */
fun McpServer.qualifiedToolName(toolName: String): String =
    ("mcp_" + slug() + "_" + toolName.lowercase().replace(Regex("[^a-z0-9_]+"), "_"))
        .trim('_')
        .take(64)

data class McpTool(
    val serverId: String,
    val name: String,
    val description: String,
    val inputSchema: JSONObject?,
)

fun McpServer.toJson(): JSONObject = JSONObject().apply {
    put("id", id)
    put("name", name)
    put("url", url)
    put("token", token)
    put("username", username)
    put("enabled", enabled)
    put("tools_cache", toolsCache)
    put("auth_scheme", authScheme)
    put("protocol_version", protocolVersion)
    put("chat_read_tools_only", chatReadToolsOnly)
    put("exposed_to_chat", exposedToChat)
}

/** Default-ы новых полей сохраняют совместимость с ранее сохранённым JSON. */
fun JSONObject.toMcpServer(): McpServer = McpServer(
    id = optString("id"),
    name = optString("name"),
    url = optString("url"),
    token = optString("token"),
    username = optString("username"),
    enabled = optBoolean("enabled", true),
    toolsCache = optString("tools_cache"),
    authScheme = optString("auth_scheme", "bearer").ifBlank { "bearer" },
    protocolVersion = optString("protocol_version", McpServer.DEFAULT_PROTOCOL_VERSION)
        .ifBlank { McpServer.DEFAULT_PROTOCOL_VERSION },
    chatReadToolsOnly = optBoolean("chat_read_tools_only", true),
    exposedToChat = optBoolean("exposed_to_chat", true),
)

fun JSONArray.toStringList(): List<String> = buildList {
    for (index in 0 until length()) add(optString(index))
}
