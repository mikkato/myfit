package ru.myfit.health

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** Табличная проверка NEAT-оценок (stride=рост×0.415, MET-нетто-формула). */
class NeatEstimatorTest {

    @Test
    fun `stride from height`() {
        // 175 см × 0.415 = 72.625 см = 0.72625 м
        assertEquals(0.72625, NeatEstimator.strideMeters(175.0), 1e-12)
        assertEquals(0.0, NeatEstimator.distanceMeters(0, 175.0), 1e-12)
        // 10 000 шагов × 0.72625 м = 7262.5 м
        assertEquals(7262.5, NeatEstimator.distanceMeters(10_000, 175.0), 1e-6)
    }

    @Test
    fun `active kcal table`() {
        // kcal = (4.0−1) × 3.5 × W / 200 × (distance/80)
        data class Case(val steps: Int, val h: Double, val w: Double, val kcal: Double)
        val cases = listOf(
            Case(0, 175.0, 80.0, 0.0),
            Case(10_000, 175.0, 80.0, 3.0 * 3.5 * 80.0 / 200.0 * (7262.5 / 80.0)),
            Case(5_000, 160.0, 60.0, 3.0 * 3.5 * 60.0 / 200.0 * (5000 * 0.415 * 160 / 100 / 80)),
            Case(20_000, 190.0, 100.0, 3.0 * 3.5 * 100.0 / 200.0 * (20000 * 0.415 * 190 / 100 / 80)),
        )
        for (c in cases) {
            assertEquals(
                "шаги=${c.steps} рост=${c.h} вес=${c.w}",
                c.kcal, NeatEstimator.activeKcal(c.steps, c.h, c.w), 1e-9,
            )
        }
    }

    @Test
    fun `guards`() {
        runCatching { NeatEstimator.strideMeters(0.0) }.onSuccess { error("рост 0 должен отклоняться") }
        runCatching { NeatEstimator.distanceMeters(-1, 175.0) }.onSuccess { error("−1 шаг должен отклоняться") }
        runCatching { NeatEstimator.activeKcal(100, 175.0, 10.0) }.onSuccess { error("вес 10 кг вне схемы") }
    }
}

/** Выбор следующего срабатывания/правило daily (ТЗ §4.15). */
class ReminderTriggerTest {

    private val kyiv = ZoneId.of("Europe/Kyiv") // фиксированная зона — тест не зависит от машины

    private fun ms(y: Int, mo: Int, d: Int, h: Int, mi: Int, zone: ZoneId = kyiv): Long =
        LocalDateTime.of(y, mo, d, h, mi).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun `parse time local`() {
        assertEquals(LocalTime.of(21, 30), parseTimeLocal("21:30"))
        assertEquals(LocalTime.of(8, 0), parseTimeLocal("8:00"))
        assertEquals(LocalTime.of(21, 30), parseTimeLocal(" 21:30 "))
        assertEquals(null, parseTimeLocal(null))
        assertEquals(null, parseTimeLocal("25:00"))
        assertEquals(null, parseTimeLocal("21-30"))
        assertEquals(null, parseTimeLocal("21:60"))
        assertEquals(null, parseTimeLocal("abc"))
    }

    @Test
    fun `next trigger today or tomorrow`() {
        val dinner = LocalTime.of(21, 30)
        // 15:00 сегодня → сегодня 21:30
        val now1 = LocalDateTime.of(2026, 12, 13, 15, 0)
        assertEquals(ms(2026, 12, 13, 21, 30), nextTriggerMs(dinner, now1, kyiv))
        // 22:00 сегодня → завтра 21:30
        val now2 = LocalDateTime.of(2026, 12, 13, 22, 0)
        assertEquals(ms(2026, 12, 14, 21, 30), nextTriggerMs(dinner, now2, kyiv))
        // ровно в момент срабатывания — уже наступило → завтра
        val now3 = LocalDateTime.of(2026, 12, 13, 21, 30)
        assertEquals(ms(2026, 12, 14, 21, 30), nextTriggerMs(dinner, now3, kyiv))
    }

    @Test
    fun `kind overload falls back to default time`() {
        val nowMs = ms(2026, 12, 13, 6, 0)
        // weigh_in по умолчанию 08:00 → сегодня 08:00
        assertEquals(ms(2026, 12, 13, 8, 0), nextTriggerMs(ReminderKind.WEIGH_IN, null, nowMs, kyiv))
        // мусор в time_local → дефолт
        assertEquals(ms(2026, 12, 13, 8, 0), nextTriggerMs(ReminderKind.WEIGH_IN, " nonsense ", nowMs, kyiv))
        // своё время перебивает дефолт: 05:00 уже прошло → завтра
        assertEquals(ms(2026, 12, 14, 5, 0), nextTriggerMs(ReminderKind.WEIGH_IN, "05:00", nowMs, kyiv))
    }

    @Test
    fun `shouldFireToday rule`() {
        val dinner = LocalTime.of(21, 30)
        val before = LocalDateTime.of(2026, 12, 13, 21, 29)
        val at = LocalDateTime.of(2026, 12, 13, 21, 30)
        assertEquals(false, shouldFireToday(dinner, before, lastFiredDay = null))
        assertEquals(true, shouldFireToday(dinner, at, lastFiredDay = null))
        assertEquals(true, shouldFireToday(dinner, at.plusMinutes(3), lastFiredDay = "2026-12-12"))
        assertEquals(false, shouldFireToday(dinner, at.plusMinutes(3), lastFiredDay = "2026-12-13"))
    }

    @Test
    fun `reminder store round_trip`() {
        val store = ReminderStore(JdbcSqlGateway(openSchemaV01Connection()))
        assertEquals(emptyList<ReminderRow>(), store.all())
        store.set(ReminderKind.DINNER_LOG, enabled = true, timeLocal = "21:30")
        store.set(ReminderKind.WEIGH_IN, enabled = false, timeLocal = null)
        val rows = store.all().associateBy({ it.kind }, { it })
        assertEquals(true, rows.getValue(ReminderKind.DINNER_LOG).enabled)
        assertEquals("21:30", rows.getValue(ReminderKind.DINNER_LOG).timeLocal)
        assertEquals(false, rows.getValue(ReminderKind.WEIGH_IN).enabled)
        assertEquals(null, rows.getValue(ReminderKind.WEIGH_IN).timeLocal)
        // повторный set — REPLACE, не дубль
        store.set(ReminderKind.DINNER_LOG, enabled = false, timeLocal = "22:00")
        assertEquals(2, store.all().size)
        assertEquals(false, store.find(ReminderKind.DINNER_LOG)!!.enabled)
        // некорректное время отклоняется
        runCatching { store.set(ReminderKind.DINNER_LOG, true, "99:99") }
            .onSuccess { error("99:99 должен отклоняться") }
    }
}
