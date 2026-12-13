package ru.myfit.inference

import ru.myfit.nutrition.SqlGateway
import org.json.JSONObject

/**
 * Строка LLM-эндпоинта (схема `llm_endpoints`, ТЗ §4.10).
 *
 * [apiKeyMasked] — маска ключа для UI/логов (первые 4 символа + «…», ТЗ §10);
 * открытый ключ репозиторий отдаёт только методом [LlmEndpointRepository.apiKey]
 * per-request. `toString()` использует только маску (тест на протечку).
 */
data class LlmEndpoint(
    val id: String,
    val baseUrl: String,
    val apiKeyMasked: String,
    val model: String,
    val contextWindow: Int,
    val capabilitiesJson: String = "",
    val temperature: Double = 0.3,
    val maxTokens: Int = 4096,
    val enabled: Boolean = true,
    val lastProbeJson: String = "",
    val lastProbeAt: Long = 0,
) {
    override fun toString(): String =
        "LlmEndpoint(id=$id, baseUrl=$baseUrl, apiKey=$apiKeyMasked, model=$model, " +
            "contextWindow=$contextWindow, temperature=$temperature, maxTokens=$maxTokens, " +
            "enabled=$enabled)"

    fun capabilities(): EngineCapabilities = runCatching {
        val json = JSONObject(capabilitiesJson)
        EngineCapabilities(
            toolCalling = json.optBoolean("toolCalling", false),
            vision = json.optBoolean("vision", false),
            jsonMode = json.optBoolean("jsonMode", false),
            probed = true,
        )
    }.getOrDefault(EngineCapabilities())
}

/**
 * Хранилище LLM-эндпоинтов в таблице `llm_endpoints` (ТЗ §4.10; замена
 * SharedPreferences-контура донора).
 *
 * API-ключ — только SecretCipher-шифр с префиксом `enc:v1:` через [SecretStore]
 * (Keystore); в БД plaintext не кладётся, в `toString()` — маска. Сбой
 * шифрования при непустом ключе сохраняет прежний шифротекст; сбой дешифровки
 * не затирает значение (ТЗ §10, урок донора P1-2).
 */
