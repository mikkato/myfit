package ru.myfit.inference

/**
 * Нормализация base URL OpenAI-совместимого эндпоинта (ТЗ §7.1; порт EndpointUrl
 * из MyAssist 1:1).
 *
 * Правила:
 *  - строка без схемы получает `https://`;
 *  - хвостовые слэши срезаются, повторные слэши в пути схлопываются;
 *  - известные хвосты (`/chat/completions`, `/completions`, `/models`,
 *    `/embeddings`) срезаются — их добавляет клиент;
 *  - `/v1` добавляется только если путь пуст, и никогда не дублируется;
 *  - пользовательский префикс шлюза сохраняется как есть.
 *
 * Примеры — см. `EndpointUrlTest`.
 */
object EndpointUrl {

    private val TRAILING_ENDPOINTS = listOf(
        "/chat/completions",
        "/completions",
        "/embeddings",
        "/models",
    )

    /** Базовый адрес API (`…/v1`) или пустая строка, если вход пуст. */
    fun normalize(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val withScheme = if (trimmed.contains("://")) trimmed else "https://$trimmed"
        val uri = runCatching { java.net.URI(withScheme) }.getOrNull() ?: return ""
        val scheme = (uri.scheme ?: "https").lowercase()
        if (scheme != "http" && scheme != "https") return ""
        val authority = uri.rawAuthority?.lowercase() ?: return ""
        if (authority.isBlank()) return ""

        var path = (uri.rawPath ?: "").replace(Regex("/{2,}"), "/")
        path = path.trimEnd('/')
        TRAILING_ENDPOINTS.forEach { suffix ->
            if (path.length >= suffix.length && path.endsWith(suffix, ignoreCase = true)) {
                path = path.dropLast(suffix.length)
            }
        }
        path = path.trimEnd('/')
        // `…/v1/v1` — след ручного копирования адреса: оставляем один сегмент.
        while (path.matches(Regex(".*/v1(/v1)+$", RegexOption.IGNORE_CASE))) {
            path = path.dropLast(3)
        }
        if (path.isEmpty()) path = "/v1"
        return "$scheme://$authority$path"
    }

    fun chatCompletions(raw: String): String {
        val base = normalize(raw)
        return if (base.isEmpty()) "" else "$base/chat/completions"
    }

    fun models(raw: String): String {
        val base = normalize(raw)
        return if (base.isEmpty()) "" else "$base/models"
    }

    fun isUsable(raw: String): Boolean {
        val normalized = normalize(raw)
        if (normalized.isEmpty()) return false
        return runCatching { java.net.URI(normalized).host?.isNotBlank() == true }.getOrDefault(false)
    }

    /** Открытый текстовый протокол допустим только для локальных адресов разработки (ТЗ §10). */
    fun isPlainHttpAllowed(raw: String): Boolean {
        val normalized = normalize(raw)
        if (!normalized.startsWith("http://")) return false
        val host = runCatching { java.net.URI(normalized).host.orEmpty() }.getOrDefault("")
        return host == "localhost" || host == "127.0.0.1" || host == "10.0.2.2" ||
            host.startsWith("192.168.") || host.startsWith("10.")
    }
}
