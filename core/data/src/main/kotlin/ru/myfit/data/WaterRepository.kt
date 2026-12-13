package ru.myfit.data

/**
 * Вода за сутки (water_log, V3 13.12): накопление кнопкой «+250 мл» на
 * Дашборде Дневника. Одна строка на день (PK day), ml — суммарно миллилитров.
 * Паттерн WeightRepository/VitalsRepository: узкий [SqlGateway], host-тесты
 * на sqlite-jdbc поверх того же MyFitSchemaV01.
 */
class WaterRepository(private val gateway: SqlGateway) {

    /** Миллилитры за день 'YYYY-MM-DD'; нет строки — 0 («не пил ещё» легитимно). */
    fun mlFor(day: String): Int =
        gateway.query("SELECT ml FROM water_log WHERE day = ?", listOf(day))
            .firstOrNull()
            ?.let { (it[0] as Number).toInt() }
            ?: 0

    /**
     * Прибавить ml к суткам — один атомарный UPSERT. Вставку нового дня
     * коэрцим MAX(0, ?) (CHECK ml >= 0 — второй рубеж), накопление считает
     * СЫРЫМ ml: MAX(0, ml_сутки + ml) — отрицательный итог coerцится в ноль
     * (сырой параметр второй раз, не excluded: тот уже прошёл вставочный MAX).
     */
    fun addMl(day: String, ml: Int, nowMs: Long = System.currentTimeMillis()) {
        gateway.exec(
            """
            INSERT INTO water_log (day, ml, updated_at)
            VALUES (?, MAX(0, ?), ?)
            ON CONFLICT(day) DO UPDATE SET
                ml         = MAX(0, water_log.ml + ?),
                updated_at = excluded.updated_at
            """.trimIndent(),
            listOf(day, ml, nowMs, ml),
        )
    }

    /** Выставить точное значение суток (правка/отмена), не ниже нуля. */
    fun setMl(day: String, ml: Int, nowMs: Long = System.currentTimeMillis()) {
        gateway.exec(
            """
            INSERT INTO water_log (day, ml, updated_at)
            VALUES (?, ?, ?)
            ON CONFLICT(day) DO UPDATE SET
                ml         = excluded.ml,
                updated_at = excluded.updated_at
            """.trimIndent(),
            listOf(day, ml.coerceAtLeast(0), nowMs),
        )
    }
}
