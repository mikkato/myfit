package ru.myfit.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * Ответ транспорта: код, заголовки (значение — первая строка), тело.
 * Контракт — docs/SYNC-DESIGN.md §2.1.
 */
data class SyncResponse(
    val status: Int,
    val headers: Map<String, String>,
    val body: ByteArray,
) {
    val isSuccess: Boolean get() = status in 200..299

    /** Тело как UTF-8 текст (JSON-ответы cloud-api/OAuth). */
    fun text(): String = body.toString(Charsets.UTF_8)

    override fun equals(other: Any?): Boolean =
        this === other ||
            (other is SyncResponse && status == other.status &&
                headers == other.headers && body.contentEquals(other.body))

    override fun hashCode(): Int =
        31 * (31 * status + headers.hashCode()) + body.contentHashCode()
}

/** Заголовок без учёта регистра (HttpURLConnection отдаёт разный регистр имён). */
fun SyncResponse.header(name: String): String? =
    headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value

/**
 * Единственная точка сетевых вызовов синхронизации (fun interface — образец
 * McpTransport, core/mcp/McpClient.kt). Прод — [HttpsDiskTransport];
 * host-тесты подставляют fake-лямбду и возвращают заготовленные фикстуры
 * cloud-api БЕЗ сети (§9). Бэккофф и 401-рефреш живут в [DiskApi], НЕ здесь.
 */
fun interface DiskTransport {
    suspend fun request(
        method: String,               // GET/POST/PUT/DELETE
        url: String,
        headers: Map<String, String>, // вызывающий кладёт Authorization сам
        body: ByteArray?,             // null — без тела; PUT upload — сырые байты
    ): SyncResponse
}

/** Ошибка синхронизации с русской пользовательской фразой (429/413/сбои Диска). */
class SyncDiskException(message: String) : RuntimeException(message)

/** Ошибка OAuth-авторизации/продления с русской фразой (S-9: «требуется повторный вход»). */
class SyncAuthException(message: String) : RuntimeException(message)

/**
 * Прод-транспорт: HttpURLConnection, connect 10 с / read 60 с (паттерн
 * core/mcp/McpClient.kt), PUT c setFixedLengthStreamingMode (сырые байты
 * файла одной операцией, research §2 upload.md). Только https:// — синк
 * ходит исключительно на oauth.yandex.ru / cloud-api.yandex.net.
 */
class HttpsDiskTransport(
    private val connectTimeoutMs: Int = 10_000,
    private val readTimeoutMs: Int = 60_000,
) : DiskTransport {

    override suspend fun request(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: ByteArray?,
    ): SyncResponse = withContext(Dispatchers.IO) {
        if (!url.startsWith("https://")) {
            throw SyncDiskException("Синхронизация: разрешены только https-адреса Яндекса")
        }
        val connection = try {
            @Suppress("DEPRECATION")
            (URL(url).openConnection() as HttpURLConnection)
        } catch (error: java.io.IOException) {
            // Текст исключения может содержать полный URL — не пересказываем (урок P-7).
            throw SyncDiskException(
                "Синхронизация: сеть недоступна (${error.javaClass.simpleName})",
            )
        }
        try {
            connection.apply {
                requestMethod = method
                connectTimeout = this@HttpsDiskTransport.connectTimeoutMs
                readTimeout = this@HttpsDiskTransport.readTimeoutMs
                setRequestProperty("Accept", "application/json")
                headers.forEach { (name, value) -> setRequestProperty(name, value) }
                if (body != null) {
                    doOutput = true
                    // Сырые байты известной длины: без буферизации всего файла в память.
                    setFixedLengthStreamingMode(body.size)
                    if (headers.keys.none { it.equals("Content-Type", ignoreCase = true) }) {
                        setRequestProperty("Content-Type", "application/octet-stream")
                    }
                }
            }
            if (body != null) {
                connection.outputStream.use { output -> output.write(body) }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val bytes = stream?.use { it.readBytes() } ?: ByteArray(0)
            val headerMap = connection.headerFields.orEmpty()
                .mapNotNull { (name, values) -> name?.let { it to values } }
                .filter { (name, _) -> name.isNotEmpty() }
                .associate { (name, values) -> name to values.first() }
            SyncResponse(code, headerMap, bytes)
        } finally {
            connection.disconnect()
        }
    }
}
