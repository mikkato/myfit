package ru.myfit.mcp

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicInteger

/**
 * Результат POST-вызова транспорта MCP: код ответа и тело (уже ограничено
 * [MAX_RESPONSE_BYTES] при чтении).
 */
data class McpPostResult(val status: Int, val body: String, val sessionId: String?)

/**
 * Транспортная абстракция MCP-клиента: POST на URL сервера с заголовками.
 * Прод-реализация — [HttpMcpTransport] (HttpURLConnection); host-тесты
 * подставляют фейк и проверяют заголовки/экранирование без сети.
 */
fun interface McpTransport {
    suspend fun post(url: String, headers: Map<String, String>, body: String): McpPostResult
}

/**
 * Прод-транспорт: HttpURLConnection, connect 10 с / read 60 с, тело до
 * 8 МиБ (ТЗ §3.2/§6.3). Cleartext-гейт тот же, что у inference: http://
 * только локальным адресам разработки.
 */
class HttpMcpTransport(
    private val connectTimeoutMs: Int = 10_000,
    private val readTimeoutMs: Int = 60_000,
) : McpTransport {

    override suspend fun post(
        url: String,
        headers: Map<String, String>,
        body: String,
    ): McpPostResult = withContext(Dispatchers.IO) {
        if (url.startsWith("http://") && !plainHttpAllowed(url)) {
            throw IllegalStateException(
                "MCP: открытый HTTP разрешён только локальным адресам разработки; " +
                    "используйте https://",
            )
        }
        val connection = try {
            (URL(url).openConnection() as HttpURLConnection)
        } catch (error: java.io.IOException) {
            // Текст исключения может содержать полный URL — не пересказываем (урок P-7).
            throw IllegalStateException("MCP: сеть недоступна (${error.javaClass.simpleName})")
        }
        try {
            connection.apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = this@HttpMcpTransport.connectTimeoutMs
                readTimeout = this@HttpMcpTransport.readTimeoutMs
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json, text/event-stream")
                headers.forEach { (name, value) -> setRequestProperty(name, value) }
            }
            connection.outputStream.use { output ->
                output.write(body.toByteArray(Charsets.UTF_8))
            }
            val session = connection.getHeaderField("Mcp-Session-Id")
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            // Ограничение до прочтения: злой/сломанный сервер не должен выкачать
            // память (паттерн HttpTransport — бросаем при переполнении, не после).
            val text = stream?.use { readBoundedText(it, MAX_RESPONSE_BYTES) }.orEmpty()
            McpPostResult(code, text, session)
        } finally {
            connection.disconnect()
        }
    }

    private fun plainHttpAllowed(url: String): Boolean {
        val host = runCatching { java.net.URI(url).host.orEmpty() }.getOrDefault("")
        return host == "localhost" || host == "127.0.0.1" || host == "10.0.2.2" ||
            host.startsWith("192.168.") || host.startsWith("10.")
    }

    companion object {
        /** Потолок тела ответа MCP: 8 МиБ текста (паттерн HttpTransport). */
        const val MAX_RESPONSE_BYTES = 8L * 1024 * 1024
    }
}

/**
 * Клиент MCP по Streamable HTTP (JSON-RPC 2.0): initialize → notifications/initialized
 * → tools/list → tools/call (ТЗ §3.2/§6.3; порт McpClient из MyAssist).
 * Поддерживает ответы как application/json, так и text/event-stream.
 *
 * Контракт myfit (§6.3): серверы stateless (Mcp-Session-Id не обязателен),
 * `GET /mcp` → 405 не трогаем (SSE-стрима нет); после initialize каждый запрос
 * несёт обязательный заголовок `MCP-Protocol-Version` (иначе −32020); тело
 * ASCII-экранируется ([escapeNonAscii]) — ВкусВилл падает на кириллице в `q`
 * с −32700; JSON-RPC error — данные, не исключение транспорта.
 */
