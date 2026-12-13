package ru.myfit.inference

/**
 * Параметры LLM-эндпоинта пользователя (ТЗ §7.1; порт EndpointConfig из MyAssist).
 * Все значения приходят из настроек; ключ хранится в Keystore-шифртексте
 * (`SecretCipher`, префикс `enc:v1:`) и в этот объект попадает только на время запроса.
 */
data class EndpointConfig(
    val baseUrl: String,
    val apiKey: String,
    val model: String,
    val connectTimeoutMs: Int = 15_000,
    val readTimeoutMs: Int = 300_000,
    val temperature: Double = 0.3,
    val maxTokens: Int = 4_096,
    val reasoningEffort: String? = null,
    /**
     * `chat_template_kwargs.enable_thinking` для гибридных thinking-моделей
     * (Qwen3 family): reasoning_effort рядом шлюзов игнорируется, thinking
     * съедает весь лимит токенов; enable_thinking=false даёт быстрый ответ.
     * null — параметр не отправляется.
     */
    val enableThinking: Boolean? = null,
    /**
     * ЕДИНСТВЕННЫЙ источник запасного предела контекста (урок донора C5:
     * `?: 32_768` был продублирован в четырёх местах). Значение 32 768
     * (ТЗ §7.2 п.4); где контекст неизвестен — UI обязан это показывать.
     */
    val contextWindow: Int = DEFAULT_CONTEXT_WINDOW,
    /** Профиль возможностей, определённый проверкой соединения (ТЗ §7.2). */
    val capabilities: EngineCapabilities = EngineCapabilities(),
) {
    val apiBase: String get() = EndpointUrl.normalize(baseUrl)
    val configured: Boolean get() = EndpointUrl.isUsable(baseUrl)

    companion object {
        const val DEFAULT_CONTEXT_WINDOW = 32_768
    }
}
