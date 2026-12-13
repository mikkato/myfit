package ru.myfit.nutrition

import java.time.LocalDate

/**
 * Чистая сборка ряда для вес-графика (ТЗ §3.2/§9.1, UI-DOC §8.7, A-M4):
 * дневное усреднение ([BodyAssess.collapseByDay] — дубли source схлопываются
 * средним), EMA-7 на ПОЛНОЙ истории ([BodyAssess.ema7] на префиксах — ряд
 * EMA не зависит от окна показа), плато ([BodyAssess.isPlateau], 14 дней
 * ±5 %), точка цели (profiles.goal_weight_kg) и окно 30/90 дней.
 * Никаких новых формул — только композиция BodyAssess (не дублировать).
 */
object WeightTrend {

    /** Полосы переключателя графика (ТЗ §3.2: 30/90 дней). */
    const val RANGE_30 = 30
    const val RANGE_90 = 90

    /** Точка входа ряда (зеркало строки weight_log без зависимости от БД). */
    data class Entry(
        val id: Long,
        val day: String,
        val weightKg: Double,
        val source: String,
        val createdAt: Long,
    )

    /** Готовый к отрисовке ряд: дни/факт/EMA (по дням), цель, флаг плато. */
    data class Series(
        val days: List<String>,
        val weights: List<Double>,
        val ema: List<Double>,
        val goalKg: Double?,
        val plateau: Boolean,
    ) {
        companion object {
            val Empty = Series(emptyList(), emptyList(), emptyList(), null, false)
        }
    }

    /**
     * Полный ряд из записей (любой source). EMA считается по всей истории,
     * плато — по полному EMA-ряду ([BodyAssess.isPlateau] сам берёт хвост
     * окна); [goalKg] — только точка отрисовки (null — линия цели не нужна).
     */
    fun series(entries: List<Entry>, goalKg: Double?): Series {
        val collapsed = BodyAssess.collapseByDay(
            entries.map { BodyAssess.WeightPoint(it.day, it.weightKg) },
        )
        if (collapsed.isEmpty()) return Series.Empty.copy(goalKg = goalKg)
        val weights = collapsed.map { it.weightKg }
        // EMA на префиксах = канонический EMA-ряд (определение через ema7,
        // без дублирования формулы; история веса мала, O(n²) безвреден).
        val ema = weights.indices.map { i -> BodyAssess.ema7(weights.take(i + 1)) ?: weights[i] }
        return Series(
            days = collapsed.map { it.day },
            weights = weights,
            ema = ema,
            goalKg = goalKg,
            plateau = BodyAssess.isPlateau(ema),
        )
    }

    /**
     * Окно показа: последние [rangeDays] суток от [todayKey] (сутки 04:00 —
     * ключ считает вызывающий). EMA-значения берются из полного ряда, поэтому
     * усечение окна не искажает тренд.
     */
    fun window(series: Series, rangeDays: Int, todayKey: String): Series {
        if (series.days.isEmpty()) return series
        val from = LocalDate.parse(todayKey).minusDays((rangeDays - 1).toLong()).toString()
        val idx = series.days.indices.filter { series.days[it] >= from }
        return Series(
            days = idx.map { series.days[it] },
            weights = idx.map { series.weights[it] },
            ema = idx.map { series.ema[it] },
            goalKg = series.goalKg,
            plateau = series.plateau,
        )
    }

    /**
     * Разбор поля «Вес, кг» диалога: запятая = разделитель, диапазон
     * 0,1..300 кг (ТЗ A-M4); мусор/вне диапазона → null (UI показывает
     * русскую ошибку, сырое исключение не выходит наружу).
     */
    fun parseKg(raw: String): Double? {
        val v = raw.trim().replace(',', '.').toDoubleOrNull() ?: return null
        if (v.isNaN() || v.isInfinite()) return null
        return if (v in 0.1..300.0) v else null
    }
}
