package ru.myfit.inference

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL

/** Ответ транспорта: код, заголовки и поток тела (закрывается вместе с соединением). */
class HttpResponse(
    val status: Int,
    val headers: Map<String, String>,
    private val connection: HttpURLConnection,
    private val bodyStream: InputStream?,
    val errorText: String?,
) : AutoCloseable {

    val isSuccess: Boolean get() = status in 200..299

    /** Заголовок без учёта регистра: серверы присылают `Retry-After` и `retry-after`. */
    fun header(name: String): String? = headers.entries
        .firstOrNull { it.key.equals(name, ignoreCase = true) }
        ?.value?.takeIf { it.isNotBlank() }

    fun input(): InputStream = bodyStream ?: throw InferenceError.Protocol("пустой ответ")

    /**
     * Тело ответа целиком, с жёстким потолком [MAX_RESPONSE_BYTES]: сломанный
     * или злой сервер не должен выкачать память (бросок при переполнении,
     * а не после прочтения).
     */
    suspend fun text(): String = withContext(Dispatchers.IO) {
        bodyStream?.use { readBoundedBytes(it, MAX_RESPONSE_BYTES) }.orEmpty()
    }

    override fun close() {
        runCatching { bodyStream?.close() }
        runCatching { connection.disconnect() }
    }

    companion object {
        /** Потолок тела ответа: 8 МиБ (ТЗ §3.2, паттерн донора). */
        const val MAX_RESPONSE_BYTES = 8L * 1024 * 1024
    }
}

/**
 * Чтение потока с потолком: бросок при первом переполнении — память не
 * разрастается до OOM. [maxBytes] — байты UTF-8; считаем по байтам порции.
 */
internal fun readBoundedBytes(input: InputStream, maxBytes: Long): String {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(64 * 1024)
    var total = 0L
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        total += read
        if (total > maxBytes) {
            throw InferenceError.Protocol(
                "ответ больше ${maxBytes / (1024 * 1024)} МиБ — чтение прервано",
            )
        }
        output.write(buffer, 0, read)
    }
    return output.toString("UTF-8")
}

/**
 * Единственная точка сетевых вызовов inference (HttpURLConnection; ТЗ §3.2).
 *
 * Отвечает за таймауты (connect 10 с / read 60 с — замороженный контракт
 * myfit, ОТЛИЧИЕ от донора 15 с/300 с), заголовки, ручную обработку редиректов
 * (без пересылки `Authorization` чужому хосту) и преобразование сетевых сбоев
 * в [InferenceError]. Потоковый ответ возвращается открытым: читает и закрывает
 * его вызывающий.
 *
 * ОТКЛОНЕНИЕ ОТ ДОНОРА: донорский trust-all `TlsPolicy` в myfit не портируется —
 * BYO-LLM-эндпоинты пользователя проверяются штатными корнями платформы;
 * обходных TLS-флагов нет (ТЗ §10). Достройка неполной цепочки сертификатов
 * ([CorporateTls]) сохранена: она подмену доверия не делает.
 */
