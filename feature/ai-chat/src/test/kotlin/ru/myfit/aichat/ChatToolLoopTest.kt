package ru.myfit.aichat

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.myfit.inference.ChatEngine
import ru.myfit.inference.ChatMessage
import ru.myfit.inference.ChatRequest
import ru.myfit.inference.EngineCapabilities
import ru.myfit.inference.EngineEvent
import ru.myfit.inference.EngineKind
import ru.myfit.inference.FinishReason
import ru.myfit.inference.Role

/**
 * Оркестратор tool-цикла (ТЗ §7.3): оба канала вызовов (нативный ToolCall и
 * текстовый протокол ```tool```), лимит раундов, проброс ошибок, пауза на
 * подтверждении и продолжение после решения. Сеть не участвует — движок фейковый.
 */
class ChatToolLoopTest {

    /** Фейковый движок: отвечает скриптом по номеру обращения, пишет запросы в [requests]. */
    private class FakeEngine(
        override val contextLimit: Int = 8_192,
        private val script: (requestNumber: Int, ChatRequest) -> List<EngineEvent>,
    ) : ChatEngine {
        val requests = mutableListOf<ChatRequest>()

        override val id = "fake"
        override val title = "Фейк"
        override val kind = EngineKind.LOCAL
        override val capabilities = EngineCapabilities(toolCalling = true)

        override fun stream(request: ChatRequest): Flow<EngineEvent> {
            requests += request
            return flowOf(*script(requests.size, request).toTypedArray())
        }
    }

    /** Фейковый реестр: детерминированные ответы, список исполненных имён. */
    private class FakeTools(
        private val answers: Map<String, String> = emptyMap(),
        private val confirmationTools: Set<String> = emptySet(),
    ) : ChatToolSource {
        val executed = mutableListOf<String>()

        override fun definitions() = org.json.JSONArray()
        override fun requiresConfirmation(name: String) = name in confirmationTools

        override suspend fun execute(name: String, argsJson: String): String {
            executed += name
            return answers[name] ?: """{"status":"ok","note":"ответ $name"}"""
        }
    }

    private fun user(text: String) = ChatMessage(Role.USER, text)

    private fun tokens(vararg parts: String) =
        parts.map { EngineEvent.Token(it) } + EngineEvent.Completed(FinishReason.STOP)

    @Test
    fun `обычный ответ — дельты и Completed без инструментов`() = runTest {
        val engine = FakeEngine { _, _ -> tokens("Привет", "! Всё хорошо.") }
        val steps = ChatToolLoop(engine).run(listOf(user("как дела")), "система").toList()

        assertTrue(steps.any { it is ChatStep.Delta })
        val last = steps.last()
        assertEquals(ChatStep.Completed("Привет! Всё хорошо."), last)
    }

    @Test
    fun `нативный ToolCall — исполнен, результат ушёл в историю второго запроса`() = runTest {
        val tools = FakeTools(mapOf("mf_norms" to """{"note":"норма 2200 ккал"}"""))
        val engine = FakeEngine { number, _ ->
            if (number == 1) {
                listOf(
                    EngineEvent.ToolCall("call-1", "mf_norms", "{}"),
                    EngineEvent.Completed(FinishReason.STOP),
                )
            } else {
                tokens("Норма 2200 ккал.")
            }
        }
        val steps = ChatToolLoop(engine, tools).run(listOf(user("норма?")), "система").toList()

        assertEquals(listOf("mf_norms"), tools.executed)
        assertTrue(steps.any { it is ChatStep.ToolRequested && it.name == "mf_norms" })
        assertTrue(steps.any { it is ChatStep.ToolFinished && it.resultJson.contains("2200") })
        assertEquals(ChatStep.Completed("Норма 2200 ккал."), steps.last())
        // Второй запрос движка содержит TOOL-сообщение с результатом.
        val secondRequest = engine.requests[1].messages
        assertTrue(
            secondRequest.any {
                it.role == Role.TOOL && it.content.contains("норма 2200 ккал")
            },
        )
    }

    @Test
    fun `текстовый протокол — блок распознан и вырезан из Completed`() = runTest {
        val tools = FakeTools()
        val engine = FakeEngine { number, _ ->
            if (number == 1) {
                tokens(
                    "Сейчас посмотрю.\n",
                    "```tool\n{\"name\":\"mf_diary_day\",\"arguments\":{\"day\":\"2026-12-13\"}}\n```",
                )
            } else {
                tokens("Съедено 1500 ккал.")
            }
        }
        val steps = ChatToolLoop(engine, tools).run(listOf(user("день")), "с").toList()

        assertEquals(listOf("mf_diary_day"), tools.executed)
        val completed = steps.last() as ChatStep.Completed
        assertEquals("Съедено 1500 ккал.", completed.text)
        // Текст промежуточного раунда для ленты — без json-блока.
        val round = steps.filterIsInstance<ChatStep.RoundText>().single()
        assertEquals("Сейчас посмотрю.", round.text)
    }

