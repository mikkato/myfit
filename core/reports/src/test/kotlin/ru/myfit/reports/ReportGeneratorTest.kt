package ru.myfit.reports

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.myfit.inference.ChatEngine
import ru.myfit.inference.ChatRequest
import ru.myfit.inference.EngineCapabilities
import ru.myfit.inference.EngineEvent
import ru.myfit.inference.EngineKind
import ru.myfit.inference.FinishReason

/**
 * Генератор на фейковом движке (A-4/A-10, §2/§7): успех всех секций; Failed
 * второй секции — отчёт готов, первая с прозой, вторая dry, исключений нет;
 * budgetGate=false — сухой отчёт без единого обращения к движку; MockEngine =
 * «ИИ недоступен» (dry).
 */
class ReportGeneratorTest {

    /** Фейк-движок: на каждый stream отдаёт настроенные события, считает вызовы. */
    private class FakeEngine(
        override val id: String = "fake-remote",
        override val kind: EngineKind = EngineKind.REMOTE,
        private val script: (requestIndex: Int, request: ChatRequest) -> List<EngineEvent>,
    ) : ChatEngine {
        var calls = 0
            private set
        val requests = mutableListOf<ChatRequest>()

        override val title: String = "Фейк"
        override val contextLimit: Int = 8192
        override val capabilities: EngineCapabilities = EngineCapabilities()

        override fun stream(request: ChatRequest): Flow<EngineEvent> {
            val index = calls
            calls++
            requests += request
            val events = script(index, request)
            return flow { events.forEach { emit(it) } }
        }
    }

    private fun gatewayWithWeek(): ru.myfit.reports.JdbcGateway {
        val (_, gateway) = TestDb.gateway()
        TestDb.seedWeek(gateway)
        return gateway
    }

    private val spec = ReportSpec(ReportTypeId.WEEKLY_PROGRESS, ReportRange("2026-12-07", "2026-12-13"))

    private fun proseEvents(text: String) = listOf(
        EngineEvent.Token(text),
        EngineEvent.Completed(FinishReason.STOP),
    )

    @Test
    fun `all sections succeed with prose`() = runBlocking {
        val gateway = gatewayWithWeek()
        val engine = FakeEngine { _, request ->
            // USER-сообщение обязано нести brief-блок и задачу секции (§2.3).
            val user = request.messages.first { m -> m.role == ru.myfit.inference.Role.USER }.content
            assertTrue(user.contains("<данные>"))
            assertTrue(user.contains("Задача секции:"))
            assertEquals(ReportCatalog.SYSTEM_PROMPT_REPORT, request.systemPrompt)
            assertEquals(0.4, request.temperature, 1e-9)
            assertEquals(320, request.maxTokens)
            assertEquals(ru.myfit.inference.ReasoningMode.FAST, request.reasoning)
            proseEvents("Анализ без цифр: режим ровный.")
        }
        val report = ReportGenerator(engineProvider = { engine }).generate(
            spec, ReportDataCollector(gateway), onSection = {},
        )
        assertFalse(report.dryOnly)
        assertEquals(4, engine.calls) // nutrition, weight, steps, conclusion
        assertTrue(report.md.contains("Анализ без цифр: режим ровный."))
        assertFalse(report.md.contains(ReportComposer.NO_AI_MARK))
    }

    @Test
    fun `failed second section keeps report alive first prose second dry a4`() = runBlocking {
        val gateway = gatewayWithWeek()
        val engine = FakeEngine { index, _ ->
            when (index) {
                0 -> proseEvents("Первая секция с прозой.")
                1 -> listOf(EngineEvent.Failed("SERVER_500", "Ошибка эндпоинта (500)"))
                else -> proseEvents("Хвостовые секции живы.")
            }
        }
        val statuses = mutableListOf<SectionStatus>()
        val report = ReportGenerator(engineProvider = { engine }).generate(spec, ReportDataCollector(gateway)) { progress ->
            if (progress is SectionProgress.Finished) statuses += progress.status
        }
        // Исключения наружу нет, отчёт собран, движок дошёл до конца.
        assertEquals(4, engine.calls)
        assertFalse(report.dryOnly)
        assertTrue(report.md.contains("Первая секция с прозой."))
        assertTrue(report.md.contains("Хвостовые секции живы."))
        assertTrue("вторая секция обязана остаться dry", report.md.contains(ReportComposer.NO_AI_MARK))
        assertEquals(
            listOf(SectionStatus.PROSE, SectionStatus.DRY, SectionStatus.PROSE, SectionStatus.PROSE),
            statuses,
        )
    }