class McpClient(
    private val server: McpServer,
    private val transport: McpTransport = HttpMcpTransport(),
) {

    private var sessionId: String? = null
    private var initialized = false
    private val counter = AtomicInteger(0)

    /** Инициализация сессии; @return «serverInfo.name version» для плашки UI. */
    suspend fun initialize(): Result<String> = runCatching {
        val result = rpc(
            method = "initialize",
            params = JSONObject().apply {
                put("protocolVersion", server.protocolVersion)
                put("capabilities", JSONObject())
                put(
                    "clientInfo",
                    JSONObject().apply {
                        put("name", "myfit")
                        put("version", "1.0")
                    },
                )
            },
        )
        initialized = true
        notify(method = "notifications/initialized")
        val info = result.optJSONObject("serverInfo")
        val name = info?.optString("name").orEmpty().ifBlank { "MCP" }
        val version = info?.optString("version").orEmpty()
        if (version.isBlank()) name else "$name $version"
    }

    suspend fun listTools(): Result<List<McpTool>> = runCatching {
        val result = rpc("tools/list", JSONObject())
        val tools = result.optJSONArray("tools") ?: JSONArray()
        buildList {
            for (index in 0 until tools.length()) {
                val tool = tools.optJSONObject(index) ?: continue
                val name = tool.optString("name")
                if (name.isBlank()) continue
                add(
                    McpTool(
                        serverId = server.id,
                        name = name,
                        description = tool.optString("description"),
                        inputSchema = tool.optJSONObject("inputSchema"),
                    ),
                )
            }
        }
    }

    suspend fun callTool(toolName: String, arguments: JSONObject): Result<String> = runCatching {
        val result = rpc(
            method = "tools/call",
            params = JSONObject().apply {
                put("name", toolName)
                put("arguments", arguments)
            },
        )
        readToolCallResult(result)
    }

    private suspend fun rpc(method: String, params: JSONObject): JSONObject {
        val payload = JSONObject().apply {
            put("jsonrpc", "2.0")
            put("id", counter.incrementAndGet())
            put("method", method)
            put("params", params)
        }
        val response = post(escapeNonAscii(payload.toString()))
        val json = parseMcpBody(response.body)
        json.optJSONObject("error")?.let { error ->
            // JSON-RPC error — данные: код и текст идут пользователю по-русски,
            // тело целиком не печатаем (эхо токена через текст ошибки — урок docs/94 §3.2).
            throw McpRpcException(error.optInt("code"), error.optString("message"))
        }
        return json.optJSONObject("result") ?: JSONObject()
    }

    private suspend fun notify(method: String) {
        try {
            post(
                escapeNonAscii(
                    JSONObject().apply {
                        put("jsonrpc", "2.0")
                        put("method", method)
                    }.toString(),
                ),
            )
        } catch (error: Throwable) {
            MfMcpLog.w("McpBridge", "MCP notify failed: $method: ${error.message}")
        }
    }

    private suspend fun post(body: String): McpPostResult {
        val headers = LinkedHashMap<String, String>()
        when {
            server.username.isNotBlank() -> {
                val pair = "${server.username}:${server.token}".toByteArray(Charsets.UTF_8)
                headers["Authorization"] = "Basic " + java.util.Base64.getEncoder()
                    .encodeToString(pair)
            }
            server.token.isNotBlank() ->
                headers["Authorization"] = "${authHeader(server.authScheme)} ${server.token}"
        }
        // Обязательный заголовок версии протокола на вызовах ПОСЛЕ initialize
        // (ТЗ §6.3: без него ВкусВилл отвечает −32020).
        if (initialized) headers["MCP-Protocol-Version"] = server.protocolVersion
        sessionId?.let { headers["Mcp-Session-Id"] = it }

        val response = transport.post(server.url, headers, body)
        response.sessionId?.let { sessionId = it }
        if (response.status !in 200..299) {
            // 401/403: тело ответа в сообщение не кладём (эхо токена через текст
            // ошибки — урок docs/94 §3.2 донора).
            if (response.status == 401 || response.status == 403) {
                throw IllegalStateException("MCP HTTP ${response.status}")
            }
            // GET /mcp → 405 у stateless-серверов — норма (SSE-стрима нет, ТЗ §6.3);
            // POST-405 означает, что сервер не принимает JSON-RPC — понятный текст.
            if (response.status == 405) {
                throw IllegalStateException("MCP: сервер не принимает POST (405)")
            }
            throw IllegalStateException("MCP HTTP ${response.status}: ${response.body.take(200)}")
        }
        return response
    }
}

/** JSON-RPC error от сервера — типизированные данные (код + русскочитаемый текст). */
class McpRpcException(val code: Int, message: String) :
    IllegalStateException("MCP error $code: $message")

/**
 * ASCII-экранирование не-ASCII символов в JSON-теле до \uXXXX (ТЗ §6.3:
 * ВкусВилл отвечает −32700 Malformed UTF-8 на кириллице в `q`). Экранируем
 * только символы > 0x7E — сами JSON-кавычки/бэкслеши уже экранированы org.json.
 */
internal fun escapeNonAscii(json: String): String {
    val sb = StringBuilder(json.length)
    for (char in json) {
        val code = char.code
        if (code > 0x7E) {
            sb.append("\\u")
                .append(HEX[(code ushr 12) and 0xF])
                .append(HEX[(code ushr 8) and 0xF])
                .append(HEX[(code ushr 4) and 0xF])
                .append(HEX[code and 0xF])
        } else {
            sb.append(char)
        }
    }
    return sb.toString()
}