    @Test
    fun `без реестра — текстовый вызов получает русскую недоступность и цикл не виснет`() = runTest {
        val engine = FakeEngine { number, _ ->
            if (number == 1) {
                tokens("```tool\n{\"name\":\"mf_norms\",\"arguments\":{}}\n```")
            } else {
                tokens("Инструментов нет, извини.")
            }
        }
        val steps = ChatToolLoop(engine, tools = null).run(listOf(user("норма")), "с").toList()

        val finished = steps.filterIsInstance<ChatStep.ToolFinished>().single()
        assertTrue(finished.resultJson.contains("недоступны"))
        assertEquals(ChatStep.Completed("Инструментов нет, извини."), steps.last())
    }

    @Test
    fun `лимит раундов — Failed TOOL_LIMIT русской строкой`() = runTest {
        val tools = FakeTools()
        val engine = FakeEngine { _, _ ->
            listOf(
                EngineEvent.ToolCall("c", "mf_norms", "{}"),
                EngineEvent.Completed(FinishReason.STOP),
            )
        }
        val steps = ChatToolLoop(engine, tools, maxToolRounds = 2)
            .run(listOf(user("зацикливаем")), "с").toList()

        val failed = steps.last() as ChatStep.Failed
        assertEquals("TOOL_LIMIT", failed.code)
        assertTrue(failed.message.startsWith("Слишком много"))
        assertEquals(2, tools.executed.size)
    }

    @Test
    fun `ошибка движка проброшена как Failed с кодом`() = runTest {
        val engine = FakeEngine { _, _ ->
            listOf(
                EngineEvent.Token("х"),
                EngineEvent.Failed("BUDGET_EXCEEDED", "Месячный бюджет ИИ исчерпан."),
            )
        }
        val steps = ChatToolLoop(engine).run(listOf(user("привет")), "с").toList()

        val failed = steps.last() as ChatStep.Failed
        assertEquals("BUDGET_EXCEEDED", failed.code)
        assertTrue(failed.message.contains("бюджет"))
    }

    @Test
    fun `mf_diary_add — пауза на подтверждении, запись не исполнена как обычная`() = runTest {
        val pending = """{"status":"pending_confirmation","tool":"mf_diary_add","draft":{"grams":150}}"""
        val tools = FakeTools(
            answers = mapOf("mf_diary_add" to pending),
            confirmationTools = setOf("mf_diary_add"),
        )
        val engine = FakeEngine { _, _ ->
            tokens("```tool\n{\"name\":\"mf_diary_add\",\"arguments\":{\"grams\":150}}\n```")
        }
        val steps = ChatToolLoop(engine, tools).run(listOf(user("запиши творог")), "с").toList()

        val awaiting = steps.filterIsInstance<ChatStep.AwaitingConfirmation>().single()
        assertEquals("mf_diary_add", awaiting.toolName)
        assertTrue(awaiting.pendingJson.contains("pending_confirmation"))
        assertEquals(steps.last(), awaiting) // цикл остановлен, Completed нет
        assertTrue(steps.none { it is ChatStep.Completed })
    }

    @Test
    fun `continueAfterDecision — заметка в историю и продолжение ответа`() = runTest {
        val tools = FakeTools()
        val engine = FakeEngine { _, _ -> tokens("Готово, творог в дневнике.") }
        val history = listOf(
            user("запиши творог"),
            ChatMessage(Role.ASSISTANT, ""),
        )
        val steps = ChatToolLoop(engine, tools)
            .continueAfterDecision(history, "с", "Пользователь подтвердил запись")
            .toList()

        assertEquals(ChatStep.Completed("Готово, творог в дневнике."), steps.last())
        val request = engine.requests.single()
        assertTrue(
            request.messages.any {
                it.role == Role.TOOL && it.content.contains("подтвердил")
            },
        )
    }

    @Test
    fun `регулятор контекста — раздутая история урезана перед обращением к движку`() = runTest {
        val engine = FakeEngine { _, _ -> tokens("ок") }
        val fatHistory = List(600) { user("длинное сообщение " + "х".repeat(200)) }
        ChatToolLoop(engine, tools = null)
            .run(fatHistory, "системный промпт").toList()

        val sent = engine.requests.single().messages
        assertTrue("история обязана урезаться: ${sent.size}", sent.size < fatHistory.size)
        // Последний запрос пользователя сохранён всегда.
        assertEquals(fatHistory.last().content, sent.last().content)
    }

    @Test
    fun `extractToolCalls — битый json игнорируется, валидный берётся`() {
        val text = """
            смотрим
            ```tool
            {"name": "mf_norms", "arguments": {}}
            ```
            ```tool
            {сломанно}
            ```
        """.trimIndent()
        val calls = ChatToolLoop.extractToolCalls(text)
        assertEquals(1, calls.size)
        assertTrue(calls.single().contains("mf_norms"))
    }

    @Test
    fun `visibleText — блоки вырезаны, обычный текст целой`() {
        val text = "Итог: 2000 ккал.\n```tool\n{\"name\":\"x\"}\n```\nКонец."
        assertEquals("Итог: 2000 ккал.\n\nКонец.".trim(), ChatToolLoop.visibleText(text))
    }

    @Test
    fun `resultForCard — русская note вперёд, иначе сырой json`() {
        assertEquals(
            "Норма 2200",
            ChatToolLoop.resultForCard("""{"note":"Норма 2200","k":1}"""),
        )
        assertEquals("""{"k":1}""", ChatToolLoop.resultForCard("""{"k":1}"""))
        assertEquals("не json", ChatToolLoop.resultForCard("не json"))
    }
}
