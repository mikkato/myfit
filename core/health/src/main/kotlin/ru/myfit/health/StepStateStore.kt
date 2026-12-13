package ru.myfit.health

/**
 * Хранилище состояния сенсорного счётчика (таблица step_counter_state, ТЗ §4.13,
 * синглтон id=1) и канонических дневных итогов (steps_daily, ТЗ §4.6).
 * Всё состояние сенсора — только здесь, поверх [SqlGateway].
 */
class StepStateStore(private val gateway: SqlGateway) {

    /** Текущее состояние счётчика или null (строки ещё нет). */
    fun loadState(): CounterSnapshot? {
        val rows = gateway.query(
            "SELECT last_raw, boot_count, last_day, last_day_total FROM step_counter_state WHERE id = 1",
        )
        val row = rows.firstOrNull() ?: return null
        return CounterSnapshot(
            lastRaw = (row[0] as Number).toLong(),
            bootCount = (row[1] as Number).toInt(),
            lastDay = row[2] as String,
            lastDayTotal = (row[3] as Number).toInt(),
        )
    }

    fun saveState(snapshot: CounterSnapshot, nowMs: Long) {
        // UPSERT синглтона id=1 (pattern: INSERT OR REPLACE — строка всегда одна).
        gateway.exec(
            """
            INSERT OR REPLACE INTO step_counter_state
                (id, last_raw, boot_count, last_day, last_day_total, updated_at)
            VALUES (1, ?, ?, ?, ?, ?)
            """.trimIndent(),
            listOf(snapshot.lastRaw, snapshot.bootCount, snapshot.lastDay, snapshot.lastDayTotal, nowMs),
        )
    }

    /**
     * Запись канонического итога дня в steps_daily с приоритетом источников
     * (ТЗ §4.6: «одна строка на день; конфликт решается приоритетом активного
     * StepSource, не max()»): перезапись допускается, только если новый источник
     * не ниже рангом ([StepPriority.canOverwrite]).
     */
    fun upsertDaily(
        day: String,
        source: String,
        steps: Int,
        distanceM: Double?,
        activeKcal: Double?,
        nowMs: Long,
    ): Boolean {
        require(steps >= 0) { "шаги не могут быть отрицательными: $steps" }
        require(source in ALLOWED_SOURCES) { "недопустимый источник steps_daily: $source" }
        val existing = gateway.query("SELECT source FROM steps_daily WHERE day = ?", listOf(day))
            .firstOrNull()?.firstOrNull() as String?
        if (!StepPriority.canOverwrite(existing, source)) return false
        gateway.exec(
            """
            INSERT OR REPLACE INTO steps_daily
                (day, source, steps, distance_m, active_kcal, updated_at)
            VALUES (?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            listOf(day, source, steps, distanceM, activeKcal, nowMs),
        )
        return true
    }

    /** Шаги за день из steps_daily; null — строки нет. */
    fun dailySteps(day: String): Int? =
        gateway.query("SELECT steps FROM steps_daily WHERE day = ?", listOf(day))
            .firstOrNull()?.firstOrNull()?.let { (it as Number).toInt() }

    /** Источник канонической строки дня (для чипа источника в Дневнике, UI §4.1). */
    fun dailySource(day: String): String? =
        gateway.query("SELECT source FROM steps_daily WHERE day = ?", listOf(day))
            .firstOrNull()?.firstOrNull() as String?

    companion object {
        // CHECK(steps_daily.source) — значения, принимаемые схемой V01.
        // 'huawei_zip' в схеме нет (CHECK: hc|sensor|zip|manual) → ключ zip (отклонение зафиксировано в отчёте).
        val ALLOWED_SOURCES = setOf("hc", "sensor", "zip", "manual")
    }
}
