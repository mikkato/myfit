package ru.myfit.inference

import org.json.JSONObject

/** Описание модели, полученное из `/models` (порт RemoteModel из MyAssist). */
data class RemoteModel(
    val id: String,
    val mode: String = "",
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
    /** Флаг рассуждения из метаданных (Ollama `reasoning: true`). */
    val reasoning: Boolean = false,
) {
    /** Модели эмбеддингов и реранкеры не отвечают в чате и в выборе не нужны. */
    val chatCapable: Boolean
        get() = mode.isBlank() || mode.equals("chat", ignoreCase = true) ||
            mode.equals("completion", ignoreCase = true)

    /** Характеристики для блока «Выбранная модель»: подтверждённые поля + id-суффиксы. */
    fun modelInfo(): ModelInfo = parseModelInfo(
        id,
        buildMap {
            if (inputTokens > 0) put("context_length", inputTokens.toString())
            if (reasoning) put("reasoning", "true")
        },
    )
}

/**
 * Список моделей эндпоинта (ТЗ §7.2 п.3). Поддерживаются форматы `{"data":[…]}`,
 * `{"models":[…]}`. Модели с `mode=embedding|rerank` отбрасываются: они не
 * отвечают в чате.
 *
 * Если discovery недоступен, возвращается пустой список — ручной ввод model ID
 * остаётся возможным, фиктивный каталог не создаётся.
 */
class ModelCatalog(
    private val transport: HttpTransport,
) {

    suspend fun list(config: EndpointConfig): List<String> = models(config).map { it.id }

    suspend fun models(config: EndpointConfig): List<RemoteModel> {
        val url = EndpointUrl.models(config.baseUrl)
        if (url.isEmpty()) throw InferenceError.BadRequest("не задан адрес эндпоинта")
        val response = transport.get(url, config.apiKey)
        response.use { item ->
            if (!item.isSuccess) {
                throw when (item.status) {
                    401, 403 -> InferenceError.Auth()
                    404 -> InferenceError.Protocol("эндпоинт не предоставляет список моделей")
                    429 -> InferenceError.RateLimit(
                        item.header("Retry-After")?.trim()?.toIntOrNull() ?: 0,
                    )
                    else -> InferenceError.Server(item.status, item.errorText.orEmpty().take(200))
                }
            }
            return parseModels(item.text())
        }
    }

    companion object {

        fun parse(body: String): List<String> = parseModels(body).map { it.id }

        fun parseModels(body: String): List<RemoteModel> {
            val root = runCatching { JSONObject(body) }.getOrNull() ?: return emptyList()
            val array = root.optJSONArray("data")
                ?: root.optJSONArray("models")
                ?: return emptyList()
            val result = LinkedHashMap<String, RemoteModel>()
            for (index in 0 until array.length()) {
                when (val item = array.opt(index)) {
                    is JSONObject -> {
                        val id = item.optString("id").ifBlank { item.optString("name") }
                        if (id.isBlank()) continue
                        val model = RemoteModel(
                            id = id,
                            mode = item.optString("mode"),
                            inputTokens = firstPositive(item, CONTEXT_KEYS),
                            outputTokens = firstPositive(item, OUTPUT_KEYS),
                            reasoning = item.optBoolean("reasoning", false) ||
                                item.optJSONObject("parameters")?.optBoolean("reasoning", false) == true,
                        )
                        if (!model.chatCapable) continue
                        if (!result.containsKey(id)) result[id] = model
                    }
                    is String -> if (item.isNotBlank() && !result.containsKey(item)) {
                        result[item] = RemoteModel(item)
                    }
                }
            }
            return result.values.sortedBy { it.id }
        }

        private fun firstPositive(item: JSONObject, keys: List<String>): Int =
            keys.firstNotNullOfOrNull { key -> item.optInt(key, 0).takeIf { it > 0 } } ?: 0

        private val CONTEXT_KEYS = listOf(
            "context_length", "max_model_len", "context_window", "context",
            "max_context_length", "max_input_tokens",
        )
        private val OUTPUT_KEYS = listOf("max_output_tokens", "max_tokens", "output_token_limit")
    }
}
