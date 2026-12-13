package ru.myfit.reports.collect

import ru.myfit.reports.BriefSection
import ru.myfit.reports.Fmt
import ru.myfit.reports.ReportRange
import ru.myfit.reports.SqlGateway

/**
 * Сборщик питания (§2.2): ranged-SELECT по food_entries (soft-delete канон
 * DiaryRepository:93-109) + norms_daily (target_kcal для срывов). Существование
 * dayTotals(day) не переиспользуем циклом — один ranged-запрос дешевле (R-1).
 * Падение целиком обёрнуто runCatching в фасаде; здесь — чистые запросы.
 */
class NutritionCollector(private val gateway: SqlGateway) {

    /** Сводка для секции «Итог недели» фасада (числа дублируют секцию питания). */
    data class Digest(val daysLogged: Int, val avgKcal: Double)

    fun digest(range: ReportRange): Digest {
        val rows = dailyTotals(range)
        if (rows.isEmpty()) return Digest(0, 0.0)
        return Digest(rows.size, rows.sumOf { it.kcal } / rows.size)
    }

    /** Основная секция «Питание» недельного обзора (§1.1). */
    fun collect(range: ReportRange): BriefSection {
        val rows = dailyTotals(range)
        if (rows.isEmpty()) return noData("nutrition", "Питание")
        val daysTotal = daysInRange(range)
        val avgKcal = rows.sumOf { it.kcal } / rows.size
        val avgProtein = rows.sumOf { it.proteinG } / rows.size
        val avgFat = rows.sumOf { it.fatG } / rows.size
        val avgCarb = rows.sumOf { it.carbG } / rows.size
        val breakdownRows = breakdownRows(range)
        val lines = buildString {
            appendLine("- Дней с дневником: ${Fmt.int(rows.size.toLong())} из ${Fmt.int(daysTotal.toLong())}")
            appendLine("- Средние калории в днях с дневником: ${Fmt.kcal(avgKcal)}")
            appendLine("- Средние Б/Ж/У: ${Fmt.grams(avgProtein)} / ${Fmt.grams(avgFat)} / ${Fmt.grams(avgCarb)}")
            if (breakdownRows.isEmpty()) {
                append("- Дней-срывов (профицит над целью более 10 %): нет")
            } else {
                append("- Дней-срывов (профицит над целью более 10 %): ${Fmt.int(breakdownRows.size.toLong())}")
            }
        }
        return BriefSection("nutrition", "Питание", lines, prose = true)
    }

    /** Секция «Дисциплина» месячного отчёта (§1.2). */
    fun discipline(range: ReportRange): BriefSection {
        val rows = dailyTotals(range)
        if (rows.isEmpty()) return noData("discipline", "Дисциплина")
        val daysTotal = daysInRange(range)
        val without = daysTotal - rows.size
        val lines = buildString {
            appendLine("- Дней с дневником: ${Fmt.int(rows.size.toLong())} из ${Fmt.int(daysTotal.toLong())}")
            append("- Дней без дневника: ${Fmt.int(without.toLong())}")
        }
        return BriefSection("discipline", "Дисциплина", lines, prose = false)
    }

    /** Секция «Средние КБЖУ и БЖУ-коридор» (§1.2: доли Б/Ж/У в %). */
    fun avgMacros(range: ReportRange): BriefSection {
        val rows = dailyTotals(range)
        if (rows.size == 0) return noData("avg_macros", "Средние КБЖУ и БЖУ-коридор")
        val n = rows.size
        val kcal = rows.sumOf { it.kcal } / n
        val protein = rows.sumOf { it.proteinG } / n
        val fat = rows.sumOf { it.fatG } / n
        val carb = rows.sumOf { it.carbG } / n
        // Калорийность макронутриентов для долей: 4/9/4 ккал на грамм.
        val energy = protein * 4 + fat * 9 + carb * 4
        val lines = buildString {
            appendLine("- Средние калории в днях с дневником: ${Fmt.kcal(kcal)}")
            appendLine("- Средние белок: ${Fmt.grams(protein)} (${Fmt.percent(protein * 4, energy)})")
            appendLine("- Средние жир: ${Fmt.grams(fat)} (${Fmt.percent(fat * 9, energy)})")
            append("- Средние углевод: ${Fmt.grams(carb)} (${Fmt.percent(carb * 4, energy)})")
        }
        return BriefSection("avg_macros", "Средние КБЖУ и БЖУ-коридор", lines, prose = true)
    }