class LlmEndpointRepository(
    private val gateway: SqlGateway,
    private val secrets: SecretStore = AndroidSecretStore,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {

    /** Все эндпоинты (ключ — маска; полный ключ — [apiKey]). */
    fun endpoints(): List<LlmEndpoint> =
        gateway.query(
            "SELECT id, base_url, api_key_cipher, COALESCE(model,''), context_window, " +
                "COALESCE(capabilities_json,''), temperature, max_tokens, enabled, " +
                "COALESCE(last_probe_json,''), COALESCE(last_probe_at,0) " +
                "FROM llm_endpoints ORDER BY id",
        ).map { row ->
            val cipher = row[2] as? String ?: ""
            val plain = if (cipher.isBlank()) "" else secrets.decode(cipher).orEmpty()
            LlmEndpoint(
                id = (row[0] as Number).toString(),
                baseUrl = row[1] as String,
                apiKeyMasked = if (plain.isBlank()) "не задан" else secrets.mask(plain),
                model = row[3] as String,
                contextWindow = (row[4] as Number).toInt(),
                capabilitiesJson = row[5] as String,
                temperature = (row[6] as Number).toDouble(),
                maxTokens = (row[7] as Number).toInt(),
                enabled = (row[8] as Number).toLong() != 0L,
                lastProbeJson = row[9] as String,
                lastProbeAt = (row[10] as Number).toLong(),
            )
        }

    fun enabledEndpoints(): List<LlmEndpoint> = endpoints().filter { it.enabled }

    /**
     * Расшифровка ключа per-request (ТЗ §7.1: «расшифровка только per-request»).
     * Пустая строка — ключ не задан; null — сбой Keystore (UI обязан показать
     * ошибку, а не отправлять запрос без ключа и не затирать значение).
     */
    fun apiKey(id: String): String? {
        val cipher = gateway.query(
            "SELECT api_key_cipher FROM llm_endpoints WHERE id=?",
            listOf(id.toLongOrNull() ?: 0L),
        ).firstOrNull()?.firstOrNull() as? String ?: return null
        return if (cipher.isBlank()) "" else secrets.decode(cipher)
    }

    /** Новый эндпоинт; @return id. [apiKeyPlaintext] шифруется сразу, в БД plaintext не бывает. */
    fun add(
        baseUrl: String,
        apiKeyPlaintext: String,
        model: String = "",
        contextWindow: Int = EndpointConfig.DEFAULT_CONTEXT_WINDOW,
        temperature: Double = 0.3,
        maxTokens: Int = 4096,
    ): String {
        val cipher = cipherFor(apiKeyPlaintext, id = null)
        gateway.exec(
            "INSERT INTO llm_endpoints (base_url, api_key_cipher, model, context_window, " +
                "capabilities_json, temperature, max_tokens, enabled, created_at) " +
                "VALUES (?,?,?,?,?,?,?,1,?)",
            listOf(
                baseUrl.trim(), cipher, model, contextWindow, "",
                temperature, maxTokens, nowMs(),
            ),
        )
        return gateway.lastInsertRowId().toString()
    }

    /** Обновление настроек; пустой [apiKeyPlaintext] оставляет прежний ключ, null не бывает. */
    fun update(
        id: String,
        baseUrl: String,
        apiKeyPlaintext: String,
        model: String,
        contextWindow: Int,
        temperature: Double,
        maxTokens: Int,
        enabled: Boolean,
    ) {
        val cipher = cipherFor(apiKeyPlaintext, id = id)
        gateway.exec(
            "UPDATE llm_endpoints SET base_url=?, api_key_cipher=?, model=?, context_window=?, " +
                "temperature=?, max_tokens=?, enabled=? WHERE id=?",
            listOf(
                baseUrl.trim(), cipher, model, contextWindow,
                temperature, maxTokens, if (enabled) 1L else 0L,
                id.toLongOrNull() ?: 0L,
            ),
        )
    }

    /** Сохранение итогов probe: выбранная модель, контекст, capabilities_json (ТЗ §4.10). */
    fun saveProbeResult(
        id: String,
        model: String,
        contextWindow: Int,
        capabilitiesJson: String,
        probeJson: String,
    ) {
        gateway.exec(
            "UPDATE llm_endpoints SET model=?, context_window=?, capabilities_json=?, " +
                "last_probe_json=?, last_probe_at=? WHERE id=?",
            listOf(model, contextWindow, capabilitiesJson, probeJson, nowMs(), id.toLongOrNull() ?: 0L),
        )
    }

    fun setEnabled(id: String, enabled: Boolean) {
        gateway.exec(
            "UPDATE llm_endpoints SET enabled=? WHERE id=?",
            listOf(if (enabled) 1L else 0L, id.toLongOrNull() ?: 0L),
        )
    }

    fun remove(id: String) {
        gateway.exec("DELETE FROM llm_endpoints WHERE id=?", listOf(id.toLongOrNull() ?: 0L))
    }

    /**
     * Шифрование ключа: пустой ввод — «не трогать» (при create — пустой шифр,
     * что допустимо только для эндпоинтов без авторизации: локальный ollama);
     * сбой Keystore при непустом вводе — прежний шифротекст (не теряем,
     * plaintext не пишем).
     */
    private fun cipherFor(apiKeyPlaintext: String, id: String?): String {
        if (apiKeyPlaintext.isBlank()) {
            return if (id == null) "" else existingCipher(id) ?: ""
        }
        return secrets.encode(apiKeyPlaintext)
            ?: if (id == null) "" else existingCipher(id) ?: ""
    }

    private fun existingCipher(id: String): String? =
        gateway.query(
            "SELECT api_key_cipher FROM llm_endpoints WHERE id=?",
            listOf(id.toLongOrNull() ?: 0L),
        ).firstOrNull()?.firstOrNull() as? String
}
