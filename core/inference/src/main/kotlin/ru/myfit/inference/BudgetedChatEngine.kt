package ru.myfit.inference

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * Слой A бюджета токенов (research token-budget, codebase-вердикт §7.1):
 * декоратор [ChatEngine] перед `stream()` считает пре-флайт оценку запроса
 * ([AiBudget.precheckTokens] — промпт по эвристике 2,5 зн/токен + резерв
 * max_tokens) и сверяет с накопленным месяцем.
 *
 * - Block — [EngineEvent.Failed] с `BUDGET_EXCEEDED` БЕЗ обращения к сети
 *   (запрос не отправляется и не тратится; текст — канон ux §3.4 ленты 100 %);
 * - AllowEconomy (ступень 95 %) — «немое» уценение: maxTokens →
 *   [AiBudget.ECONOMY_MAX_TOKENS], лента → последних
 *   [AiBudget.ECONOMY_HISTORY_MESSAGES] сообщений (без LLM-саммаризации —
 *   industry §4 п.3), затем запрос идёт в делегат;
 * - Allow — как есть.
 *
 * Мок/локальный движок (kind == LOCAL) НЕ гейтится (codebase-вердикт §4) —
 * декоратор пропускает его запросы транзитом. Каждый цикл MCP-tool (повторный
 * stream()) проверяется заново: оценка и расход перечитываются на каждом вызове.
 */
class BudgetedChatEngine(
    private val delegate: ChatEngine,
    private val gate: BudgetGate,
) : ChatEngine by delegate {

    override fun stream(request: ChatRequest): Flow<EngineEvent> {
        // LOCAL (MockEngine/демо) — бесплатно, вне бюджета (вердикт §4).
        if (delegate.kind != EngineKind.REMOTE) return delegate.stream(request)

        val estimate = AiBudget.precheckTokens(
            systemPrompt = request.systemPrompt,
            messages = request.messages,
            maxTokens = request.maxTokens,
        )
        return when (val decision = gate.decision(estimate)) {
            is BudgetDecision.Block -> flow {
                // Русская строка — у самой ошибки BudgetExhausted (тот же
                // текст, что отдаёт слой B внутри клиента).
                val error = InferenceError.BudgetExhausted(
                    usedTokens = decision.used,
                    budgetTokens = decision.budget,
                    resetDateIso = AiBudget.resetDateIso(),
                )
                emit(EngineEvent.Failed(error.code, error.userMessage))
            }
            BudgetDecision.AllowEconomy ->
                delegate.stream(degradedToEconomy(request))
            BudgetDecision.Allow -> delegate.stream(request)
        }
    }

    companion object {

        /**
         * Экономный режим ступени 95 % (industry §7): потолок ответа
         * [AiBudget.ECONOMY_MAX_TOKENS] («ответы короче») и лента — последние
         * [AiBudget.ECONOMY_HISTORY_MESSAGES] сообщений («немое» урезание,
         * старые ходы просто отбрасываются). Системный промпт не трогаем —
         * в нём правила, без которых ответы ломаются.
         */
        fun degradedToEconomy(request: ChatRequest): ChatRequest = request.copy(
            messages = request.messages.takeLast(AiBudget.ECONOMY_HISTORY_MESSAGES),
            maxTokens = minOf(request.maxTokens, AiBudget.ECONOMY_MAX_TOKENS),
        )
    }
}
