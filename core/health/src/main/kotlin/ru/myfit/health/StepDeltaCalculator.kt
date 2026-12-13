package ru.myfit.health

/**
 * Чистая арифметика сенсорного счётчика шагов (ТЗ §4.13/§6.2 Tier 0).
 * `Sensor.TYPE_STEP_COUNTER` — кумулятивный счётчик с момента загрузки:
 * дельта = raw − baseline; перезагрузка определяется как raw < lastRaw
 * → новый baseline, boot_count+1 (схема step_counter_state).
 */
data class CounterSnapshot(
    val lastRaw: Long,
    val bootCount: Int,
    val lastDay: String,
    val lastDayTotal: Int,
)

/** Готовый итог дня для записи в steps_daily. */
data class DayDelta(val day: String, val steps: Int)

object StepDeltaCalculator {

    /**
     * Один сэмпл сенсора: (предыдущее состояние | null при первом запуске,
     * сырое значение счётчика, ключ дня) → (новое состояние, закрытые дни).
     * Закрытый день отдаётся ровно один раз при смене дня или при reboot
     * в другой день; текущий день всегда доступен в [CounterSnapshot.lastDayTotal].
     */
    fun apply(prev: CounterSnapshot?, raw: Long, day: String): Pair<CounterSnapshot, List<DayDelta>> {
        if (prev == null) {
            // Первый запуск: сырьё служит baseline, день стартует с нуля.
            return CounterSnapshot(raw, bootCount = 0, lastDay = day, lastDayTotal = 0) to emptyList()
        }
        if (raw < prev.lastRaw) {
            // Reboot-детект (ТЗ §6.2): raw < last → новый baseline, счёт дня с нуля.
            val closed = if (prev.lastDay != day) {
                listOf(DayDelta(prev.lastDay, prev.lastDayTotal))
            } else {
                emptyList()
            }
            return CounterSnapshot(raw, prev.bootCount + 1, day, 0) to closed
        }
        if (prev.lastDay != day) {
            // Смена суток (граница 04:00 уже учтена в ключе дня).
            val closed = listOf(DayDelta(prev.lastDay, prev.lastDayTotal))
            return CounterSnapshot(raw, prev.bootCount, day, 0) to closed
        }
        val delta = (raw - prev.lastRaw).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
        return CounterSnapshot(raw, prev.bootCount, day, prev.lastDayTotal + delta) to emptyList()
    }
}
