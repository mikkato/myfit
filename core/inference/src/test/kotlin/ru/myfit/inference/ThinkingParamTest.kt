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
 * chat_template_kwargs.enable_thinking (порт ThinkingParamTest из донора):
 * гибридные thinking-модели (Qwen3 family) съедают лимит скрытым reasoning;
 * enable_thinking=false даёт быстрый ответ без деградации tool calling.
 */
class ThinkingParamTest {

    private lateinit var server: HttpServer
    private val bodies = CopyOnWriteArrayList<String>()
    private var responses: List<Pair<Int, String>> = listOf(200 to "{}")
    private var index = 0

    private val okBody = """{"choices":[{"message":{"content":"ок"},"finish_reason":"stop"}]}"""

    @Before
    fun start() {
        index = 0
        bodies.clear()
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange: HttpExchange ->
            bodies += exchange.requestBody.readBytes().toString(Charsets.UTF_8)
            val (code, body) = responses.getOrElse(index) { responses.last() }
            index++
            val bytes = body.toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(code, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
    }

    @After
    fun stop() = server.stop(0)

    private fun config(enableThinking: Boolean?) = EndpointConfig(
        baseUrl = "http://127.0.0.1:${server.address.port}",
        apiKey = "secret-key",
        model = "qwen3.8-flash-next",
        connectTimeoutMs = 2_000,
        readTimeoutMs = 5_000,
        enableThinking = enableThinking,
    )

    @Test
    fun `выключенное thinking уходит в chat_template_kwargs`() = runBlocking {
        responses = listOf(200 to okBody)
        RemoteChatClient(config(enableThinking = false))
            .chat(messages = listOf(WireMessage.user("привет")))
        val sent = JSONObject(bodies.last())
        assertEquals(false, sent.getJSONObject("chat_template_kwargs").getBoolean("enable_thinking"))
    }

    @Test
    fun `включённое thinking уходит как true`() = runBlocking {
        responses = listOf(200 to okBody)
        RemoteChatClient(config(enableThinking = true))
            .chat(messages = listOf(WireMessage.user("привет")))
        val sent = JSONObject(bodies.last())
        assertEquals(true, sent.getJSONObject("chat_template_kwargs").getBoolean("enable_thinking"))
    }

    @Test
    fun `null — параметра нет в запросе`() = runBlocking {
        responses = listOf(200 to okBody)
        RemoteChatClient(config(enableThinking = null))
            .chat(messages = listOf(WireMessage.user("привет")))
        assertFalse(JSONObject(bodies.last()).has("chat_template_kwargs"))
    }

    @Test
    fun `шлюз отклоняет kwargs — повтор без него`() = runBlocking {
        responses = listOf(
            400 to """{"error":{"message":"Unexpected keyword: 'chat_template_kwargs'"}}""",
            200 to okBody,
        )
        val outcome = RemoteChatClient(config(enableThinking = false))
            .chat(messages = listOf(WireMessage.user("привет")))
        assertEquals("ок", outcome.content)
        assertEquals("два запроса: отказ затем успех", 2, bodies.size)
        assertTrue(JSONObject(bodies[0]).has("chat_template_kwargs"))
        assertFalse(JSONObject(bodies[1]).has("chat_template_kwargs"))
    }
}
