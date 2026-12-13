package ru.myfit.reports

import ru.myfit.inference.ChatEngine
import ru.myfit.inference.ChatMessage
import ru.myfit.inference.ChatRequest
import ru.myfit.inference.EngineEvent
import ru.myfit.inference.EngineKind
import ru.myfit.inference.FinishReason
import ru.myfit.inference.MfLog
import ru.myfit.inference.ReasoningMode
import ru.myfit.inference.Role
import ru.myfit.inference.UsageEstimate

/**
 * Генератор отчётов (§2, §2.5): стрим по секциям через ChatEngine, одна
 * секция = один одиночный ChatRequest.stream (tool-use запрещён, R-1).
 * Отказ движка на секции → под заголовком остаётся dry-текст brief + плашка
 * «Раздел без ИИ-анализа», остальные секции живы, исключений наружу нет (§7.1).
 *
 * [engineProvider] возвращает null, когда эндпоинта нет ИЛИ движок — MockEngine
 * (kind == LOCAL / id "mock"): демо-текст в отчёт не кладём никогда → dry (§7.1).
 * [budgetGate] — единственная точка встраивания TokenBudget (§7.2): один вызов
 * перед серией секций с суммарной оценкой; false → сразу dry-отчёт, ни одного
 * обращения к движку (A-10).
 */
