package ru.myfit.health

import java.time.Instant
import java.time.ZoneId

/**
 * Ключ локального дня 'YYYY-MM-DD' с границей суток 04:00 (ТЗ §5.1, A-MINOR):
 * всё до 04:00 morning принадлежит предыдущему дню. Одна функция на весь
 * модуль, чтобы сенсор/импортёр/репозиторий не разъезжались по границе.
 */
object DayKeys {
    /** Порог смены суток, час локального времени (заморожено ТЗ §5.1). */
    const val DAY_START_HOUR = 4

    fun dayKey(epochMs: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        java.time.LocalDateTime
            .ofInstant(Instant.ofEpochMilli(epochMs), zone)
            .minusHours(DAY_START_HOUR.toLong())
            .toLocalDate()
            .toString()
}
