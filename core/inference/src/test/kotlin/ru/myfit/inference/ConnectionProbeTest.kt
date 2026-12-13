package ru.myfit.inference

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList

/**
 * ConnectionProbe против фейкового эндпоинта на localhost (ТЗ §13: «ConnectionProbe
 * против фейкового транспорта»): пять этапов models → generation → tool_calling →
 * json_mode → vision (vision — пятый этап v1.1, картинка подставляется фейком,
 * Canvas на хосте не нужен). Сети наружу тест не требует.
 */
class ConnectionProbeTest {

    private lateinit var server: HttpServer
    private val bodies = CopyOnWriteArrayList<String>()
    private val paths = CopyOnWriteArrayList<String>()

    /** Что отвечать на chat/completions: список ответов по порядку вызовов. */
    private var chatResponses: List<Pair<Int, String>> = emptyList()
    private var chatIndex = 0

    private val modelsBody =
        """{"data":[{"id":"mf-chat","mode":"chat","max_input_tokens":65536}]}"""

    private val generationOk =
        """{"choices":[{"message":{"content":"работает"},"finish_reason":"stop"}]}"""
    private val toolCallOk =
        """{"choices":[{"message":{"content":null,"tool_calls":[{"id":"c1","function":{"name":"mf_ping","arguments":"{}"}}]},"finish_reason":"tool_calls"}]}"""
    private val jsonOk =
        """{"choices":[{"message":{"content":"{\"ok\":true}"},"finish_reason":"stop"}]}"""
    private val visionOk =
        """{"choices":[{"message":{"content":"{\"kcal\":250}"},"finish_reason":"stop"}]}"""

