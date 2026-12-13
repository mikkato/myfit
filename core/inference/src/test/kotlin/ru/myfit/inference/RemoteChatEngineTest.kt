package ru.myfit.inference

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/**
 * Исход стрима при обрыве соединения против RemoteChatEngine целиком
 * (движок + клиент + транспорт) — порт RemoteChatEngineTest из донора (F-2).
 *
 * Тест-эндпоинт — сырой ServerSocket: HttpServer не умеет обрывать соединение
 * «как моде» (FIN/RST без chunked-трейлера), а HttpURLConnection по-разному
 * реагирует на обрезанный chunked и на честный EOF.
 */
class RemoteChatEngineTest {

    private fun chunk(text: String) =
        "data: {\"choices\":[{\"delta\":{\"content\":\"$text\"}}]}\n\n"
    private val finishStop =
        "data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}]}\n\n"
    private val done = "data:\n"

    /**
     * Поднимает одноразовый SSE-эндпоинт на эфемерном порту. [respond] получает
     * сокет после прочитанного запроса и сам решает, как ответить и оборвать.
     */
    private fun sseEndpoint(respond: (Socket) -> Unit): ServerSocket {
        val server = ServerSocket(0)
        thread(isDaemon = true) {
            runCatching {
                while (!server.isClosed) {
                    val socket = server.accept()
                    thread(isDaemon = true) {
                        runCatching {
                            val reader = BufferedReader(
                                InputStreamReader(socket.getInputStream(), Charsets.UTF_8),
                            )
                            var contentLength = 0
                            while (true) {
                                val line = reader.readLine() ?: break
                                if (line.isBlank()) break
                                if (line.startsWith("Content-Length:", true)) {
                                    contentLength = line.substringAfter(':').trim().toIntOrNull() ?: 0
                                }
                            }
                            val body = CharArray(contentLength)
                            var read = 0
                            while (read < contentLength) {
                                val step = reader.read(body, read, contentLength - read)
                                if (step < 0) break
                                read += step
                            }
                            respond(socket)
                        }
                    }
                }
            }
        }
        return server
    }

    private fun Socket.writeSse(vararg data: String) {
        val out = OutputStreamWriter(getOutputStream(), Charsets.UTF_8)
        out.write(
            "HTTP/1.1 200 OK\r\n" +
                "Content-Type: text/event-stream; charset=utf-8\r\n" +
                "Connection: close\r\n" +
                "\r\n",
        )
        data.forEach { out.write(it) }
        out.flush()
    }

    private fun engine(port: Int, readTimeoutMs: Int = 5_000) = RemoteChatEngine(
        EndpointConfig(
            baseUrl = "http://127.0.0.1:$port",
            apiKey = "test-key",
            model = "test-model",
            connectTimeoutMs = 2_000,
            readTimeoutMs = readTimeoutMs,
        ),
    )

    private fun textOf(events: List<EngineEvent>): String =
        events.filterIsInstance<EngineEvent.Token>().joinToString("") { it.text }

    @Test
    fun `чистый EOF без finish_reason — PARTIAL, а не тихий STOP`() = runBlocking {
        val server = sseEndpoint { socket ->
            runCatching {
                socket.writeSse(chunk("Привет, "), chunk("коллега"))
                socket.close()
            }
        }
        val events = collectEvents(engine(server.localPort))
        server.close()

        assertEquals("Привет, коллега", textOf(events))
        assertTrue(
            "ожидался Failed(PARTIAL), получили: $events",
            events.any { it is EngineEvent.Failed && it.code == "PARTIAL" },
        )
        assertTrue(
            "_completed_ быть не должно",
            events.none { it is EngineEvent.Completed },
        )
    }

    @Test
    fun `RST посреди стрима — NETWORK, а не UNEXPECTED`() = runBlocking {
        val server = sseEndpoint { socket ->
            runCatching {
                socket.writeSse(chunk("Привет, "))
                socket.setSoLinger(true, 0) // RST вместо FIN — зеркалит mock SO_LINGER
                socket.close()
            }
        }
        // Дать серверу уйти в RST до того, как клиент начнёт читать остаток.
        Thread.sleep(150)
        val events = collectEvents(engine(server.localPort))
        server.close()

        val failed = events.filterIsInstance<EngineEvent.Failed>().singleOrNull()
        assertTrue("ожидался единственный Failed, события: $events", failed != null)
        assertEquals("NETWORK", failed?.code)
    }

    @Test
    fun `зависший стрим — TIMEOUT`() = runBlocking {
        val server = sseEndpoint { socket ->
            runCatching {
                socket.writeSse(chunk("Первая "))
                Thread.sleep(4_000) // дольше readTimeout клиента
                socket.close()
            }
        }
        val events = collectEvents(engine(server.localPort, readTimeoutMs = 800))
        server.close()

        val failed = events.filterIsInstance<EngineEvent.Failed>().singleOrNull()
        assertEquals("TIMEOUT", failed?.code)
    }

    @Test
    fun `корректный стрим с finish_reason остаётся Completed`() = runBlocking {
        val server = sseEndpoint { socket ->
            runCatching {
                socket.writeSse(chunk("Полный "), chunk("ответ"), finishStop, done)
                socket.close()
            }
        }
        val events = collectEvents(engine(server.localPort))
        server.close()

        assertEquals("Полный ответ", textOf(events))
        assertEquals(
            FinishReason.STOP,
            events.filterIsInstance<EngineEvent.Completed>().single().reason,
        )
        assertTrue(events.none { it is EngineEvent.Failed })
    }

    @Test
    fun `finish_reason=length даёт LENGTH`() = runBlocking {
        val finishLength =
            "data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"length\"}]}\n\n"
        val server = sseEndpoint { socket ->
            runCatching {
                socket.writeSse(chunk("Обрезан по лимиту"), finishLength, done)
                socket.close()
            }
        }
        val events = collectEvents(engine(server.localPort))
        server.close()

        assertEquals(
            FinishReason.LENGTH,
            events.filterIsInstance<EngineEvent.Completed>().single().reason,
        )
    }

    private suspend fun collectEvents(engine: RemoteChatEngine): List<EngineEvent> {
        val events = mutableListOf<EngineEvent>()
        engine.stream(ChatRequest(messages = emptyList())).collect { events += it }
        return events
    }
}
