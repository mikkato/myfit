package ru.myfit.inference

/**
 * Типизированные ошибки inference (порт InferenceError из MyAssist).
 * Код (`code`) идёт в диагностику, `userMessage` — в интерфейс (ТЗ §7.3:
 * все ошибки UI по-русски); тело ответа сервера в интерфейс не выводится целиком.
 */
sealed class InferenceError(
    val code: String,
    val userMessage: String,
    cause: Throwable? = null,
) : Exception(userMessage, cause) {

    /** 401/403: ключ неверен, отозван или нет прав на модель. */
    class Auth(detail: String = "") :
        InferenceError("AUTH", "Эндпоинт отклонил ключ доступа${suffix(detail)}")

    /** 429: превышен лимит запросов (ТЗ §7.3: «повторить через N с»). */
    class RateLimit(val retryAfterSeconds: Int = 0) :
        InferenceError(
            "RATE_LIMIT",
            if (retryAfterSeconds > 0) "Превышен лимит запросов, повтор через $retryAfterSeconds с"
            else "Превышен лимит запросов к эндпоинту",
        )

    /** 404/400 с упоминанием модели: модели нет на сервере. */
    class ModelNotFound(val model: String) :
        InferenceError("MODEL_NOT_FOUND", "Модель «$model» недоступна на эндпоинте")

    /** 400: сервер отклонил запрос (параметры генерации, формат, tools). */
    class BadRequest(detail: String) :
        InferenceError("BAD_REQUEST", "Эндпоинт отклонил запрос${suffix(detail)}")

    /** 5xx и прочие ответы, которые сервер не смог обработать. */
    class Server(val status: Int, detail: String = "") :
        InferenceError("SERVER_$status", "Ошибка эндпоинта ($status)${suffix(detail)}")

    /** Нет ответа за отведённое время. */
    class Timeout :
        InferenceError("TIMEOUT", "Эндпоинт не ответил за отведённое время")

    /** Сеть недоступна, DNS не разрешается, TLS не прошёл. */
    class Network(detail: String = "") :
        InferenceError("NETWORK", "Нет связи с эндпоинтом${suffix(detail)}")

    /**
     * TLS не установлен: чаще всего сервер отдаёт неполную цепочку сертификатов.
     * Текст уже человеческий, поэтому переписывается один раз — в `TlsHint`.
     */
    class Tls(userMessage: String) : InferenceError("TLS", userMessage)

    /** Ответ не соответствует протоколу (не JSON, оборванный SSE, нет choices). */
    class Protocol(detail: String = "") :
        InferenceError("PROTOCOL", "Некорректный ответ эндпоинта${suffix(detail)}")

    /** Запрос отменён пользователем или остановлен по общему сроку. */
    class Cancelled : InferenceError("CANCELLED", "Запрос отменён")
}

/** Короткий хвост подробностей для пользовательского сообщения. */
private fun suffix(raw: String): String = if (raw.isBlank()) "" else ": ${raw.take(160)}"
