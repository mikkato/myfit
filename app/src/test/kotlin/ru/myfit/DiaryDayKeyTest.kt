package ru.myfit

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime

/**
 * Ключ «сегодня» в Дневнике — сутки 04:00 (DayBoundary, ТЗ §5.1 п.0), не
 * LocalDate.now(): 03:59 — ещё «вчера», 04:00 — уже «сегодня».
 */
class DiaryDayKeyTest {

    @Test
    fun `before 04 - yesterday key`() {
        assertEquals(
            "2026-12-12",
            DiaryDayKey.keyAt(LocalDateTime.of(2026, 12, 13, 3, 59, 59)),
        )
    }

    @Test
    fun `from 04 - today key`() {
        assertEquals(
            "2026-12-13",
            DiaryDayKey.keyAt(LocalDateTime.of(2026, 12, 13, 4, 0, 0)),
        )
        assertEquals(
            "2026-12-13",
            DiaryDayKey.keyAt(LocalDateTime.of(2026, 12, 13, 23, 59)),
        )
    }
}
