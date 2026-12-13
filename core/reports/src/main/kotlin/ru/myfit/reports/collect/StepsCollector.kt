package ru.myfit.reports.collect

import ru.myfit.reports.BriefSection
import ru.myfit.reports.Fmt
import ru.myfit.reports.ReportCatalog
import ru.myfit.reports.ReportRange
import ru.myfit.reports.SqlGateway
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Сборщик активности (§2.2): ranged-SELECT по steps_daily (SUM/AVG/GROUP BY —
 * поштучно читает только StepStateStore, диапазона нет, §1.1). Приоритет
 * источников записи защищён StepStateStore, мы только читаем (§1.5).
 */
class StepsCollector(private val gateway: SqlGateway) {

    /**
     * Основная секция шагов. [goal] — цель по шагам (§1.5: дефолт 8 000,
     * override из SettingsKv не заведён — дефолт заморожен).
     */
    fun collect(range: ReportRange, goal: Int = ReportCatalog.DEFAULT_STEP_GOAL): BriefSection {
        val rows = rows(range)
        if (rows.isEmpty()) return noData("steps", "Активность")
        val total = rows.sumOf { it.steps }
        val daysActive = rows.size
        val daysTotal = daysInRange(range)
        val avg = total.toDouble() / daysTotal
        val goalDays = rows.count { it.steps >= goal }
        val distance = rows.sumOf { it.distanceM ?: 0.0 }
        val activeKcal = rows.sumOf { it.activeKcal ?: 0.0 }
        // dataLines — сплошной блок без пустых строк (rewriteSection режет
        // прозу по первой пустой строке, внутри данных пустых строк быть не должно).
        val lines = buildList {
            add("- Шаги всего: ${Fmt.steps(total)}")
            add("- Средние шаги в сутки: ${Fmt.steps(avg.toLong())}")
            add("- Дней с записями шагов: ${Fmt.int(daysActive.toLong())} из ${Fmt.int(daysTotal.toLong())}")
            add("- Цель: ${Fmt.steps(goal.toLong())} в сутки")
            add("- Дней у цели и выше: ${Fmt.int(goalDays.toLong())}")
            if (distance > 0.0) add("- Расстояние: ${Fmt.kmFromMeters(distance)}")
            if (activeKcal > 0.0) add("- Активные калории: ${Fmt.kcal(activeKcal)}")
        }.joinToString("\n")
        return BriefSection("steps", "Активность", lines, prose = true)
    }

    /** Секция «Итог» отчёта активности (§1.5, без прозы — цифры сами по себе). */
    fun summary(range: ReportRange): BriefSection {
        val base = collect(range)
        if (base.noData) return noData("steps_summary", "Итог")
        return BriefSection("steps_summary", "Итог", base.dataLines, prose = false)
    }

    /** Секция «Дни у цели» (§1.5). */
    fun goalDays(range: ReportRange, goal: Int = ReportCatalog.DEFAULT_STEP_GOAL): BriefSection {
        val rows = rows(range)
        if (rows.isEmpty()) return noData("goal_days", "Дни у цели")
        val goalDays = rows.filter { it.steps >= goal }
        val under = rows.filter { it.steps < goal }
        val lines = buildString {
            appendLine("- Цель: ${Fmt.steps(goal.toLong())} в сутки")
            appendLine("- Дней у цели и выше: ${Fmt.int(goalDays.size.toLong())}")
            appendLine("- Дней ниже цели: ${Fmt.int(under.size.toLong())}")
            if (goalDays.isNotEmpty()) {
                appendLine("- Дни у цели:")
                goalDays.forEach { appendLine("  - ${it.day}: ${Fmt.steps(it.steps)}") }
            }
        }
        return BriefSection("goal_days", "Дни у цели", lines.trimEnd(), prose = true)
    }

    /** Секция «Динамика по дням недели» (§1.5: средние шаги — считается приложением). */
    fun weekdayDynamics(range: ReportRange): BriefSection {
        val rows = rows(range)
        if (rows.isEmpty()) return noData("weekday_dynamics", "Динамика по дням недели")
        val byWeekday = rows.groupBy { LocalDate.parse(it.day).dayOfWeek }
        val ordered = listOf(
            DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY,
            DayOfWeek.FRIDAY, DayOfWeek.SATURDAY, DayOfWeek.SUNDAY,
        )
        val names = mapOf(
            DayOfWeek.MONDAY to "понедельник", DayOfWeek.TUESDAY to "вторник",
            DayOfWeek.WEDNESDAY to "среда", DayOfWeek.THURSDAY to "четверг",
            DayOfWeek.FRIDAY to "пятница", DayOfWeek.SATURDAY to "суббота",
            DayOfWeek.SUNDAY to "воскресенье",
        )
        val lines = ordered.filter { byWeekday.containsKey(it) }.joinToString("\n") { dow ->
            val dayRows = byWeekday.getValue(dow)
            val avg = dayRows.sumOf { it.steps }.toLong() / dayRows.size
            "- ${names[dow]}: в среднем ${Fmt.steps(avg)} (${Fmt.int(dayRows.size.toLong())} наблюд.)"
        }
        return BriefSection("weekday_dynamics", "Динамика по дням недели", lines, prose = true)
    }

    // ── внутреннее ────────────────────────────────────────────────────────────

    private data class StepRow(val day: String, val steps: Long, val distanceM: Double?, val activeKcal: Double?)

    private fun rows(range: ReportRange): List<StepRow> =
        gateway.query(
            """
            SELECT day, steps, distance_m, active_kcal
            FROM steps_daily WHERE day BETWEEN ? AND ? ORDER BY day ASC
            """.trimIndent(),
            listOf(range.fromDay, range.toDay),
        ).map { r ->
            StepRow(
                day = r[0] as String,
                steps = (r[1] as Number).toLong(),
                distanceM = (r[2] as Number?)?.toDouble(),
                activeKcal = (r[3] as Number?)?.toDouble(),
            )
        }

    private companion object {
        fun noData(id: String, title: String) =
            BriefSection(id, title, "Данных о шагах за период нет.", prose = false, noData = true)

        fun daysInRange(range: ReportRange): Int =
            ChronoUnit.DAYS.between(LocalDate.parse(range.fromDay), LocalDate.parse(range.toDay)).toInt() + 1
    }
}
