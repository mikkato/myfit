package ru.myfit.inference

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/**
 * Чистая матрица бюджета (research token-budget): пре-флайт решение
 * [BudgetGate.check] (выкл/ok/80/95 economy/блок/границы), лестница, период
 * 'YYYY-MM' на границе месяца, дата сброса, рекомендуемый минимум (industry §5).
 */
class AiBudgetTest {

    private val utc = ZoneId.of("UTC")

    // ── check: used/estimate против budget ───────────────────────────────────

    @Test
    fun `бюджет выключен — всегда Allow`() {
        assertEquals(BudgetDecision.Allow, BudgetGate.check(used = 9_999_999L, budget = 0L, estimate = 1L))
        assertEquals(BudgetDecision.Allow, BudgetGate.check(used = 5L, budget = -1L, estimate = 1L))
    }

    @Test
    fun `низкий расход — Allow без экономии`() {
        assertEquals(BudgetDecision.Allow, BudgetGate.check(used = 100L, budget = 1000L, estimate = 100L))
    }

    @Test
    fun `порог 95 — AllowEconomy`() {
        // used 950 из 1000 — ровно 95 % → экономный режим (оценка мала, не блок).
        assertEquals(BudgetDecision.AllowEconomy, BudgetGate.check(used = 950L, budget = 1000L, estimate = 10L))
    }

    @Test
    fun `used плюс estimate ровно равен budget — ещё Allow`() {
        // Граница включительно: блокируем только при used + estimate > budget.
        assertEquals(BudgetDecision.Allow, BudgetGate.check(used = 900L, budget = 1000L, estimate = 100L))
    }

    @Test
    fun `used плюс estimate больше budget на один — Block`() {
        val decision = BudgetGate.check(used = 900L, budget = 1000L, estimate = 101L)
        assertTrue("ожидался Block, получили $decision", decision is BudgetDecision.Block)
        val block = decision as BudgetDecision.Block
        assertEquals(InferenceError.BUDGET_EXCEEDED, block.reason)
        assertEquals(900L, block.used)
        assertEquals(1000L, block.budget)
    }

    @Test
    fun `блок важнее экономии на ступени 95`() {
        // used уже 950, запрос оценён в 60 — превышение, не AllowEconomy.
        assertTrue(BudgetGate.check(950L, 1000L, 60L) is BudgetDecision.Block)
    }

    // ── лестница ──────────────────────────────────────────────────────────────

    @Test
    fun `лестница — выкл ок 80 95 стоп`() {
        assertEquals(BudgetLadder.OFF, BudgetGate.ladderNow(used = 0L, budget = 0L))
        assertEquals(BudgetLadder.OK, BudgetGate.ladderNow(used = 799L, budget = 1000L))
        assertEquals(BudgetLadder.WARN, BudgetGate.ladderNow(used = 800L, budget = 1000L))
        assertEquals(BudgetLadder.SAVE, BudgetGate.ladderNow(used = 950L, budget = 1000L))
        assertEquals(BudgetLadder.BLOCK, BudgetGate.ladderNow(used = 1000L, budget = 1000L))
        assertEquals(BudgetLadder.BLOCK, BudgetGate.ladderNow(used = 1200L, budget = 1000L))
    }

    @Test
    fun `порог предупреждения настраиваемый`() {
        assertEquals(BudgetLadder.OK, BudgetGate.ladderNow(used = 800L, budget = 1000L, warnPct = 90))
        assertEquals(BudgetLadder.WARN, BudgetGate.ladderNow(used = 900L, budget = 1000L, warnPct = 90))
    }

    // ── слой B: exhausted ────────────────────────────────────────────────────

