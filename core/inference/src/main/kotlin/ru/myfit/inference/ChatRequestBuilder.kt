package ru.myfit.inference

import org.json.JSONArray
import org.json.JSONObject

/**
 * Мини-билдер OpenAI-совместимого chat-completions payload для «одноразовых»
 * структурных запросов вне диалогового цикла (json_mode-планы §7.3, extraction
 * §5.4): messages + response_format json_object + температура извне,
 * tools-массив опционален, произвольные дополнительные поля — overlay
 * (например, response_format json_schema + подсказки из
 * `MealPromptBuilder.jsonModeFields` из :core:nutrition).
 *
 * Сеть по-прежнему делает только [RemoteChatClient]/[HttpTransport] — здесь
 * чистая сборка JSONObject. Секретов в `toString()` нет: [apiKey] выводится
 * маской (первые 4 символа + «…», ТЗ §10; паттерн LlmEndpoint.toString).
 */
data class WirePayload(
    val model: String,
    val apiKey: String,
    val messages: List<WireMessage>,
    val temperature: Double,
    val maxTokens: Int,
    /** true → `response_format: {"type":"json_object"}` (перекрывается overlay). */
    val jsonMode: Boolean = true,
    val tools: JSONArray? = null,
    val toolChoice: String? = null,
    /**
     * Дополнительные/перекрывающие поля payload (накладываются последними):
     * сюда кладут json_schema-формат и любые wire-поля. Ключи с подчёркиванием
     * в начале — служебные подсказки вызывающему (в payload НЕ попадают).
     */
    val overlay: Map<String, Any?> = emptyMap(),
) {
    /** Маска для логов/исключений (ТЗ §10): открытого ключа нет никогда. */
    val apiKeyMasked: String
        get() = if (apiKey.length > 4) apiKey.take(4) + "…" else "…"

    override fun toString(): String =
        "WirePayload(model=$model, apiKey=$apiKeyMasked, messages=${messages.size}, " +
            "temperature=$temperature, maxTokens=$maxTokens, jsonMode=$jsonMode, " +
            "tools=${tools?.length() ?: 0}, overlay=${overlay.keys.joinToString(",")})"

    /** OpenAI-совместимый payload (без секретов в полях сети не бывает — заголовок делает транспорт). */
    fun toPayload(): JSONObject {
        val messagesArray = JSONArray()
        messages.forEach { message ->
            val entry = JSONObject().put("role", message.role)
            if (message.imageDataUrls.isEmpty()) {
                entry.put("content", message.content ?: JSONObject.NULL)
            } else {
                val parts = JSONArray()
                if (!message.content.isNullOrEmpty()) {
                    parts.put(JSONObject().put("type", "text").put("text", message.content))
                }
                message.imageDataUrls.forEach { url ->
                    parts.put(
                        JSONObject()
                            .put("type", "image_url")
                            .put("image_url", JSONObject().put("url", url)),
                    )
                }
                entry.put("content", parts)
            }
            messagesArray.put(entry)
        }
        val payload = JSONObject()
            .put("model", model)
            .put("messages", messagesArray)
            .put("temperature", temperature)
            .put("max_tokens", maxTokens)
            .put("stream", false)
        if (jsonMode) {
            payload.put("response_format", JSONObject().put("type", "json_object"))
        }
        tools?.takeIf { it.length() > 0 }?.let {
            payload.put("tools", it)
            toolChoice?.takeIf { choice -> choice.isNotBlank() }?.let {
                payload.put("tool_choice", toolChoice)
            }
        }
        // Overlay последним: позволяет перекрыть response_format (json_schema)
        // и добавить wire-поля. Служебные ключи («_…») в payload не едут.
        overlay.forEach { (key, value) ->
            if (!key.startsWith("_") && value != null) {
                payload.put(key, toJsonValue(value))
            }
        }
        return payload
    }

    /**
     * Map/List/примитивы → JSON-значения (вложенность произвольная). org.json
     * сам умеет Map через конструктор, но только для верхнего уровня — здесь
     * рекурсия для списков словарей внутри.
     */
    private fun toJsonValue(value: Any?): Any = when (value) {
        null -> JSONObject.NULL
        is Map<*, *> -> JSONObject().apply {
            value.forEach { (k, v) -> put(k.toString(), toJsonValue(v)) }
        }
        is List<*> -> JSONArray().apply { value.forEach { put(toJsonValue(it)) } }
        else -> value
    }
}

/**
 * Фасад-билдер: [build] из промпт-пары (system/user) + параметров снаружи.
 * Температуру НЕ подставляем молча — она всегда приходит извне (экстракция —
 * 0.0 по §5.4, диалог — из настроек эндпоинта).
 */
object ChatRequestBuilder {

    fun build(
        config: EndpointConfig,
        system: String,
        user: String,
        temperature: Double,
        jsonMode: Boolean = true,
        tools: JSONArray? = null,
        toolChoice: String? = null,
        overlay: Map<String, Any?> = emptyMap(),
    ): WirePayload = WirePayload(
        model = config.model,
        apiKey = config.apiKey,
        messages = listOf(
            WireMessage.system(system),
            WireMessage.user(user),
        ),
        temperature = temperature,
        maxTokens = config.maxTokens,
        jsonMode = jsonMode,
        tools = tools,
        toolChoice = toolChoice,
        overlay = overlay,
    )
}
