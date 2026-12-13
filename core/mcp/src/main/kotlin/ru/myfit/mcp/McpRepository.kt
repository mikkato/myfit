package ru.myfit.mcp

import ru.myfit.nutrition.SqlGateway

/**
 * Хранилище MCP-серверов в таблице `mcp_servers` (ТЗ §4.9).
 *
 * ОТКЛОНЕНИЕ ОТ ДОНОРА: донор хранил серверы в SharedPreferences JSON; myfit
 * — таблица схемы V01 поверх [SqlGateway] (заморожено ТЗ §3.2). Токены — только
 * шифротекст SecretCipher с префиксом `enc:v1:` (ТЗ §10); plaintext живёт в
 * памяти per-request и в БД не кладётся никогда.
 *
 * Урок донора P1-2: сбой дешифровки НЕ отдаёт пустой токен и НЕ затирает
 * шифротекст; сбой шифрования при обновлении токена сохраняет прежний шифр.
 */
class McpRepository(
    private val gateway: SqlGateway,
    private val secrets: SecretStore = AndroidSecretStore,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {

    /** Шифротексты, которые не удалось расшифровать: id → исходный шифр (не теряем). */
    private val undecryptable = mutableMapOf<String, String>()

    companion object {
        /** URL предзаполненного ВкусВилла (в коде только новый, legacy не трогаем — ТЗ §6.3). */
        const val VKUSVILL_URL = "https://mcp.vkusvill.ru/mcp"
        const val DADATA_URL = "https://mcp.dadata.ru/mcp"
    }

    /** Список серверов; токены расшифровываются на выходе. */
    fun servers(): List<McpServer> =
        gateway.query(
            "SELECT id, name, url, token_cipher, username, auth_scheme, protocol_version, " +
                "enabled, chat_read_tools_only, exposed_to_chat, COALESCE(tools_cache,'') " +
                "FROM mcp_servers ORDER BY id",
        ).map { row -> rowToServer(row) }

    fun enabled(): List<McpServer> = servers().filter { it.enabled }

    /**
     * Предзаполнение пресетов (ТЗ §6.3/§6.5/§9): ВкусВилл — включён, анонимный,
     * read-only, exposed_to_chat=1; DaData — предзаполнена ВЫКЛЮЧЕННОЙ
     * («добавьте ключ DaData»). Идемпотентно по url.
     */
    fun prefillPresets() {
        if (!existsUrl(VKUSVILL_URL)) {
            insertRow(
                name = "ВкусВилл",
                url = VKUSVILL_URL,
                token = "",
                enabled = true,
                authScheme = "bearer",
            )
        }
        if (!existsUrl(DADATA_URL)) {
            insertRow(
                name = "DaData",
                url = DADATA_URL,
                token = "",
                enabled = false,
                authScheme = "bearer",
            )
        }
    }

    fun add(
        name: String,
        url: String,
        token: String,
        username: String = "",
        authScheme: String = "bearer",
        protocolVersion: String = McpServer.DEFAULT_PROTOCOL_VERSION,
        chatReadToolsOnly: Boolean = true,
        exposedToChat: Boolean = true,
    ): McpServer {
        val id = insertRow(
            name = name.ifBlank { url },
            url = url.trim(),
            token = token.trim(),
            enabled = true,
            authScheme = authScheme,
            username = username.trim(),
            protocolVersion = protocolVersion,
            chatReadToolsOnly = chatReadToolsOnly,
            exposedToChat = exposedToChat,
        )
        return servers().first { it.id == id }
    }

    private fun insertRow(
        name: String,
        url: String,
        token: String,
        enabled: Boolean,
        authScheme: String,
        username: String? = null,
        protocolVersion: String = McpServer.DEFAULT_PROTOCOL_VERSION,
        chatReadToolsOnly: Boolean = true,
        exposedToChat: Boolean = true,
    ): String {
        gateway.exec(
            "INSERT INTO mcp_servers (name, url, token_cipher, username, auth_scheme, " +
                "protocol_version, enabled, chat_read_tools_only, exposed_to_chat, " +
                "tools_cache, updated_at) VALUES (?,?,?,?,?,?,?,?,?,?,?)",
            listOf(
                name, url, encryptOrKeep(token), username?.ifBlank { null }, authScheme,
                protocolVersion, if (enabled) 1L else 0L,
                if (chatReadToolsOnly) 1L else 0L, if (exposedToChat) 1L else 0L,
                null, nowMs(),
            ),
        )
        return gateway.lastInsertRowId().toString()
    }

    /**
     * Полное обновление карточки сервера. Пустой [McpServer.token] при пустом
     * исходном токене = «токена нет»; сбой шифрования непустого токена —
     * прежний шифротекст остаётся в БД (plaintext не пишем, пустоту не пишем).
     */
    fun update(server: McpServer) {
        val previousCipher = cipherOf(server.id)
        val newCipher = encryptOrKeep(server.token)
        val storedCipher = when {
            // Токен не менялся и его не удалось расшифровать (Keystore-сбой):
            // шифротекст обязан остаться — пустоту не пишем никогда (P1-2).
            server.token.isBlank() && undecryptable.containsKey(server.id) -> previousCipher
            server.token.isBlank() -> null
            newCipher != null -> newCipher
            else -> previousCipher // сбой Keystore — держим прежний шифр
        }
        gateway.exec(
            "UPDATE mcp_servers SET name=?, url=?, token_cipher=?, username=?, auth_scheme=?, " +
                "protocol_version=?, enabled=?, chat_read_tools_only=?, exposed_to_chat=?, " +
                "updated_at=? WHERE id=?",
            listOf(
                server.name, server.url, storedCipher,
                server.username.ifBlank { null }, server.authScheme,
                server.protocolVersion,
                if (server.enabled) 1L else 0L,
                if (server.chatReadToolsOnly) 1L else 0L,
                if (server.exposedToChat) 1L else 0L,
                nowMs(), server.id.toLongOrNull() ?: 0L,
            ),
        )
        if (server.token.isNotBlank()) undecryptable.remove(server.id)
    }

    /** Кэш tools/list: чат строит описания инструментов без обращения к сети. */
    fun setToolsCache(id: String, cache: String) {
        gateway.exec(
            "UPDATE mcp_servers SET tools_cache=?, updated_at=? WHERE id=?",
            listOf(cache, nowMs(), id.toLongOrNull() ?: 0L),
        )
    }

    /** Обновление токена (шифруется; пустая строка — явная очистка). */
    fun setToken(id: String, token: String) {
        val stored = if (token.isBlank()) {
            // Явная очистка: если токен был нерасшифровуем, всё равно удаляем —
            // это осознанное действие пользователя через UI «Очистить».
            null
        } else {
            encryptOrKeep(token) ?: cipherOf(id) // сбой Keystore — прежний шифр
        }
        gateway.exec(
            "UPDATE mcp_servers SET token_cipher=?, updated_at=? WHERE id=?",
            listOf(stored, nowMs(), id.toLongOrNull() ?: 0L),
        )
        if (token.isNotBlank()) undecryptable.remove(id)
    }

    fun remove(id: String) {
        undecryptable.remove(id)
        gateway.exec("DELETE FROM mcp_servers WHERE id=?", listOf(id.toLongOrNull() ?: 0L))
    }

    fun setEnabled(id: String, enabled: Boolean) {
        gateway.exec(
            "UPDATE mcp_servers SET enabled=?, updated_at=? WHERE id=?",
            listOf(if (enabled) 1L else 0L, nowMs(), id.toLongOrNull() ?: 0L),
        )
    }

    // ── внутреннее ───────────────────────────────────────────────────────────

    private fun existsUrl(url: String): Boolean =
        gateway.query("SELECT 1 FROM mcp_servers WHERE url=?", listOf(url)).isNotEmpty()

    private fun cipherOf(id: String): String? =
        gateway.query(
            "SELECT token_cipher FROM mcp_servers WHERE id=?",
            listOf(id.toLongOrNull() ?: 0L),
        ).firstOrNull()?.firstOrNull() as? String

    private fun rowToServer(row: List<Any?>): McpServer {
        val id = (row[0] as Number).toString()
        val cipher = row[3] as? String
        val token = if (cipher.isNullOrBlank()) {
            undecryptable.remove(id)
            ""
        } else {
            val plain = secrets.decode(cipher)
            if (plain == null) {
                // Сбой Keystore: помним шифротекст, чтобы update() его не стёр;
                // в память пустой токен идёт как «не задан» — сеть честно упадёт 401,
                // пользователь перевыпустит токен, данные не потеряны.
                undecryptable[id] = cipher
                ""
            } else {
                plain
            }
        }
        return McpServer(
            id = id,
            name = row[1] as String,
            url = row[2] as String,
            token = token,
            username = row[4] as? String ?: "",
            authScheme = (row[5] as? String)?.ifBlank { "bearer" } ?: "bearer",
            protocolVersion = (row[6] as? String)?.ifBlank { McpServer.DEFAULT_PROTOCOL_VERSION }
                ?: McpServer.DEFAULT_PROTOCOL_VERSION,
            enabled = (row[7] as Number).toLong() != 0L,
            chatReadToolsOnly = (row[8] as Number).toLong() != 0L,
            exposedToChat = (row[9] as Number).toLong() != 0L,
            toolsCache = row[10] as? String ?: "",
        )
    }

    /**
     * Шифрование токена перед записью. Пустой ввод → null (нет токена).
     * Открытый текст в token_cipher не попадает никогда.
     */
    private fun encryptOrKeep(token: String): String? =
        if (token.isBlank()) null else secrets.encode(token)
}
