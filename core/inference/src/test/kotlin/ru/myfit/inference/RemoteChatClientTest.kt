package ru.myfit.inference

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Проверка единого клиента на локальном HTTP-сервере: реальные запросы,
 * реальные заголовки, реальные коды ответов. Сети наружу тест не требует (порт донора).
 */
class RemoteChatClientTest {

    private lateinit var server: HttpServer
    private val requestLines = CopyOnWriteArrayList<String>()
    private val authHeaders = CopyOnWriteArrayList<String>()
    private val bodies = CopyOnWriteArrayList<String>()

    private var handler: (HttpExchange) -> Unit = { exchange -> respond(exchange, 500, "{}") }

    @Before
    fun start() {
        requestLines.clear()
        authHeaders.clear()
        bodies.clear()
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            requestLines.add(
                exchange.requestMethod + " " + exchange.requestURI.path +
                    "?" + exchange.requestURI.query.orEmpty(),
            )
            authHeaders += exchange.requestHeaders.getFirst("Authorization").orEmpty()
            handler(exchange)
        }
        server.start()
    }

    @After
    fun stop() {
        server.stop(0)
    }

    private fun baseUrl(): String = "http://127.0.0.1:${server.address.port}"

    private fun config(model: String = "test-model") = EndpointConfig(
        baseUrl = baseUrl(),
        apiKey = "secret-key",
        model = model,
        connectTimeoutMs = 2_000,
        readTimeoutMs = 5_000,
    )

    private fun respond(exchange: HttpExchange, code: Int, body: String, contentType: String = "application/json") {
        val bytes = body.toByteArray(Charsets.UTF_8)
        exchange.responseHeaders.add("Content-Type", contentType)
        exchange.sendResponseHeaders(code, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    private fun echoBodyThenRespond(exchange: HttpExchange, code: Int = 200, body: String) {
        bodies += exchange.requestBody.readBytes().toString(Charsets.UTF_8)
        respond(exchange, code, body)
    }

    private val okBody =
        """{"choices":[{"message":{"content":"готово"},"finish_reason":"stop"}],
           "usage":{"prompt_tokens":11,"completion_tokens":3}}"""

    @Test
    fun `обычный ответ разбирается`() = runBlocking {
        handler = { exchange -> echoBodyThenRespond(exchange, body = okBody) }
        val outcome = RemoteChatClient(config()).chat(
            messages = listOf(WireMessage.user("привет")),
            maxTokens = 16,
        )
        assertEquals("готово", outcome.content)
        assertEquals(11, outcome.usage.promptTokens)
        assertEquals(3, outcome.usage.completionTokens)
        assertEquals("Bearer secret-key", authHeaders.single())
        assertTrue(requestLines.single().startsWith("POST /v1/chat/completions"))
    }

    @Test
    fun `payload OpenAI_совместим — model messages max_tokens stream false`() = runBlocking {
        handler = { exchange -> echoBodyThenRespond(exchange, body = okBody) }
        RemoteChatClient(config(model = "gpt-x")).chat(
            messages = listOf(WireMessage.system("с"), WireMessage.user("в")),
        )
        val sent = JSONObject(bodies.single())
        assertEquals("gpt-x", sent.getString("model"))
        assertEquals(2, sent.getJSONArray("messages").length())
        assertEquals(4096, sent.getInt("max_tokens"))
        assertFalse("v1 без стрима", sent.getBoolean("stream"))
    }

    @Test
    fun `vision_сообщение уходит мультимодальным content с image_url`() = runBlocking {
        handler = { exchange -> echoBodyThenRespond(exchange, body = okBody) }
        val dataUrl = "data:image/jpeg;base64,QUJD"
        RemoteChatClient(config()).chat(
            messages = listOf(WireMessage.userWithImages("прочитай", listOf(dataUrl))),
        )
        val sent = JSONObject(bodies.single())
        val content = sent.getJSONArray("messages").getJSONObject(0).getJSONArray("content")
        assertEquals("text", content.getJSONObject(0).getString("type"))
        assertEquals("image_url", content.getJSONObject(1).getString("type"))
        assertEquals(dataUrl, content.getJSONObject(1).getJSONObject("image_url").getString("url"))
    }

    @Test
    fun `поток собирает текст tool calls и usage`() = runBlocking {
        val sse = buildString {
            append("data: {\"choices\":[{\"delta\":{\"content\":\"Смотрю \"}}]}\n\n")
            append("data: {\"choices\":[{\"delta\":{\"content\":\"дневник\"}}]}\n\n")
            append(
                "data: {\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,\"id\":\"c1\"," +
                    "\"function\":{\"name\":\"myfit_diary_get\",\"arguments\":\"{}\"}}]}}]}\n\n",
            )
            append("data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"tool_calls\"}]}\n\n")
            append("data: {\"choices\":[],\"usage\":{\"prompt_tokens\":40,\"completion_tokens\":7}}\n\n")
            append("data: [DONE]\n\n")
        }
        handler = { exchange ->
            exchange.requestBody.readBytes()
            respond(exchange, 200, sse, "text/event-stream")
        }
        val tokens = StringBuilder()
        val outcome = RemoteChatClient(config()).chat(
            messages = listOf(WireMessage.user("сколько я съел")),
            onDelta = { tokens.append(it) },
        )
        assertEquals("Смотрю дневник", outcome.content)
        assertEquals("Смотрю дневник", tokens.toString())
        assertEquals(1, outcome.toolCalls.size)
        assertEquals("myfit_diary_get", outcome.toolCalls.first().name)
        assertEquals(40, outcome.usage.promptTokens)
        assertEquals("tool_calls", outcome.finishReason)
    }

    @Test
    fun `битые SSE_чанки считаются и попадают в журнал (F_5)`() = runBlocking {
        val sse = buildString {
            append("data: {\"choices\":[{\"delta\":{\"content\":\"до \"}}]}\n\n")
            append("data: {\"mock\":\"битый json \n\n")
            append("data: {\"mock\":\"битый json тоже \n\n")
            append("data: {\"choices\":[{\"delta\":{\"content\":\"после\"}}]}\n\n")
            append("data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}]}\n\n")
            append("data:\n")
        }
        handler = { exchange ->
            exchange.requestBody.readBytes()
            respond(exchange, 200, sse, "text/event-stream")
        }
        val logs = CopyOnWriteArrayList<String>()
        val previousSink = MfLog.sink
        MfLog.sink = { _, _, message, _ -> logs += message }
        try {
            val outcome = RemoteChatClient(config()).chat(
                messages = listOf(WireMessage.user("x")),
                onDelta = { },
            )
            assertEquals("до после", outcome.content)
            assertEquals("ровно два битых чанка в исходе", 2, outcome.malformedChunks)
            assertEquals("каждый пропуск в журнале", 2, logs.count { "битый SSE-чанк" in it })
        } finally {
            MfLog.sink = previousSink
        }
    }

    @Test
    fun `ошибка авторизации типизирована`() = runBlocking {
        handler = { exchange -> echoBodyThenRespond(exchange, 401, """{"error":{"message":"bad key"}}""") }
        val error = runCatching {
            RemoteChatClient(config()).chat(messages = listOf(WireMessage.user("x")))
        }.exceptionOrNull()
        assertTrue(error is InferenceError.Auth)
        assertEquals("AUTH", (error as InferenceError).code)
    }

    @Test
    fun `лимит запросов передаёт retry_after`() = runBlocking {
        handler = { exchange ->
            exchange.requestBody.readBytes()
            exchange.responseHeaders.add("Retry-After", "17")
            respond(exchange, 429, """{"error":{"message":"slow down"}}""")
        }
        val error = runCatching {
            RemoteChatClient(config()).chat(messages = listOf(WireMessage.user("x")))
        }.exceptionOrNull()
        assertTrue(error is InferenceError.RateLimit)
        assertEquals(17, (error as InferenceError.RateLimit).retryAfterSeconds)
    }

    @Test
    fun `неизвестная модель распознаётся`() = runBlocking {
        handler = { exchange ->
            echoBodyThenRespond(exchange, 400, """{"error":{"message":"The model `test-model` does not exist"}}""")
        }
        val error = runCatching {
            RemoteChatClient(config()).chat(messages = listOf(WireMessage.user("x")))
        }.exceptionOrNull()
        assertTrue(error is InferenceError.ModelNotFound)
    }

    @Test
    fun `список моделей читается в обоих форматах`() {
        assertEquals(
            listOf("a", "b"),
            ModelCatalog.parse("""{"data":[{"id":"b"},{"id":"a"}]}"""),
        )
        assertEquals(
            listOf("m1"),
            ModelCatalog.parse("""{"models":[{"id":"m1"},{"name":"m1"}]}"""),
        )
        assertTrue(ModelCatalog.parse("""{"error":"nope"}""").isEmpty())
        assertTrue(ModelCatalog.parse("не json").isEmpty())
    }

    @Test
    fun `модели эмбеддингов и реранкеров отбрасываются`() {
        val body = """
            {"data":[
              {"id":"chat-model","mode":"chat","max_input_tokens":65536},
              {"id":"embed","mode":"embedding"},
              {"id":"rerank","mode":"rerank"},
              {"id":"plain"}
            ]}
        """.trimIndent()
        val models = ModelCatalog.parseModels(body)
        assertEquals(listOf("chat-model", "plain"), models.map { it.id })
        assertEquals(65_536, models.first().inputTokens)
    }
}