    /** Секция «Срывы» (§1.2: kcal > target_kcal на >10 %, не больше 10 дней). */
    fun breakdowns(range: ReportRange): BriefSection {
        val list = breakdownRows(range)
        if (dailyTotals(range).isEmpty()) return noData("breakdowns", "Срывы")
        val lines = if (list.isEmpty()) {
            "Дней-срывов (профицит над целью более 10 %) за период не было."
        } else {
            buildString {
                appendLine("- Дней-срывов (профицит над целью более 10 %): ${Fmt.int(list.size.toLong())}")
                list.forEach { (day, kcal, target) ->
                    appendLine("- $day: ${Fmt.kcal(kcal)} при цели ${Fmt.kcal(target)}")
                }
            }.trimEnd()
        }
        return BriefSection("breakdowns", "Срывы", lines, prose = true)
    }

    /** Секция «Топ продуктов месяца» (§1.2: GROUP BY product_name LIMIT 10). */
    fun topProducts(range: ReportRange): BriefSection {
        val rows = gateway.query(
            """
            SELECT product_name, SUM(kcal)
            FROM food_entries
            WHERE day BETWEEN ? AND ? AND deleted_at IS NULL
            GROUP BY product_name ORDER BY SUM(kcal) DESC LIMIT 10
            """.trimIndent(),
            listOf(range.fromDay, range.toDay),
        )
        if (rows.isEmpty()) return noData("top_products", "Топ продуктов месяца")
        val lines = rows.mapIndexed { i, r ->
            "- ${i + 1}. ${r[0] as String}: ${Fmt.kcal((r[1] as Number).toDouble())}"
        }.joinToString("\n")
        return BriefSection("top_products", "Топ продуктов месяца", lines, prose = true)
    }

    // ── внутреннее ────────────────────────────────────────────────────────────

    private data class DayRow(val day: String, val kcal: Double, val proteinG: Double, val fatG: Double, val carbG: Double)

    private fun dailyTotals(range: ReportRange): List<DayRow> =
        gateway.query(
            """
            SELECT day, COALESCE(SUM(kcal),0), COALESCE(SUM(protein_g),0),
                   COALESCE(SUM(fat_g),0), COALESCE(SUM(carb_g),0)
            FROM food_entries
            WHERE day BETWEEN ? AND ? AND deleted_at IS NULL
            GROUP BY day ORDER BY day ASC
            """.trimIndent(),
            listOf(range.fromDay, range.toDay),
        ).map { r ->
            DayRow(
                day = r[0] as String,
                kcal = (r[1] as Number).toDouble(),
                proteinG = (r[2] as Number).toDouble(),
                fatG = (r[3] as Number).toDouble(),
                carbG = (r[4] as Number).toDouble(),
            )
        }

    /** Дни-срывы: kcal > target_kcal * 1.1 (норма того же дня), ≤10 строк. */
    private fun breakdownRows(range: ReportRange): List<Triple<String, Double, Double>> {
        val targets = gateway.query(
            "SELECT day, target_kcal FROM norms_daily WHERE day BETWEEN ? AND ?",
            listOf(range.fromDay, range.toDay),
        ).associate { (it[0] as String) to (it[1] as Number).toDouble() }
        return dailyTotals(range)
            .filter { row ->
                val t = targets[row.day] ?: return@filter false
                row.kcal > t * 1.1
            }
            .sortedByDescending { it.kcal }
            .take(10)
            .map { Triple(it.day, it.kcal, targets.getValue(it.day)) }
    }

    private companion object {
        fun noData(id: String, title: String) =
            BriefSection(id, title, "Данных по питанию за период нет.", prose = false, noData = true)

        fun daysInRange(range: ReportRange): Int =
            java.time.temporal.ChronoUnit.DAYS
                .between(java.time.LocalDate.parse(range.fromDay), java.time.LocalDate.parse(range.toDay))
                .toInt() + 1
    }
}
