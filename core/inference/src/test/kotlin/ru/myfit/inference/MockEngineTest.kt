package ru.myfit.inference

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MockEngineTest {

    @Test
    fun `streams tokens and finishes with STOP`() = runTest {
        val events = MockEngine(tokenDelayMs = 0).stream(
            ChatRequest(
                messages = listOf(ChatMessage(role = Role.USER, content = "сколько я съел")),
            ),
        ).toList()

        assertTrue(events.any { it is EngineEvent.Token })
        assertTrue(events.any { it is EngineEvent.Usage })

        val completed = events.last() as EngineEvent.Completed
        assertEquals(FinishReason.STOP, completed.reason)
    }

    @Test
    fun `answer contains user prompt`() = runTest {
        val events = MockEngine(tokenDelayMs = 0).stream(
            ChatRequest(
                messages = listOf(ChatMessage(role = Role.USER, content = "уникальная строка")),
            ),
        ).toList()

        val text = events.filterIsInstance<EngineEvent.Token>().joinToString("") { it.text }
        assertTrue(text.contains("уникальная строка"))
    }

    @Test
    fun `vmKey меняется со сменой эндпоинта и ключа`() {
        val base = EndpointConfig(baseUrl = "https://a.example/v1", apiKey = "k1", model = "m")
        val first = RemoteChatEngine(base).vmKey
        assertEquals(first, RemoteChatEngine(base).vmKey)
        // Смена адреса при той же модели — новый ключ VM (урок донора P-4).
        val moved = RemoteChatEngine(base.copy(baseUrl = "https://b.example/v1")).vmKey
        assertTrue(first != moved)
        // Смена ключа — тоже новый ключ VM.
        val rekeyed = RemoteChatEngine(base.copy(apiKey = "k2")).vmKey
        assertTrue(first != rekeyed)
    }

    @Test
    fun `contextLimit — запас конфигурации`() {
        val engine = RemoteChatEngine(
            EndpointConfig(baseUrl = "https://a.example", apiKey = "", model = "m", contextWindow = 0),
        )
        assertEquals(EndpointConfig.DEFAULT_CONTEXT_WINDOW, engine.contextLimit)
    }
}