    @Test
    fun `budget gate false dries report without a single engine call a10`() = runBlocking {
        val gateway = gatewayWithWeek()
        var providerCalls = 0
        val report = ReportGenerator(
            engineProvider = { providerCalls++; null },
            budgetGate = { false },
        ).generate(spec, ReportDataCollector(gateway), onSection = {})
        assertTrue(report.dryOnly)
        assertTrue(report.md.contains(ReportComposer.DRY_HEADER_LINE))
        // Ни одного обращения ни к провайдеру, ни к движку.
        assertEquals(0, providerCalls)
        // Цифры на месте — сухой отчёт полноценен (§7.1).
        assertTrue(report.md.contains("Шаги всего: 52 500 шаг."))
    }

    @Test
    fun `mock engine and null provider both dry`() = runBlocking {
        val gateway = gatewayWithWeek()
        val mock = FakeEngine(id = "mock", kind = EngineKind.LOCAL) { _, _ -> proseEvents("демо") }
        val fromMock = ReportGenerator(engineProvider = { mock }).generate(spec, ReportDataCollector(gateway))
        assertTrue(fromMock.dryOnly)
        assertEquals(0, mock.calls)
        val fromNull = ReportGenerator(engineProvider = { null }).generate(spec, ReportDataCollector(gateway))
        assertTrue(fromNull.dryOnly)
    }

    @Test
    fun `foreign numbers from prose replaced by guard`() = runBlocking {
        val gateway = gatewayWithWeek()
        val engine = FakeEngine { index, _ ->
            if (index == 0) proseEvents("В среднем набегало 2 500 ккал в день.") else proseEvents("Текст без цифр.")
        }
        val report = ReportGenerator(engineProvider = { engine }).generate(spec, ReportDataCollector(gateway))
        // 2 500 нет в brief секции «Питание» — заменяется (A-2 сквозным путём).
        assertTrue(report.md.contains(NumberGuard.REPLACEMENT))
    }

    @Test
    fun `rewrite section replaces only one block`() = runBlocking {
        val gateway = gatewayWithWeek()
        val collector = ReportDataCollector(gateway)
        val engineFirst = FakeEngine { _, _ -> proseEvents("Исходный анализ.") }
        val report = ReportGenerator(engineProvider = { engineFirst }).generate(spec, collector)
        val engineRewrite = FakeEngine { _, _ -> proseEvents("Переписанный анализ.") }
        val rewritten = ReportGenerator(engineProvider = { engineRewrite })
            .rewriteSection(report.md, "steps", spec, collector, engineRewrite)
        assertEquals(1, engineRewrite.calls)
        assertTrue(rewritten.contains("Переписанный анализ."))
        // Заголовок секции «Активность» остался ровно один (блок заменён, не задвоен).
        assertEquals(1, Regex("## Активность").findAll(rewritten).count())
        // Остальной отчёт цел.
        assertTrue(rewritten.contains("## Питание"))
        assertTrue(rewritten.contains("- Средние калории: 2 629 ккал"))
    }

    @Test
    fun `custom prompt framed after data block`() = runBlocking {
        val gateway = gatewayWithWeek()
        val engine = FakeEngine { _, request ->
            val user = request.messages.first { m -> m.role == ru.myfit.inference.Role.USER }.content
            assertTrue(user.contains("<запрос_пользователя>"))
            assertTrue(user.contains("разбери мои ужины"))
            assertTrue(user.indexOf("</данные>") < user.indexOf("<запрос_пользователя>"))
            proseEvents("Разбор ужинов.")
        }
        val customSpec = ReportSpec(
            ReportTypeId.CUSTOM_RANGE,
            ReportRange("2026-12-07", "2026-12-13"),
            customPrompt = "разбери мои ужины",
        )
        val report = ReportGenerator(engineProvider = { engine }).generate(customSpec, ReportDataCollector(gateway))
        assertEquals(1, engine.calls)
        assertTrue(report.md.contains("Разбор ужинов."))
    }

    @Test
    fun `estimate tokens positive and budget gate receives it`() = runBlocking {
        val gateway = gatewayWithWeek()
        val collector = ReportDataCollector(gateway)
        val brief = collector.collect(spec, createdAtMs = 0L)
        val generator = ReportGenerator(engineProvider = { null })
        val estimate = generator.estimateTokens(brief)
        assertTrue("оценка должна быть положительной: $estimate", estimate > 0)
        var passed = -1
        ReportGenerator(engineProvider = { null }, budgetGate = { tokens -> passed = tokens; false })
            .generate(spec, collector)
        assertEquals(estimate, passed)
    }
}