class HttpTransport(
    private val connectTimeoutMs: Int = 10_000,
    private val readTimeoutMs: Int = 60_000,
    private val maxRedirects: Int = 3,
    private val userAgent: String = "MyFit/1.0 (Android)",
) {

    suspend fun post(
        url: String,
        apiKey: String?,
        body: String,
        accept: String = "application/json",
    ): HttpResponse = withContext(Dispatchers.IO) { execute("POST", url, apiKey, body, accept) }

    suspend fun get(url: String, apiKey: String?, accept: String = "application/json"): HttpResponse =
        withContext(Dispatchers.IO) { execute("GET", url, apiKey, null, accept) }

    private fun execute(
        method: String,
        url: String,
        apiKey: String?,
        body: String?,
        accept: String,
    ): HttpResponse {
        if (url.isBlank()) throw InferenceError.BadRequest("не задан адрес эндпоинта")
        // Открытый HTTP — только локальным адресам разработки (ТЗ §10):
        // ключ не должен уходить по проводу открытым текстом. Первая линия —
        // запрет cleartext в манифесте, эта проверка — второй контур: тот же
        // текст ошибки и на JVM, и в тестах.
        if (url.startsWith("http://") && !EndpointUrl.isPlainHttpAllowed(url)) {
            throw InferenceError.BadRequest(
                "открытый HTTP разрешён только локальным адресам разработки; " +
                    "используйте https://",
            )
        }
        var target = url
        var key = apiKey
        var hops = 0
        while (true) {
            val connection = try {
                (URL(target).openConnection() as HttpURLConnection)
            } catch (error: IOException) {
                // Текст исключения не пересказываем: в нём бывает полный URL вместе
                // с ключом в query (урок донора P-7).
                throw InferenceError.Network(
                    if (error is java.net.MalformedURLException) {
                        "некорректный адрес эндпоинта"
                    } else {
                        "сеть недоступна: ${error.javaClass.simpleName}"
                    },
                )
            }
            connection.apply {
                requestMethod = method
                instanceFollowRedirects = false
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                setRequestProperty("Accept", accept)
                setRequestProperty("User-Agent", userAgent)
                if (key?.isNotBlank() == true) setRequestProperty("Authorization", "Bearer $key")
                if (body != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                }
                // Если приложение установило дополнение цепочки (CorporateTls),
                // применяем его фабрику; штатная проверка имени хоста остаётся.
                if (this is javax.net.ssl.HttpsURLConnection) {
                    CorporateTls.socketFactory?.let { sslSocketFactory = it }
                }
            }
            try {
                if (body != null) {
                    connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                }
                val status = connection.responseCode
                if (status in REDIRECT_CODES) {
                    val location = connection.getHeaderField("Location")
                    connection.disconnect()
                    if (location.isNullOrBlank()) throw InferenceError.Protocol("редирект без Location")
                    if (hops >= maxRedirects) throw InferenceError.Protocol("слишком много редиректов")
                    val resolved = resolve(target, location)
                    // Понижение до http по редиректу — тот же риск, что и прямой
                    // вызов: проверяем повторно на каждом хопе.
                    if (resolved.startsWith("http://") && !EndpointUrl.isPlainHttpAllowed(resolved)) {
                        throw InferenceError.Protocol(
                            "редирект на открытый HTTP запрещён; используйте https://",
                        )
                    }
                    // Ключ не уходит на другой хост даже по редиректу (ТЗ §10).
                    if (hostOf(resolved) != hostOf(target)) key = ""
                    target = resolved
                    hops++
                    continue
                }
                val success = status in 200..299
                val stream = if (success) connection.inputStream else connection.errorStream
                val errorText = if (success) null else stream?.use { reader ->
                    // Ограничение текста ошибки: 64 КиБ (тело успеха ограничено
                    // MAX_RESPONSE_BYTES при чтении).
                    readBoundedBytes(reader, 64L * 1024)
                }.orEmpty()
                val headers = connection.headerFields
                    ?.filterKeys { it != null }
                    ?.mapValues { (_, values) -> values.firstOrNull().orEmpty() }
                    .orEmpty()
                return HttpResponse(
                    status = status,
                    headers = headers,
                    connection = connection,
                    bodyStream = if (success) stream else null,
                    errorText = errorText,
                )
            } catch (error: SocketTimeoutException) {
                connection.disconnect()
                throw InferenceError.Timeout()
            } catch (error: InferenceError) {
                connection.disconnect()
                throw error
            } catch (error: javax.net.ssl.SSLException) {
                // Доверие к сертификату — отдельный случай: без пояснения пользователь
                // видит «Trust anchor for certification path not found» и не знает, что делать.
                connection.disconnect()
                throw InferenceError.Tls(TlsHint.describe(error))
            } catch (error: IOException) {
                connection.disconnect()
                throw InferenceError.Network(error.message ?: "сбой сети")
            }
        }
    }

    private fun resolve(base: String, location: String): String = runCatching {
        URI(base).resolve(location).toString()
    }.getOrElse { location }

    private fun hostOf(url: String): String = runCatching {
        URI(url).host.orEmpty().lowercase()
    }.getOrDefault("")

    private companion object {
        val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    }
}
