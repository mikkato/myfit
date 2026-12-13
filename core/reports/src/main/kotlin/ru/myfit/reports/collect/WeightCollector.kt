package ru.myfit.reports.collect

import ru.myfit.data.WeightRepository
import ru.myfit.nutrition.BodyAssess
import ru.myfit.nutrition.WeightTrend
import ru.myfit.reports.BriefSection
import ru.myfit.reports.Fmt
import ru.myfit.reports.ReportRange
import ru.myfit.reports.SqlGateway
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Сборщик веса (§2.2): WeightRepository.all() → WeightTrend.series (EMA-7 и
 * плато 14 дн ±5 % не дублируем — инвариант WeightTrend, EMA по полной истории;
 * window-срезы только для показа строк периода).
 */
class WeightCollector(gateway: SqlGateway) {

    private val repository = WeightRepository(
        // Тип-двойник гейта → гейт :core:data (паттерн «свой тип на модуль», R-4).
        object : ru.myfit.data.SqlGateway {
            override fun exec(sql: String, args: List<Any?>) = gateway.exec(sql, args)
            override fun query(sql: String, args: List<Any?>) = gateway.query(sql, args)
        },
    )

    /** Сводка для «Итога недели». */
    data class Digest(val entriesInRange: Int, val lastKg: Double?)

    fun digest(range: ReportRange): Digest {
        val inRange = entriesInRange(range)
        return Digest(inRange.size, inRange.lastOrNull()?.weightKg)
    }

    /** Секция «Вес» (неделя/месяц): начало/конец/EMA-7, мин/макс, плато-флаг. */
    fun collect(range: ReportRange): BriefSection {
        val inRange = entriesInRange(range)
        if (inRange.isEmpty()) return noData("weight", "Вес")
        val series = fullSeries()
        val windowed = WeightTrend.window(series, daysBetween(range), range.toDay)
        val lines = buildString {
            appendLine("- Взвешиваний за период: ${Fmt.int(inRange.size.toLong())}")
            appendLine("- Вес в начале периода: ${Fmt.kg(windowed.weights.first())}")
            appendLine("- Вес в конце периода: ${Fmt.kg(windowed.weights.last())}")
            appendLine("- EMA-7 на конец периода: ${Fmt.kg(windowed.ema.last())}")
            appendLine("- Минимальный вес за период: ${Fmt.kg(windowed.weights.min())}")
            append("- Максимальный вес за период: ${Fmt.kg(windowed.weights.max())}")
        }
        return BriefSection("weight", "Вес", lines, prose = true)
    }

    /** Секция «Динамика» отчёта по весу (§1.3): мин/макс/последний, EMA-ряд, наклон последней трети. */
    fun dynamics(range: ReportRange): BriefSection {
        val inRange = entriesInRange(range)
        if (inRange.isEmpty()) return noData("weight", "Динамика")
        val series = fullSeries()
        val windowed = WeightTrend.window(series, daysBetween(range), range.toDay)
        val lines = buildString {
            appendLine("- Минимальный вес за период: ${Fmt.kg(windowed.weights.min())}")
            appendLine("- Максимальный вес за период: ${Fmt.kg(windowed.weights.max())}")
            appendLine("- Последний вес за период: ${Fmt.kg(windowed.weights.last())}")
            appendLine("- EMA-7 ряда за период (по дням):")
            windowed.days.forEachIndexed { i, day ->
                appendLine("  - $day: ${Fmt.kg(windowed.weights[i])} (EMA ${Fmt.num(windowed.ema[i], 1)} кг)")
            }
            append("- Наклон последней трети периода: ${slopePerWeekLastThird(windowed)}")
        }
        return BriefSection("weight", "Динамика", lines.trimEnd(), prose = true)
    }

    /** Секция «Плато» (§1.3): флаг BodyAssess.isPlateau по полному EMA-ряду. */
    fun plateau(range: ReportRange): BriefSection {
        if (entriesInRange(range).isEmpty()) return noData("plateau", "Плато")
        val series = fullSeries()
        if (series.ema.isEmpty()) return noData("plateau", "Плато")
        val plateau = BodyAssess.isPlateau(series.ema)
        val lines = if (plateau) {
            "Признаки плато на месте: последние 14 дней вес стоит в коридоре ±5 %."
        } else {
            "Признаков плато нет: за последние 14 дней вес выходит за коридор ±5 % или ряд короче окна."
        }
        return BriefSection("plateau", "Плато", lines, prose = true)
    }

    // ── внутреннее ────────────────────────────────────────────────────────────

    private fun entriesInRange(range: ReportRange): List<WeightTrend.Entry> =
        repository.all()
            .filter { it.day in range.fromDay..range.toDay }
            .map { WeightTrend.Entry(it.id, it.day, it.weightKg, it.source, it.createdAt) }

    private fun fullSeries(): WeightTrend.Series =
        WeightTrend.series(
            repository.all().map {
                WeightTrend.Entry(it.id, it.day, it.weightKg, it.source, it.createdAt)
            },
            goalKg = repository.goalWeightKg(),
        )

    /** Наклон EMA за последнюю треть окна, кг/нед (арифметика приложения). */
    private fun slopePerWeekLastThird(w: WeightTrend.Series): String {
        if (w.days.size < 3) return "ряд короче 3 точек, наклон не считается"
        val start = (w.days.size * 2) / 3
        val days = w.days.subList(start, w.days.size)
        val ema = w.ema.subList(start, w.ema.size)
        val spanDays = ChronoUnit.DAYS.between(LocalDate.parse(days.first()), LocalDate.parse(days.last()))
        if (spanDays <= 0) return "наклон не считается: точки на одной дате"
        val perWeek = (ema.last() - ema.first()) / spanDays * 7.0
        return "${Fmt.num(perWeek, 2)} кг/нед"
    }

    private companion object {
        fun noData(id: String, title: String) =
            BriefSection(id, title, "Данных о весе за период нет.", prose = false, noData = true)

        fun daysBetween(range: ReportRange): Int =
            ChronoUnit.DAYS.between(LocalDate.parse(range.fromDay), LocalDate.parse(range.toDay)).toInt() + 1
    }
}
