package ru.myfit.data

/**
 * Общий ranged-читатель суточных рядов для «Динамики» (CHARTS-DESIGN §4).
 * Только SELECT, без записи. Ключи дней 'YYYY-MM-DD'.
 *
 * Не дублируется: `sleep_daily` читает [SleepRepository.range], `vitals_daily`
 * — [VitalsRepository.range], вес — [WeightRepository.all] (EMA по полной
 * истории). Здесь — только шаги (`steps_daily`), ккал/БЖУ по дням
 * (`food_entries`, GROUP BY — дословно образец
 * `core/reports/collect/NutritionCollector.kt:120-138`, замороженного
 * модуля детей) и ступенчатая линия нормы (`norms_daily`).
 */
class TrendRepository(private val gateway: SqlGateway) {

    /** Суточный шаг (steps_daily). Отсутствующая строка — дыра (C-4),
     *  строка steps = 0 — реальный ноль. distance_m/active_kcal почти всегда
     *  NULL в источниках (честный null, дашборд 13.12). */
    data class StepsDay(
        val day: String,
        val steps: Int,
        val source: String,
        val distanceM: Int? = null,
        val activeKcal: Int? = null,
    )

    /** Суточный итог дневника (food_entries, soft-delete исключён).
     *  Отсутствующий день — дыра, а не ноль (в отличие от dayTotals
     *  одного дня Дневника, где 0 легитимен как «ел 0»). */
    data class NutritionDay(
        val day: String,
        val kcal: Double,
        val proteinG: Double,
        val fatG: Double,
        val carbG: Double,
    )

    /**
     * Шаги: SELECT day, steps, source FROM steps_daily
     * WHERE day >= ? AND day <= ? ORDER BY day ASC.
     * Дней без строки в ответе нет — дыры достраивает TrendMath.binByDay.
     */
    fun stepsRange(fromDay: String, toDay: String): List<StepsDay> =
        gateway.query(
            """
            SELECT day, steps, source, distance_m, active_kcal
            FROM steps_daily
            WHERE day >= ? AND day <= ?
            ORDER BY day ASC
            """.trimIndent(),
            listOf(fromDay, toDay),
        ).map { r ->
            StepsDay(
                day = r[0] as String,
                steps = (r[1] as Number).toInt(),
                source = r[2] as String,
                distanceM = (r[3] as Number?)?.toInt(),
                activeKcal = (r[4] as Number?)?.toInt(),
            )
        }

    /**
     * Ккал/БЖУ по дням: канон soft-delete (deleted_at IS NULL) и GROUP BY
     * дословно по образцу NutritionCollector.dailyTotals
     * (core/reports/collect/NutritionCollector.kt:120-138).
     */
    fun nutritionRange(fromDay: String, toDay: String): List<NutritionDay> =
        gateway.query(
            """
            SELECT day, COALESCE(SUM(kcal),0), COALESCE(SUM(protein_g),0),
                   COALESCE(SUM(fat_g),0), COALESCE(SUM(carb_g),0)
            FROM food_entries
            WHERE day >= ? AND day <= ? AND deleted_at IS NULL
            GROUP BY day ORDER BY day ASC
            """.trimIndent(),
            listOf(fromDay, toDay),
        ).map { r ->
            NutritionDay(
                day = r[0] as String,
                kcal = (r[1] as Number).toDouble(),
                proteinG = (r[2] as Number).toDouble(),
                fatG = (r[3] as Number).toDouble(),
                carbG = (r[4] as Number).toDouble(),
            )
        }

    /** Ступенчатая линия нормы: SELECT day, target_kcal FROM norms_daily
     *  WHERE day >= ? AND day <= ? ORDER BY day ASC -> Map<day, kcal>.
     *  Разрежена: дней без нормы в map нет (линия идёт только по дням с
     *  нормой — CHARTS-DESIGN §5.2). */
    fun normTargetsRange(fromDay: String, toDay: String): Map<String, Double> =
        gateway.query(
            """
            SELECT day, target_kcal
            FROM norms_daily
            WHERE day >= ? AND day <= ?
            ORDER BY day ASC
            """.trimIndent(),
            listOf(fromDay, toDay),
        ).associate { r ->
            (r[0] as String) to (r[1] as Number).toDouble()
        }
}
