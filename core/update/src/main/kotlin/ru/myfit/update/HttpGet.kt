package ru.myfit.update

/**
 * Минимальный транспорт проверки обновлений: единственная точка сети
 * [UpdateChecker]. Вводится параметром — хост-тесты подставляют фейк,
 * продакшн-реализация (HttpURLConnection) живёт в :app.
 *
 * Реализация обязана выполняться вне main-потока (:app оборачивает вызов
 * в Dispatchers.IO) и бросать исключение при сетевом сбое — checker
 * превращает его в [UpdateCheckResult.CheckFailed] с русской причиной.
 */
fun interface HttpGet {
    suspend fun get(url: String): HttpReply
}

/** Ответ транспорта: HTTP-код и тело (текст UTF-8). */
data class HttpReply(val status: Int, val body: String)