class ReportGenerator(
    private val engineProvider: suspend () -> ChatEngine?,
    private val budgetGate: suspend (estPromptTokens: Int) -> Boolean = { true },
    private val clock: () -> Long = System::currentTimeMillis,
) {

    /**
     * Полный прогон (§2): collect → по секциям прозы stream → склейка.
     * Возвращает канон-Markdown (R-7); dryOnly — «без ИИ-прозы» (§7.1, reports.dry).
     */
    suspend fun generate(
        spec: ReportSpec,
        collector: ReportDataCollector,
        onSection: (SectionProgress) -> Unit = {},
    ): GeneratedReport {
        val brief = collector.collect(spec, createdAtMs = clock())

        // Бюджетный гейт: ОДИН вызов до генерации (§7.2). false → сухой отчёт,
        // engineProvider не дёргается вообще (A-10).
        if (!budgetGate(estimateTokens(brief))) {
            onSectionAllDry(brief, onSection)
            return dryReport(brief)
        }

        val engine = runCatching { engineProvider() }.getOrNull().asRealEngine()
        if (engine == null) {
            onSectionAllDry(brief, onSection)
            return dryReport(brief)
        }

        val proseById = LinkedHashMap<String, String>()
        brief.sections.forEach { section ->
            if (!section.prose) {
                // Служебная/пустая секция — прозу не просим (§1.4: движок не дёргается).
                return@forEach
            }
            onSection(SectionProgress.Started(section.id, section.title))
            val prose = runCatching { streamSection(engine, section, spec) }
                .getOrElse { error ->
                    MfLog.w("Reports", "секция ${section.id} упала: ${error.message}", error)
                    null
                }
            if (prose == null) {
                onSection(SectionProgress.Finished(section.id, section.title, SectionStatus.DRY))
            } else {
                proseById[section.id] = prose
                onSection(SectionProgress.Finished(section.id, section.title, SectionStatus.PROSE))
            }
        }

        val anyProse = proseById.isNotEmpty()
        val md = ReportComposer.compose(brief, proseById, dry = !anyProse)
        return GeneratedReport(
            title = ReportComposer.title(brief),
            md = md,
            dryOnly = !anyProse,
        )
    }

    /**
     * Переписать раздел (§2): ОДИН прогон одной секции, возврат нового md.
     * Секция ищется в brief по [sectionId], замена — в переданном md
     * (UPDATE строки reports делает вызывающий через ReportsRepository.updateMd).
     */
    suspend fun rewriteSection(
        md: String,
        sectionId: String,
        spec: ReportSpec,
        collector: ReportDataCollector,
        engine: ChatEngine,
    ): String {
        val brief = collector.collect(spec, createdAtMs = clock())
        val section = brief.sections.firstOrNull { it.id == sectionId } ?: return md
        val prose = runCatching { streamSection(engine, section, spec) }.getOrNull()
            ?: return md
        return ReportComposer.replaceSectionProse(md, section.title, prose)
    }

    /** Суммарная оценка prompt+completion по §1 (UsageEstimate ~3.2 char/token). */
    fun estimateTokens(brief: DataBrief): Int {
        val custom = brief.meta.type == ReportTypeId.CUSTOM_RANGE
        return brief.sections.filter { it.prose }.sumOf { section ->
            val promptChars = ReportCatalog.SYSTEM_PROMPT_REPORT.length +
                section.dataLines.length +
                instructionFor(brief.meta.type, section.id).length +
                USER_FRAME_OVERHEAD +
                if (custom) ReportCatalog.CUSTOM_PROMPT_FRAME.length + MAX_CUSTOM_PROMPT_HINT else 0
            UsageEstimate.estimate("x".repeat(promptChars)) + COMPLETION_ESTIMATE
        }
    }

    // ── внутреннее ────────────────────────────────────────────────────────────

    /** Один stream одной секции: сборка Token-ов, стоп по Completed, Failed → null. */
    private suspend fun streamSection(engine: ChatEngine, section: BriefSection, spec: ReportSpec): String? {
        val request = sectionRequest(section, spec)
        val sb = StringBuilder()
        var failed = false
        engine.stream(request).collect { event ->
            when (event) {
                is EngineEvent.Token -> sb.append(event.text)
                is EngineEvent.Completed -> if (event.reason == FinishReason.ERROR) failed = true
                is EngineEvent.Failed -> {
                    failed = true
                    MfLog.w("Reports", "движок отверг секцию ${section.id}: ${event.code} ${event.message}")
                }
                else -> Unit
            }
        }
        if (failed || sb.isBlank()) return null
        // Валидатор чисел (§2.4): чужие числа прозы → замена; даты периода
        // разрешены (лежат в шапке brief, §2.2/§1.4).
        val allowed = section.dataLines + "\n" + spec.range.fromDay + " " + spec.range.toDay
        return NumberGuard.sanitize(sb.toString().trim(), allowed).trim()
    }

    /** ChatRequest секции по контракту §2.3. */
    private fun sectionRequest(section: BriefSection, spec: ReportSpec): ChatRequest {
        val instruction = instructionFor(spec.type, section.id)
        val user = buildString {
            append("<данные>\n").append(section.dataLines).append("\n</данные>\n\n")
            if (spec.type == ReportTypeId.CUSTOM_RANGE && spec.customPromptCapped != null) {
                append("<запрос_пользователя>\n").append(spec.customPromptCapped).append("\n</запрос_пользователя>\n")
                append(ReportCatalog.CUSTOM_PROMPT_FRAME).append("\n\n")
            }
            append("Задача секции: ").append(instruction)
        }
        return ChatRequest(
            messages = listOf(ChatMessage(role = Role.USER, content = user, createdAt = clock())),
            systemPrompt = ReportCatalog.SYSTEM_PROMPT_REPORT,
            temperature = SECTION_TEMPERATURE,
            maxTokens = SECTION_MAX_TOKENS,
            reasoning = ReasoningMode.FAST,
        )
    }

    private fun instructionFor(type: ReportTypeId, sectionId: String): String =
        type.sections.firstOrNull { it.id == sectionId }?.instruction
            ?: ReportCatalog.CONCLUSION_INSTRUCTION

    private fun dryReport(brief: DataBrief): GeneratedReport = GeneratedReport(
        title = ReportComposer.title(brief),
        md = ReportComposer.composeDry(brief),
        dryOnly = true,
    )

    private fun onSectionAllDry(brief: DataBrief, onSection: (SectionProgress) -> Unit) {
        brief.sections.filter { it.prose }.forEach {
            onSection(SectionProgress.Finished(it.id, it.title, SectionStatus.DRY))
        }
    }

    private companion object {
        /** Параметры генерации секции (§2.3, заморожено). */
        const val SECTION_TEMPERATURE = 0.4
        const val SECTION_MAX_TOKENS = 320

        /** Запас на completion в оценке бюджета (§1: ~150–200 на секцию). */
        const val COMPLETION_ESTIMATE = 160

        /** Служебная обвязка USER-сообщения (<данные>…</данные>, «Задача секции:»). */
        const val USER_FRAME_OVERHEAD = 48

        /** Запас на сам текст пользовательского промпта в оценке custom_range. */
        const val MAX_CUSTOM_PROMPT_HINT = ReportCatalog.MAX_CUSTOM_PROMPT_CHARS

        fun ChatEngine?.asRealEngine(): ChatEngine? =
            this?.takeIf { it.kind == EngineKind.REMOTE && it.id != "mock" }
    }
}
