package ru.myfit.inference

import ru.myfit.nutrition.SqlGateway

/**
 * Персистентный накопитель обращений к модели (исследование token-budget 13.12,
 * codebase-вердикт §6 п.2): приёмник [ModelUsageRecorder.Sink] поверх таблицы
 * `ai_usage` (DDL — MyFitSchemaV01, §7.2). Размещение в `:core:inference`:
 * модуль уже зависит от `:core:data` (схема) и `:core:nutrition`
 * (`SqlGateway`, тот же тип, что у [LlmEndpointRepository]) — хост-тесты
 * идут по уже проложенной колее JdbcSqlGateway.
 *
 * Периодизация — локальный ключ 'YYYY-MM' (industry §3): считается из `ts`
 * записи в момент вызова, таймзон устройства; SUM — только по периоду
 * (индекс idx_ai_usage_period, rollup-таблица сознательно НЕ заведена).
 */
class AiUsageStore(
    private val gateway: SqlGateway,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val periodOf: (Long) -> String = { AiBudget.periodKeyOf(it) },
) {

    /**
     * Одна строка учёта успешного обмена. [endpointId] — id строки
     * `llm_endpoints` или null («неизвестно»). [origin]: 'chat' | 'meal_plan' |
     * 'probe' | 'mcp_cycle' (Код схемы — TEXT без CHECK: origin расширяем
     * без миграции). Флаги estimated — из [ModelUsageSample] (отсутствие usage
     * ≠ ноль: оценка помечена, industry §6).
     */
    fun record(
        ts: Long,
        periodKey: String,
        endpointId: Long?,
        promptTokens: Long,
        completionTokens: Long,
        requestBytes: Long,
        responseBytes: Long,
        promptEstimated: Boolean,
        completionEstimated: Boolean,
        origin: String,
    ) {
        gateway.exec(
            """
            INSERT INTO ai_usage (
                ts, period, endpoint_id, prompt_tokens, completion_tokens,
                request_bytes, response_bytes, prompt_estimated,
                completion_estimated, origin, created_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            listOf(
                ts, periodKey, endpointId, promptTokens, completionTokens,
                requestBytes, responseBytes,
                if (promptEstimated) 1 else 0,
                if (completionEstimated) 1 else 0,
                origin, nowMs(),
            ),
        )
    }

    /** Расход периода: SUM(prompt+completion) WHERE period = ?; пусто — 0. */
    fun usedInPeriod(periodKey: String): Long =
        gateway.query(
            "SELECT COALESCE(SUM(prompt_tokens + completion_tokens), 0) " +
                "FROM ai_usage WHERE period = ?",
            listOf(periodKey),
        ).firstOrNull()
            ?.let { (it[0] as? Number)?.toLong() }
            ?: 0L

    /** Детализация периода по origin → токены (prompt+completion). */
    fun periodSumByOrigin(periodKey: String): Map<String, Long> =
        gateway.query(
            "SELECT origin, COALESCE(SUM(prompt_tokens + completion_tokens), 0) " +
                "FROM ai_usage WHERE period = ? GROUP BY origin",
            listOf(periodKey),
        ).associate { row ->
            (row[0] as? String ?: "chat") to ((row[1] as? Number)?.toLong() ?: 0L)
        }

    /**
     * Текущий расход месяца (ключ — локальный 'YYYY-MM' на момент вызова) —
     * то же, что [usedInPeriod] с текущим периодом. Ошибок наружу не выпускает:
     * гейт при недоступной БД обязан деградировать в «не знаю» (0), а не ронять чат.
     */
    fun usedCurrentPeriod(): Long =
        runCatching { usedInPeriod(periodOf(nowMs())) }.getOrDefault(0L)
}
