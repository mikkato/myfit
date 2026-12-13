package ru.myfit.inference

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.ceil

/**
 * Чистая логика месячного бюджета токенов ИИ (исследование token-budget 13.12,
 * industry-вердикт §7 + codebase-вердикт §7.1). Период — календарный месяц по
 * ЛОКАЛЬНОМУ ключу 'YYYY-MM' (таймзон устройства на момент тика; при смене TZ
 * старые бакеты не перекладываем — честность учёта, industry §3). Reset — 1-е
 * число 00:00 локального времени.
 */
object AiBudget {

    /**
     * Консервативная до-оценка для ru-миксов: 2,5 знака на токен (industry §1.4
     * — 2.5–3.0 для неизвестного BYO-эндпоинта; 3.2 у UsageEstimate остаётся
     * для пост-факт оценки фактического текста, здесь — пре-флайт с запасом).
     */
    const val PRECHECK_CHARS_PER_TOKEN = 2.5

    /** Дефолт порога предупреждения, % (LiteLLM-прецедент, industry §2.1). */
    const val DEFAULT_WARN_PCT = 80

    /** Ступень экономного режима: потолок max_tokens ответа (95 %, industry §7). */
    const val ECONOMY_MAX_TOKENS = 600

    /** Ступень экономного режима: лента усекается до последних N сообщений. */
    const val ECONOMY_HISTORY_MESSAGES = 3

    /** Ключ периода 'YYYY-MM' по моменту и таймзону (локальный месяц, industry §3). */
    fun periodKeyOf(epochMs: Long, zoneId: ZoneId = ZoneId.systemDefault()): String =
        YearMonth.from(Instant.ofEpochMilli(epochMs).atZone(zoneId)).toString()

    /** Дней в месяце-периоде ('YYYY-MM'); битый ключ → 30 (нейтрально). */
    fun monthLengthDays(periodKey: String): Int =
        runCatching { YearMonth.parse(periodKey).lengthOfMonth() }.getOrDefault(30)

    /** Дата сброса (1-е число следующего месяца) для периода 'YYYY-MM'. */
    fun resetDateOf(periodKey: String): LocalDate? =
        runCatching { YearMonth.parse(periodKey).plusMonths(1).atDay(1) }.getOrNull()

    /** Дата сброса 'YYYY-MM-DD' по моменту (для ошибки BudgetExhausted). */
    fun resetDateIso(
        epochMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String = LocalDate.now(zoneId).plusMonths(1).withDayOfMonth(1).toString()

    /** Русская подпись даты («1 января») для текстов; битая строка → сам вход. */
    fun dateLabelRu(isoDate: String): String {
        val date = runCatching { LocalDate.parse(isoDate) }.getOrNull()
            ?: return isoDate
        return date.format(DateTimeFormatter.ofPattern("d MMMM", Locale.forLanguageTag("ru")))
    }

    /** Русская подпись месяца расхода («декабрь») для заголовка карточки. */
    fun monthLabelRu(epochMs: Long = System.currentTimeMillis()): String =
        java.time.Month.from(Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()))
            .getDisplayName(java.time.format.TextStyle.FULL_STANDALONE, Locale.forLanguageTag("ru"))

    /**
     * Пре-флайт оценка запроса в токенах (industry §7): промпт по эвристике
     * `ceil(знаков / 2.5)` (КОНСЕРВАТИВНО — выше фактической 3.2) плюс полный
     * резерв max_tokens на ответ (паттерн reserve, industry §1.2).
     */
    fun precheckTokens(systemPrompt: String?, messages: List<ChatMessage>, maxTokens: Int): Long {
        val chars = buildString {
            systemPrompt?.let { append(it) }
            messages.forEach { append(it.content) }
        }.length
        return ceil(chars / PRECHECK_CHARS_PER_TOKEN).toLong() + maxTokens.coerceAtLeast(0)
    }
}

/** Ступени лестницы расхода (industry §7): порог предупреждения/экономия/стоп. */
enum class BudgetLadder { OFF, OK, WARN, SAVE, BLOCK }

/** Решение гейта для конкретного запроса (codebase-вердикт §7.1, слой A). */
sealed interface BudgetDecision {
    /** Запрос проходит как есть. */
    data object Allow : BudgetDecision

    /** Пропустить, но в экономном режиме: maxTokens → 600, история → 3 хода. */
    data object AllowEconomy : BudgetDecision

    /** Не отправлять вовсе (used + estimate > budget). reason — код ошибки. */
    data class Block(val reason: String, val used: Long, val budget: Long) : BudgetDecision
}

