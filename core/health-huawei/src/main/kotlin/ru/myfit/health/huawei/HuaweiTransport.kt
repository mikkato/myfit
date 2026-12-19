package ru.myfit.health.huawei

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * Ответ транспорта облака Huawei: код + тело (UTF-8 текст — все ответы JSON).
 * Отличия от :core:sync: заголовки наружу не нужны, gzip не просим
 * (Accept-Encoding: identity — облако отвечает без сжатия).
 */
data class HuaweiResponse(val status: Int, val body: String) {
    val isSuccess: Boolean get() = status in 200..299
}

/**
 * Единственная точка сетевых вызовов Huawei (fun interface — образец
 * DiskTransport, :core:sync). Прод — [HttpsHuaweiTransport]; host-тесты
 * подставляют fake-лямбду и отдают заготовленные JSON без сети.
 */
fun interface HuaweiTransport {
    suspend fun post(url: String, headers: Map<String, String>, body: String): HuaweiResponse
}

/** Ошибка протокола с русской пользовательской фразой (UI показывает как есть). */
class HuaweiCloudException(message: String) : RuntimeException(message)

/** Требуется повторный вход (смерть refresh-токена, фатальный resultCode). */
class HuaweiAuthException(message: String) : RuntimeException(message)

/**
 * Прод-транспорт: HttpURLConnection, connect 10 с / read 30 с (паттерн
 * HttpsDiskTransport). Только https:// — облако Huawei.
 */
class HttpsHuaweiTransport(
    private val connectTimeoutMs: Int = 10_000,
    private val readTimeoutMs: Int = 30_000,
) : HuaweiTransport {

    override suspend fun post(
        url: String,
        headers: Map<String, String>,
        body: String,
    ): HuaweiResponse = withContext(Dispatchers.IO) {
        if (!url.startsWith("https://")) {
            throw HuaweiCloudException("Huawei: разрешены только https-адреса облака")
        }
        val connection = try {
            @Suppress("DEPRECATION")
            (URL(url).openConnection() as HttpURLConnection)
        } catch (error: java.io.IOException) {
            // Текст исключения может содержать URL/токены — не пересказываем (урок P-7).
            throw HuaweiCloudException(
                "Huawei: сеть недоступна (${error.javaClass.simpleName})",
            )
        }
        try {
            connection.apply {
                requestMethod = "POST"
                connectTimeout = this@HttpsHuaweiTransport.connectTimeoutMs
                readTimeout = this@HttpsHuaweiTransport.readTimeoutMs
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Accept-Encoding", "identity")
                setRequestProperty("Content-Type", "application/json;charset=utf-8")
                headers.forEach { (name, value) -> setRequestProperty(name, value) }
                doOutput = true
                val bytes = body.toByteArray(Charsets.UTF_8)
                setFixedLengthStreamingMode(bytes.size)
                outputStream.use { it.write(bytes) }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            // Ответ до 4xx может нести настоящий вердикт в resultCode — отдаём тело как есть.
            HuaweiResponse(code, stream?.use { String(it.readBytes(), Charsets.UTF_8) } ?: "")
        } finally {
            connection.disconnect()
        }
    }
}
