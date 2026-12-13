package ru.myfit.model

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Граница суток — 04:00 локального времени (ТЗ §5.1 п.0, v1.1 A-MINOR):
 * «сегодня» и ключ `day` считаются от локального порога 04:00, а не от полуночи:
 * поздний ужин в 01:30 попадает в предыдущий день. Часы угадывания приёма
 * пищи (MealType.guessByHour, ТЗ §5.3) при этом НЕ сдвигаются.
 *
 * Чистый java.time — host-тестируется (DayBoundaryTest); зона передаётся
 * там, где момент задан как instant (ZoneId → локальное время).
 */
object DayBoundary {

    /** Порог смены суток, час локального времени (заморожено: 04:00). */
    const val DAY_START_HOUR: Int = 4

    /**
     * Ключ «сегодня» для момента [now] (локальное время): при часе < 04:00 —
     * вчерашняя дата (00:00–03:59:59.x принадлежат предыдущим суткам).
     */
    fun todayKey(now: LocalDateTime): LocalDate = shift(now)

    /** Ключ «сегодня» с явной зоной: локальное время берётся в [zone]. */
    fun todayKey(now: LocalDateTime, zone: ZoneId): LocalDate =
        shift(now.atZone(zone).toLocalDateTime())

    /** Ключ дня для произвольного момента (локальное время). */
    fun dayKeyOf(dateTime: LocalDateTime): LocalDate = shift(dateTime)

    /** Ключ дня для момента с явной зоной. */
    fun dayKeyOf(dateTime: LocalDateTime, zone: ZoneId): LocalDate =
        shift(dateTime.atZone(zone).toLocalDateTime())

    /** Строковый ключ 'YYYY-MM-DD' (формат колонки day, ТЗ §4). */
    fun dayKeyString(dateTime: LocalDateTime): String = shift(dateTime).toString()

    private fun shift(dt: LocalDateTime): LocalDate =
        if (dt.hour < DAY_START_HOUR) dt.toLocalDate().minusDays(1) else dt.toLocalDate()
}