private val HEX = "0123456789ABCDEF".toCharArray()

/**
 * Чтение потока с потолком: как в HttpTransport (chunks + лимит), но с броском
 * при первом же переполнении — память не разрастается до OOM. [maxBytes] — байты
 * UTF-8; считаем по байтам порции, символы только в буфер.
 */
internal fun readBoundedText(input: InputStream, maxBytes: Long): String {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(64 * 1024)
    var total = 0L
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        total += read
        if (total > maxBytes) {
            throw IllegalStateException(
                "MCP: ответ больше ${maxBytes / (1024 * 1024)} МиБ — чтение прервано",
            )
        }
        output.write(buffer, 0, read)
    }
    return output.toString("UTF-8")
}

/**
 * Разбор тела ответа: чистый JSON или SSE (`data:`-строки, берётся последнее
 * сообщение с `result`/`error`). Внутренняя — под юнит-тест без сети (паттерн донора).
 */
internal fun parseMcpBody(body: String): JSONObject {
    val trimmed = body.trim()
    if (trimmed.startsWith("{")) return JSONObject(trimmed)

    var last: JSONObject? = null
    trimmed.lineSequence().forEach { line ->
        val clean = line.trim()
        if (!clean.startsWith("data:")) return@forEach
        val payload = clean.removePrefix("data:").trim()
        if (!payload.startsWith("{")) return@forEach
        val candidate = runCatching { JSONObject(payload) }.getOrNull() ?: return@forEach
        if (candidate.has("result") || candidate.has("error")) last = candidate
    }
    return last ?: throw IllegalStateException("MCP: пустой ответ")
}

/** Инструмент отдал result.isError=true: текст ошибки — в [message]. */
class McpToolException(message: String) : IllegalStateException(message)

/**
 * Разбор JSON-RPC ответа tools/call в текст результата (structuredContent →
 * content[].text → весь result; isError → [McpToolException]). Общий для
 * [McpClient] и юнит-теста без сети.
 */
internal fun readToolCallResult(result: JSONObject): String {
    val content = result.optJSONArray("content")
    val text = buildString {
        if (content != null) {
            for (index in 0 until content.length()) {
                val item = content.optJSONObject(index) ?: continue
                val type = item.optString("type")
                when (type) {
                    "text" -> append(item.optString("text"))
                    else -> append("[${item.optString("type")}]")
                }
                append("\n")
            }
        }
        if (isEmpty()) append(result.toString())
    }.trim()
    if (result.optBoolean("isError", false)) {
        throw McpToolException(text.ifBlank { "Инструмент вернул ошибку без текста." })
    }
    return result.optJSONObject("structuredContent")?.toString() ?: text
}

/**
 * Token bucket для вежливых вызовов MCP (ТЗ §6.3: ВкусВилл 60/мин → 0.9 req/s).
 * Поток-безопасно: synchronized; ждущий поток блокируется на мониторе — вызовы
 * идут из Dispatchers.IO.
 */
class TokenBucketRateLimiter(
    private val permitsPerSecond: Double = 0.9,
    private val maxPermits: Double = 1.0,
) {
    private var permits = maxPermits
    private var lastRefillNanos = System.nanoTime()

    /** Блокирующее ожидание разрешения на один запрос (насыпаем по времени). */
    @Synchronized
    fun acquire() {
        while (true) {
            refill()
            if (permits >= 1.0) {
                permits -= 1.0
                return
            }
            val waitMs = (((1.0 - permits) / permitsPerSecond) * 1000).toLong().coerceIn(1, 2_000)
            try {
                Thread.sleep(waitMs)
            } catch (interrupted: InterruptedException) {
                Thread.currentThread().interrupt()
                return
            }
        }
    }

    /** Пополнение без ожидания: true — разрешение взято, false — лимит исчерпан. */
    @Synchronized
    fun tryAcquire(): Boolean {
        refill()
        return if (permits >= 1.0) {
            permits -= 1.0
            true
        } else {
            false
        }
    }

    private fun refill() {
        val now = System.nanoTime()
        val elapsedSeconds = (now - lastRefillNanos) / 1_000_000_000.0
        if (elapsedSeconds > 0) {
            permits = (permits + elapsedSeconds * permitsPerSecond).coerceAtMost(maxPermits)
            lastRefillNanos = now
        }
    }
}

/** Общий журнал модуля (см. MfLog в inference; здесь — локальный тонкий мост). */
internal object MfMcpLog {
    @Volatile
    var sink: ((String, String, String) -> Unit)? = null

    fun i(tag: String, message: String) = emit("I", tag, message)
    fun w(tag: String, message: String) = emit("W", tag, message)

    private fun emit(level: String, tag: String, message: String) {
        runCatching { sink?.invoke(level, tag, message) }
    }
}
