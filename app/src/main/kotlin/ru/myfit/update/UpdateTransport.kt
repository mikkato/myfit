package ru.myfit.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * Продакшн-транспорт [HttpGet] для [UpdateChecker] (HttpURLConnection —
 * паттерн core/inference): GET с таймаутами, тело до 1 МиБ (JSON релиза
 * заведомо меньше), ответы 4xx/5xx читаются из errorStream — checker'у
 * важны код и текст (rate-limit подпись).
 */
fun realHttpGetTransport(): HttpGet = HttpGet { url ->
    withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 15_000
                instanceFollowRedirects = true
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "myfit-update")
            }
            val status = conn.responseCode
            val stream = if (status in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.use { it.readBytes().decodeToString() }.orEmpty()
                .take(MAX_BODY_CHARS)
            HttpReply(status, body)
        } finally {
            runCatching { conn?.disconnect() }
        }
    }
}

/** Потолок тела ответа GitHub (JSON latest-релиза — десятки КБ). */
private const val MAX_BODY_CHARS = 1024 * 1024
