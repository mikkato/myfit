package ru.myfit.reports.collect

import ru.myfit.reports.BriefSection
import ru.myfit.reports.Fmt
import ru.myfit.reports.ReportRange
import ru.myfit.reports.SqlGateway

/**
 * Сборщик витальных показателей (§1.4/§2.2): read-only ranged-SELECT по
 * vitals_daily (колонки — контракт MyFitSchemaV01:368-387; VitalsRepository не
 * дёргаем). Тренд «снижается/ровно/растёт» считается приложением, в brief
 * ложится готовой строкой. Пусто/исключение → замороженная строка деградации.
 */
class VitalsCollector(private val gateway: SqlGateway) {

    /** Замороженная строка деградации (§1.4). */
    val noDataLine = "Данных о витальных показателях за период нет."

    fun collect(range: ReportRange): BriefSection {
        val rows = query(range)
        if (rows.isEmpty()) return BriefSection("vitals", "Витальные", noDataLine, prose = false, noData = true)

        val resting = numbers(rows, 1)
        val hrv = numbers(rows, 2)
        val spo2 = numbers(rows, 3)
        val lines = buildString {
            appendLine("- Дней с витальными данными: ${Fmt.int(rows.size.toLong())}")
            if (resting.isNotEmpty()) {
                appendLine("- Средний пульс покоя: ${Fmt.num(resting.average())} уд/мин")
                appendLine("- Тренд пульса покоя: ${trendLabel(resting)}")
            }
            if (hrv.isNotEmpty()) {
                appendLine("- Средний HRV: ${Fmt.num(hrv.average(), 1)} мс")
                append("- Тренд HRV: ${trendLabel(hrv)}")
            }
            if (spo2.isNotEmpty()) append("- Средняя сатурация: ${Fmt.num(spo2.average())} %")
        }
        return BriefSection("vitals", "Витальные", lines.trimEnd(), prose = true)
    }

    /**
     * Секция «Состав тела» отчёта по весу (§1.3): vitals_daily.body_fat_pct и
     * height_cm по диапазону (среднее/последний); NULL — строка «Данных о
     * составе тела нет», секция печатается как есть.
     */
    fun bodyComposition(range: ReportRange): BriefSection {
        val bfMissing = "Данных о составе тела нет."
        val rows = query(range).map { listOf(it[0], it[4], it[6]) } // day, body_fat_pct, height_cm
        val bf = numbers(rows, 1)
        if (bf.isEmpty()) return BriefSection("body_composition", "Состав тела", bfMissing, prose = false, noData = true)
        val lastBf = bf.last()
        val heights = numbers(rows, 2)
        val lines = buildString {
            appendLine("- Средний % жира за период: ${Fmt.num(bf.average(), 1)} %")
            appendLine("- Последний % жира за период: ${Fmt.num(lastBf, 1)} %")
            if (heights.isNotEmpty()) append("- Рост по данным периодов: ${Fmt.num(heights.last(), 1)} см")
        }
        return BriefSection("body_composition", "Состав тела", lines.trimEnd(), prose = true)
    }

    fun hasData(range: ReportRange): Boolean = query(range).isNotEmpty()

    // ── внутреннее ────────────────────────────────────────────────────────────

    private fun query(range: ReportRange): List<List<Any?>> = runCatching {
        gateway.query(
            """
            SELECT day, resting_hr, hrv_ms, spo2_avg, body_fat_pct, vo2max, height_cm
            FROM vitals_daily WHERE day BETWEEN ? AND ? ORDER BY day ASC
            """.trimIndent(),
            listOf(range.fromDay, range.toDay),
        )
    }.getOrDefault(emptyList())

    /** Первая/вторая половины ряда: тренд с допуском ±2 % («ровно»). */
    private fun trendLabel(values: List<Double>): String {
        if (values.size < 4) return "данных для тренда мало"
        val half = values.size / 2
        val first = values.subList(0, half).average()
        val second = values.subList(values.size - half, values.size).average()
        if (first <= 0.0) return "данных для тренда мало"
        val delta = (second - first) / first
        return when {
            delta < -0.02 -> "снижается"
            delta > 0.02 -> "растёт"
            else -> "ровно"
        }
    }

    private fun numbers(rows: List<List<Any?>>, index: Int): List<Double> =
        rows.mapNotNull { (it.getOrNull(index) as? Number)?.toDouble() }
}
