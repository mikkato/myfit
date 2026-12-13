package ru.myfit.model

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Граница суток 04:00 (ТЗ §5.1 п.0): табличные кейсы 03:59 / 04:00 / полночь,
 * зона передаётся явно (тест не зависит от таймзоны устройства).
 */
class DayBoundaryTest {

    private val moscow = ZoneId.of("Europe/Moscow")

    private fun dt(y: Int = 2026, mo: Int = 12, d: Int, h: Int = 0, mi: Int = 0) =
        LocalDateTime.of(y, mo, d, h, mi)

    @Test
    fun `03 59 belongs to yesterday`() {
        assertEquals(
            "2026-12-12",
            DayBoundary.dayKeyOf(dt(d = 13, h = 3, mi = 59)).toString(),
        )
        assertEquals(
            "2026-12-12",
            DayBoundary.todayKey(dt(d = 13, h = 3, mi = 59), moscow).toString(),
        )
    }

    @Test
    fun `03 59 59 still yesterday (last second before threshold)`() {
        assertEquals(
            "2026-12-12",
            DayBoundary.dayKeyOf(LocalDateTime.of(2026, 12, 13, 3, 59, 59, 999_999_999)).toString(),
        )
    }

    @Test
    fun `04 00 sharp belongs to today`() {
        assertEquals(
            "2026-12-13",
            DayBoundary.dayKeyOf(dt(d = 13, h = 4, mi = 0)).toString(),
        )
        assertEquals(
            "2026-12-13",
            DayBoundary.todayKey(dt(d = 13, h = 4), moscow).toString(),
        )
    }

    @Test
    fun `midnight belongs to yesterday`() {
        // Полночь 00:00 — начало календарных суток, но для приложения это ещё
        // «позавчерашний вечер»: ключ предыдущего дня.
        assertEquals("2026-12-12", DayBoundary.dayKeyOf(dt(d = 13, h = 0)).toString())
        assertEquals("2026-12-12", DayBoundary.todayKey(dt(d = 13, h = 0, mi = 30)).toString())
    }

    @Test
    fun `late evening and afternoon stay today`() {
        assertEquals("2026-12-13", DayBoundary.dayKeyOf(dt(d = 13, h = 23, mi = 59)).toString())
        assertEquals("2026-12-13", DayBoundary.dayKeyOf(dt(d = 13, h = 12)).toString())
    }

    @Test
    fun `dayKeyString formats YYYY_MM_DD`() {
        assertEquals("2026-12-12", DayBoundary.dayKeyString(dt(d = 13, h = 2)))
    }

    @Test
    fun `threshold constant frozen at 04 00`() {
        assertEquals(4, DayBoundary.DAY_START_HOUR)
    }

    @Test
    fun `zone overload uses local time in given zone`() {
        // 2026-12-13 01:30 локального времени Москвы → ключ 12-го (до порога),
        // независимо от того, что в UTC этот момент ещё 12-е 22:30 (тоже <04).
        assertEquals(
            "2026-12-12",
            DayBoundary.dayKeyOf(dt(d = 13, h = 1, mi = 30), moscow).toString(),
        )
        // UTC-момент 03:30 того же числа → тоже 12-е.
        assertEquals(
            "2026-12-12",
            DayBoundary.dayKeyOf(dt(d = 13, h = 3, mi = 30), ZoneId.of("UTC")).toString(),
        )
    }
}