    @Before
    fun start() {
        bodies.clear()
        paths.clear()
        chatIndex = 0
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange: HttpExchange ->
            paths += exchange.requestURI.path
            if (exchange.requestURI.path.endsWith("/models")) {
                respond(exchange, 200, modelsBody)
            } else {
                bodies += exchange.requestBody.readBytes().toString(Charsets.UTF_8)
                val (code, body) = chatResponses.getOrElse(chatIndex) { chatResponses.lastOrNull() ?: 500 to "{}" }
                chatIndex++
                respond(exchange, code, body)
            }
        }
        server.start()
    }

    @After
    fun stop() = server.stop(0)

    private fun respond(exchange: HttpExchange, code: Int, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        exchange.responseHeaders.add("Content-Type", "application/json")
        exchange.sendResponseHeaders(code, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    private fun config() = EndpointConfig(
        baseUrl = "http://127.0.0.1:${server.address.port}",
        apiKey = "k",
        model = "mf-chat",
        connectTimeoutMs = 2_000,
        readTimeoutMs = 5_000,
    )

    /** Фейк генератора картинки: host-тест не трогает android.graphics.Canvas. */
    private val fakeImage = { "data:image/jpeg;base64,ZkFLRQ==" }

    @Test
    fun `полный probe из пяти этапов — все ok`() = runBlocking {
        chatResponses = listOf(200 to generationOk, 200 to toolCallOk, 200 to jsonOk, 200 to visionOk)
        val report = ConnectionProbe(HttpTransport(), visionImage = fakeImage)
            .run(config())
        assertEquals(
            listOf("models", "generation", "tool_calling", "json_mode", "vision"),
            report.stages.map { it.name },
        )
        assertTrue(report.stages.all { it.ok })
        assertTrue(report.ok)
        assertTrue(report.capabilities().probed)
        assertTrue(report.capabilities().toolCalling)
        assertTrue(report.capabilities().vision)
        assertTrue(report.capabilities().jsonMode)
        assertEquals(65536, report.contextTokens)
    }

    @Test
    fun `vision_запрос несёт image_url и ждёт kcal 250`() = runBlocking {
        chatResponses = listOf(200 to generationOk, 200 to toolCallOk, 200 to jsonOk, 200 to visionOk)
        ConnectionProbe(HttpTransport(), visionImage = fakeImage).run(config())
        val visionBody = bodies.last()
        assertTrue("мультимодальный content", visionBody.contains("image_url"))
        assertTrue("data-URI фейка", visionBody.contains("data:image/jpeg;base64"))
        assertTrue("json_mode у vision-пробы", visionBody.contains("json_object"))
    }

    @Test
    fun `vision_ответ с неверным числом — этап vision не ok но probe жив`() = runBlocking {
        val wrongVision =
            """{"choices":[{"message":{"content":"{\"kcal\":130}"},"finish_reason":"stop"}]}"""
        chatResponses = listOf(200 to generationOk, 200 to toolCallOk, 200 to jsonOk, 200 to wrongVision)
        val report = ConnectionProbe(HttpTransport(), visionImage = fakeImage).run(config())
        assertTrue(report.ok)
        assertFalse(report.vision)
        val visionStage = report.stages.last { it.name == "vision" }
        assertFalse(visionStage.ok)
        // 1×1-дыра закрыта: угадывание цвета без чтения надписи больше не ok.
    }

    @Test
    fun `vision_этап не роняет probe при ошибке эндпоинта`() = runBlocking {
        val brokenVision = 500 to """{"error":{"message":"vision unsupported"}}"""
        chatResponses = listOf(200 to generationOk, 200 to toolCallOk, 200 to jsonOk, brokenVision)
        val report = ConnectionProbe(HttpTransport(), visionImage = fakeImage).run(config())
        assertTrue(report.ok)
        assertFalse(report.vision)
        assertEquals(5, report.stages.size)
    }

    @Test
    fun `отказ генерации обрывает probe до tool_calling`() = runBlocking {
        chatResponses = listOf(200 to """{"choices":[{"message":{"content":""},"finish_reason":"stop"}]}""")
        val report = ConnectionProbe(HttpTransport(), visionImage = fakeImage).run(config())
        assertFalse(report.ok)
        assertEquals(listOf("models", "generation"), report.stages.map { it.name })
    }

    @Test
    fun `инструмент probe называется mf_ping`() = runBlocking {
        chatResponses = listOf(200 to generationOk, 200 to toolCallOk, 200 to jsonOk, 200 to visionOk)
        ConnectionProbe(HttpTransport(), visionImage = fakeImage).run(config())
        val toolBody = bodies[1]
        assertTrue("mf_ping в tools", toolBody.contains("mf_ping"))
        assertFalse("ma_ping переименован у донора", toolBody.contains("ma_ping"))
    }

    @Test
    fun `сбой models и генерации даёт упавшие этапы без падения probe`() = runBlocking {
        // Эндпоинт-404 на всё: models падает, generation падает, probe
        // возвращает отчёт с этапами и ошибкой, а не исключение.
        val failing = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        failing.createContext("/") { exchange -> respond(exchange, 404, "{}") }
        failing.start()
        try {
            val configBlind = config().copy(
                baseUrl = "http://127.0.0.1:${failing.address.port}",
            )
            val report = ConnectionProbe(HttpTransport(), visionImage = fakeImage).run(configBlind)
            assertEquals(listOf("models", "generation"), report.stages.map { it.name })
            assertFalse(report.stages.first().ok)
            assertFalse(report.ok)
            assertTrue(report.error != null)
        } finally {
            failing.stop(0)
        }
    }

    @Test
    fun `summary по_русски и перечисляет способности`() = runBlocking {
        chatResponses = listOf(200 to generationOk, 200 to toolCallOk, 200 to jsonOk, 200 to visionOk)
        val report = ConnectionProbe(HttpTransport(), visionImage = fakeImage).run(config())
        val summary = report.summary()
        assertTrue(summary, summary.contains("Соединение работает"))
        assertTrue(summary, summary.contains("vision: да"))
        assertTrue(summary, summary.contains("mf-chat"))
    }
}