    @Test
    fun `exhausted — истина только при fully исчерпанном включенном бюджете`() {
        val off = BudgetGate(budgetTokens = { 0L }, usedTokens = { 10L })
        assertNull(off.exhausted { "2027-01-01" })
        val ok = BudgetGate(budgetTokens = { 1000L }, usedTokens = { 999L })
        assertNull(ok.exhausted { "2027-01-01" })
        val out = BudgetGate(budgetTokens = { 1000L }, usedTokens = { 1000L })
        val error = out.exhausted { "2027-01-01" }
        assertTrue(error != null)
        assertEquals(InferenceError.BUDGET_EXCEEDED, error!!.code)
        // Русская строка — канон ux §3.4 (без вины, с датой и списком что живо).
        assertTrue(error.userMessage.contains("Месячный бюджет ИИ исчерпан"))
        assertTrue(error.userMessage.contains("до 1 января"))
        assertTrue(error.userMessage.contains("Доступно без ИИ"))
    }

    // ── период/сброс ─────────────────────────────────────────────────────────

    @Test
    fun `periodKeyOf — граница месяца и года`() {
        // 2026-12-31T23:59:59Z → декабрь; +1 секунда → январь следующего года.
        val lastSec = java.time.ZonedDateTime.of(
            2026, 12, 31, 23, 59, 59, 0, utc,
        ).toInstant().toEpochMilli()
        assertEquals("2026-12", AiBudget.periodKeyOf(lastSec, utc))
        assertEquals("2027-01", AiBudget.periodKeyOf(lastSec + 1_000L, utc))
    }

    @Test
    fun `periodKeyOf — таймзон сдвигает границу`() {
        // Полночь UTC в UTC+3 — уже 03:00 следующего дня: ключ считается ЛОКАЛЬНО.
        val midnightUtc = java.time.ZonedDateTime.of(2026, 11, 30, 22, 30, 0, 0, utc)
            .toInstant().toEpochMilli()
        assertEquals("2026-11", AiBudget.periodKeyOf(midnightUtc, utc))
        // 2026-11-30 22:30 UTC = 2026-12-01 01:30 в UTC+3 → декабрь.
        assertEquals("2026-12", AiBudget.periodKeyOf(midnightUtc, ZoneId.of("UTC+03:00")))
    }

    @Test
    fun `monthLengthDays и resetDateOf`() {
        assertEquals(31, AiBudget.monthLengthDays("2026-12"))
        assertEquals(28, AiBudget.monthLengthDays("2026-02"))
        assertEquals(29, AiBudget.monthLengthDays("2028-02"))
        assertEquals("2027-01-01", AiBudget.resetDateOf("2026-12")?.toString())
        assertEquals("2026-01-01", AiBudget.resetDateOf("2025-12")?.toString())
    }

    @Test
    fun `precheckTokens — эвристика 2,5 знака плюс резерв maxTokens`() {
        val messages = listOf(ChatMessage(role = Role.USER, content = "a".repeat(250)))
        // 250/2.5 = 100 токенов промпта + 50 резерв = 150.
        assertEquals(150L, AiBudget.precheckTokens(null, messages, maxTokens = 50))
        // Пустой запрос — только резерв.
        assertEquals(50L, AiBudget.precheckTokens(null, emptyList(), maxTokens = 50))
        // Системный промпт входит в оценку.
        val withSystem = AiBudget.precheckTokens("s".repeat(25), messages, maxTokens = 0)
        assertEquals(110L, withSystem) // 250+25=275 → ceil(110)
    }

    // ── рекомендуемый минимум (industry §5) ─────────────────────────────────

    @Test
    fun `minRecommendation — лёгкий профиль даёт 150 000`() {
        // 30 × [1×(2000+500) + 1/7×(2500+300)] × 1,2 ≈ 104 485 → шаг 150 000 (нижний пресет).
        assertEquals(150_000, Recommendation.minRecommendation(BudgetFeatures()))
    }

    @Test
    fun `minRecommendation — активный профиль roundup до миллиона`() {
        val active = BudgetFeatures(
            chatsPerDay = 4.0,
            promptChatTokens = 3_000,
            outChatTokens = 500,
            summariesPerDay = 0.0,
            toolLoopsPerDay = 6.0,
            tokensPerToolLoop = 2_000,
        )
        // 30 × [4×3500 + 6×2000] × 1,2 = 936 000 → вверх до 950 000.
        assertEquals(950_000, Recommendation.minRecommendation(active))
    }
}
