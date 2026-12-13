package ru.myfit.inference

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Слой A бюджета: декоратор [BudgetedChatEngine] с фейковым делегатом —
 * блок обязан отдать Failed(BUDGET_EXCEEDED) БЕЗ обращения к делегату (сети),
 * экономия — укоротить ленту и capнуть maxTokens, LOCAL — транзитом мимо гейта.
 */
class BudgetedChatEngineTest {

    /** Фейк-движок: помнит последний запрос, эмитит маркерный токен + Completed. */
    private class FakeDelegate(
        override val kind: EngineKind = EngineKind.REMOTE,
    ) : ChatEngine {
        var lastRequest: ChatRequest? = null
        var calls = 0

        override val id: String = "fake"
        override val title: String = "Fake"
        override val contextLimit: Int = 8_192
        override val capabilities: EngineCapabilities = EngineCapabilities()

        override fun stream(request: ChatRequest): Flow<EngineEvent> = flow {
            calls++
            lastRequest = request
            emit(EngineEvent.Token("из делегата"))
            emit(EngineEvent.Completed(FinishReason.STOP))
        }
    }

    private fun gate(used: Long, budget: Long) = BudgetGate(
        budgetTokens = { budget },
        usedTokens = { used },
    )

    private fun bigRequest(messages: Int = 10): ChatRequest = ChatRequest(
        systemPrompt = "системка",
        messages = (1..messages).map {
            ChatMessage(role = Role.USER, content = "ход номер $it " + "текст ".repeat(100))
        },
        maxTokens = 4_096,
    )

    private suspend fun eventsOf(engine: ChatEngine, request: ChatRequest): List<EngineEvent> {
        val events = mutableListOf<EngineEvent>()
        engine.stream(request).collect { events += it }
        return events
    }

    @Test
    fun `блок — Failed BUDGET_EXCEEDED без обращения к делегату`() = runBlocking {
        val delegate = FakeDelegate()
        val engine = BudgetedChatEngine(delegate, gate(used = 95_000L, budget = 100_000L))
        val events = eventsOf(engine, bigRequest())

        assertEquals("делегат не должен дёргаться", 0, delegate.calls)
        val failed = events.filterIsInstance<EngineEvent.Failed>().single()
        assertEquals(InferenceError.BUDGET_EXCEEDED, failed.code)
        assertTrue(
            "русский канон expected, got: ${failed.message}",
            failed.message.contains("Месячный бюджет ИИ исчерпан"),
        )
        assertTrue(failed.message.contains("до "))
        assertTrue(events.none { it is EngineEvent.Completed })
    }

    @Test
    fun `бюджет выключен — транзит исходного запроса`() = runBlocking {
        val delegate = FakeDelegate()
        val engine = BudgetedChatEngine(delegate, gate(used = 9_999_999L, budget = 0L))
        val request = bigRequest()
        val events = eventsOf(engine, request)

        assertEquals(1, delegate.calls)
        assertEquals(request, delegate.lastRequest)
        assertTrue(events.any { it is EngineEvent.Completed })
    }

    @Test
    fun `низкий расход — транзит без изменений`() = runBlocking {
        val delegate = FakeDelegate()
        val engine = BudgetedChatEngine(delegate, gate(used = 1_000L, budget = 100_000L))
        val request = bigRequest()
        eventsOf(engine, request)
        assertEquals(request, delegate.lastRequest)
    }

    @Test
    fun `ступень 95 — экономия режет историю и capает maxTokens`() = runBlocking {
        val delegate = FakeDelegate()
        // used 95 из 100 (95 %), а запрос маленький — не блок, а AllowEconomy.
        val engine = BudgetedChatEngine(delegate, gate(used = 95_000L, budget = 100_000L))
        val request = ChatRequest(
            systemPrompt = "правила",
            messages = (1..10).map { ChatMessage(role = Role.USER, content = "ход $it") },
            maxTokens = 4_096,
        )
        eventsOf(engine, request)

        val sent = delegate.lastRequest!!
        assertEquals(AiBudget.ECONOMY_HISTORY_MESSAGES, sent.messages.size)
        assertEquals("ход 8", sent.messages.first().content)
        assertEquals("ход 10", sent.messages.last().content)
        assertEquals(AiBudget.ECONOMY_MAX_TOKENS, sent.maxTokens)
        // Системный промпт при экономии сохраняется (в нём правила).
        assertEquals("правила", sent.systemPrompt)
        assertTrue(delegate.calls == 1)
    }

    @Test
    fun `экономия не поднимает маленький maxTokens`() {
        val degraded = BudgetedChatEngine.degradedToEconomy(
            ChatRequest(messages = emptyList(), maxTokens = 300),
        )
        assertEquals(300, degraded.maxTokens)
    }

    @Test
    fun `LOCAL движок не гейтится даже при исчерпанном бюджете`() = runBlocking {
        val delegate = FakeDelegate(kind = EngineKind.LOCAL)
        val engine = BudgetedChatEngine(delegate, gate(used = 200_000L, budget = 100_000L))
        val events = eventsOf(engine, bigRequest())
        assertEquals(1, delegate.calls)
        assertTrue(events.none { it is EngineEvent.Failed })
    }

    @Test
    fun `декоратор сохраняет identity делегата`() {
        val delegate = FakeDelegate()
        val engine = BudgetedChatEngine(delegate, gate(0L, 0L))
        assertEquals(delegate.id, engine.id)
        assertEquals(delegate.kind, engine.kind)
        assertEquals(delegate.contextLimit, engine.contextLimit)
        assertEquals(delegate.capabilities, engine.capabilities)
    }
}
