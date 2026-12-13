package ru.myfit.health

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Дельта-логика TYPE_STEP_COUNTER: baseline, накопление, смена дня (04:00 уже
 * в ключе), reboot-детект raw < last → новый baseline + boot_count (ТЗ §4.13/§6.2,
 * ТЗ §11.2 «дельта-шаги с reboot-кейсом»).
 */
class StepDeltaCalculatorTest {

    @Test
    fun `first sample becomes baseline with zero day total`() {
        val (state, closed) = StepDeltaCalculator.apply(null, raw = 50_000, day = "2026-12-13")
        assertEquals(50_000L, state.lastRaw)
        assertEquals(0, state.bootCount)
        assertEquals("2026-12-13", state.lastDay)
        assertEquals(0, state.lastDayTotal)
        assertTrue(closed.isEmpty())
    }

    @Test
    fun `accumulates deltas within a day`() {
        var (state, closed) = StepDeltaCalculator.apply(null, 1000, "d1")
        var (s2, c2) = StepDeltaCalculator.apply(state, 1400, "d1")
        state = s2; closed += c2
        var (s3, c3) = StepDeltaCalculator.apply(state, 1450, "d1")
        state = s3; closed += c3
        assertEquals(450, state.lastDayTotal)
        assertTrue(closed.isEmpty())
    }

    @Test
    fun `day rollover closes previous day once`() {
        val (s1, _) = StepDeltaCalculator.apply(null, 1000, "d1")
        val (s2, closed) = StepDeltaCalculator.apply(s1, 1800, "d2")
        assertEquals(listOf(DayDelta("d1", 0)), closed)
        assertEquals("d2", s2.lastDay)
        assertEquals(0, s2.lastDayTotal)
        assertEquals(1800L, s2.lastRaw)
    }

    @Test
    fun `reboot resets baseline and increments boot count`() {
        val (s1, _) = StepDeltaCalculator.apply(null, 9000, "d1")
        val (s2, c1) = StepDeltaCalculator.apply(s1, 4000, "d1")
        assertEquals(0, c1.size) // reboot в тот же день день не закрывает
        assertEquals(1, s2.bootCount)
        assertEquals(4000L, s2.lastRaw)
        assertEquals(0, s2.lastDayTotal)
        val (s3, _) = StepDeltaCalculator.apply(s2, 4123, "d1")
        assertEquals(123, s3.lastDayTotal)
        assertEquals(1, s3.bootCount)
    }

    @Test
    fun `reboot in new day closes previous day with its total`() {
        val (s1, _) = StepDeltaCalculator.apply(null, 9000, "d1")
        val (s2, _) = StepDeltaCalculator.apply(s1, 9800, "d1")
        val (s3, closed) = StepDeltaCalculator.apply(s2, 100, "d2")
        assertEquals(listOf(DayDelta("d1", 800)), closed)
        assertEquals(1, s3.bootCount)
        assertEquals("d2", s3.lastDay)
    }

    @Test
    fun `equal raw is a no_op delta`() {
        val (s1, _) = StepDeltaCalculator.apply(null, 700, "d1")
        val (s2, closed) = StepDeltaCalculator.apply(s1, 700, "d1")
        assertEquals(0, s2.lastDayTotal)
        assertTrue(closed.isEmpty())
    }
}

/** Последовательность boot-кейсов через хранилище (state persist/reload). */
class StepStateStoreTest {

    private fun store() = StepStateStore(JdbcSqlGateway(openSchemaV01Connection()))

    @Test
    fun `state round_trips through sqlite`() {
        val s = store()
        assertNull(s.loadState())
        s.saveState(CounterSnapshot(lastRaw = 42, bootCount = 1, lastDay = "d", lastDayTotal = 7), nowMs = 1)
        val loaded = s.loadState()!!
        assertEquals(42L, loaded.lastRaw)
        assertEquals(1, loaded.bootCount)
        assertEquals("d", loaded.lastDay)
        assertEquals(7, loaded.lastDayTotal)
        // UPSERT синглтона — повторный save перезаписывает, строка остаётся одна.
        s.saveState(CounterSnapshot(43, 1, "d", 8), nowMs = 2)
        assertEquals(43L, s.loadState()!!.lastRaw)
    }

    @Test
    fun `priority protects stronger source rows`() {
        val s = store()
        assertTrue(s.upsertDaily("d1", "sensor", 100, null, null, nowMs = 1))
        // zip сильнее sensor — перезаписывает
        assertTrue(s.upsertDaily("d1", "zip", 120, null, null, nowMs = 2))
        assertEquals(120, s.dailySteps("d1"))
        // sensor слабее zip — не перетирает (ТЗ §4.6: приоритет, не max())
        assertTrue(!s.upsertDaily("d1", "sensor", 999, null, null, nowMs = 3))
        assertEquals(120, s.dailySteps("d1"))
        // manual ещё сильнее — может
        assertTrue(s.upsertDaily("d1", "manual", 150, null, null, nowMs = 4))
        assertEquals("manual", s.dailySource("d1"))
    }

    @Test
    fun `rejects bad source and negative steps`() {
        val s = store()
        runCatching { s.upsertDaily("d1", "huawei_zip", 1, null, null, 1) }
            .onSuccess { error("CHECK-ключ huawei_zip должен был отклоняться") }
        runCatching { s.upsertDaily("d1", "sensor", -1, null, null, 1) }
            .onSuccess { error("отрицательные шаги должны отклоняться") }
    }

    @Test
    fun `boot sequence end_to_end persists closed days`() {
        val s = store()
        var state = s.loadState()
        var closed = listOf<DayDelta>()
        // день 2026-12-01: шаги; reboot; новый день 2026-12-02 закрывает предыдущий.
        for (raw in listOf(1000L, 1500L)) {
            val (st, c) = StepDeltaCalculator.apply(state, raw, "2026-12-01")
            state = st; closed += c
            s.saveState(st, nowMs = raw)
        }
        val (st2, c2) = StepDeltaCalculator.apply(state, 200, "2026-12-02")
        state = st2; closed += c2
        s.saveState(st2, nowMs = 200)
        for (d in closed + DayDelta(state.lastDay, state.lastDayTotal)) {
            s.upsertDaily(d.day, "sensor", d.steps, null, null, 2)
        }
        assertEquals(500, s.dailySteps("2026-12-01"))
        assertEquals(0, s.dailySteps("2026-12-02"))
        assertEquals(1, s.loadState()!!.bootCount)
        assertEquals(200L, s.loadState()!!.lastRaw)
    }
}