/**
 * Гейт бюджета: чистая матрица [check]/[ladder] (host-тестируется без БД) плюс
 * живой конструктор с провайдерами (накопитель и SettingsKv подставляет :app).
 * Бюджет 0 или меньше — бюджет ВЫКЛЮЧЕН полностью (industry §7: один общий
 * лимит; пер-эндпоинт — YAGNI).
 */
class BudgetGate(
    private val budgetTokens: () -> Long,
    private val usedTokens: () -> Long,
    private val warnPct: () -> Int = { AiBudget.DEFAULT_WARN_PCT },
) {

    fun decision(estimateTokens: Long): BudgetDecision =
        check(usedTokens(), budgetTokens(), estimateTokens, warnPct())

    fun ladder(): BudgetLadder = ladderNow(usedTokens(), budgetTokens(), warnPct())

    companion object {

        /** Ступень по накопленному расходу (без оценки следующего запроса). */
        fun ladderNow(used: Long, budget: Long, warnPct: Int = AiBudget.DEFAULT_WARN_PCT): BudgetLadder =
            when {
                budget <= 0L -> BudgetLadder.OFF
                used >= budget -> BudgetLadder.BLOCK
                budget > 0L && used * 100L >= budget * 95L -> BudgetLadder.SAVE
                budget > 0L && used * 100L >= budget * warnPct.coerceIn(1, 99) -> BudgetLadder.WARN
                else -> BudgetLadder.OK
            }

        /**
         * Пре-флайт решение (industry §7): блокировать заранее, если
         * `used + estimate > budget` — запрос НЕ отправляется. Ровно `== budget`
         * — ещё проходит (граница включительно). 95 % — экономный режим.
         */
        fun check(
            used: Long,
            budget: Long,
            estimate: Long,
            warnPct: Int = AiBudget.DEFAULT_WARN_PCT,
        ): BudgetDecision {
            if (budget <= 0L) return BudgetDecision.Allow
            if (used + estimate > budget) {
                return BudgetDecision.Block(InferenceError.BUDGET_EXCEEDED, used, budget)
            }
            val save = budget > 0L && used * 100L >= budget * 95L
            return if (save) BudgetDecision.AllowEconomy else BudgetDecision.Allow
        }
    }

    /**
     * Слой B (дешёвая страховка перед post в [RemoteChatClient.execute]):
     * бюджет исчерпан УЖЕ (used >= budget, без оценки следующего запроса) →
     * готовая ошибка; null — пропускать (в т.ч. бюджет выключен).
     */
    fun exhausted(resetDateIso: () -> String = { AiBudget.resetDateIso() }): InferenceError.BudgetExhausted? {
        val budget = budgetTokens()
        if (budget <= 0L) return null
        val used = usedTokens()
        return if (used >= budget) {
            InferenceError.BudgetExhausted(used, budget, resetDateIso())
        } else {
            null
        }
    }
}

/**
 * Профиль типового месяца для рекомендуемого минимума (industry §5):
 * `B_min = D × [ C×(P_chat+O_chat) + S×(P_sum+O_sum) ] + T×(P_tool+O_tool)`,
 * ×1,2 запас на ретраи/оценочность, округление вверх до 50 000.
 * Дефолт — «лёгкий» профиль исследования (1 чат/день ×2000+500, суммаризация
 * 1/7 дня ×2500+300, без tool-циклов) → 150 000 токенов.
 */
data class BudgetFeatures(
    val chatsPerDay: Double = 1.0,
    val promptChatTokens: Int = 2_000,
    val outChatTokens: Int = 500,
    val summariesPerDay: Double = 1.0 / 7.0,
    val promptSumTokens: Int = 2_500,
    val outSumTokens: Int = 300,
    val toolLoopsPerDay: Double = 0.0,
    val tokensPerToolLoop: Int = 2_000,
    val days: Int = 30,
    val margin: Double = 1.2,
)

object Recommendation {

    /** Нижняя граница рекомендации = минимальный пресет (150 000). */
    const val MIN_PRESET = 150_000

    /** Шаг округления рекомендации вверх. */
    const val ROUND_STEP = 50_000

    fun minRecommendation(features: BudgetFeatures = BudgetFeatures()): Int {
        val daily = features.chatsPerDay * (features.promptChatTokens + features.outChatTokens) +
            features.summariesPerDay * (features.promptSumTokens + features.outSumTokens) +
            features.toolLoopsPerDay * features.tokensPerToolLoop
        val raw = daily * features.days * features.margin
        val stepped = ceil(raw / ROUND_STEP).toLong() * ROUND_STEP
        return stepped.coerceAtLeast(MIN_PRESET.toLong()).toInt()
    }
}
