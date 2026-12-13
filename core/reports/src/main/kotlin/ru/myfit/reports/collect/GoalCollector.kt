package ru.myfit.reports.collect

import ru.myfit.data.WeightRepository
import ru.myfit.nutrition.WeightTrend
import ru.myfit.reports.BriefSection
import ru.myfit.reports.Fmt
import ru.myfit.reports.ReportRange
import ru.myfit.reports.SqlGateway
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/**
 * Сборщик отчёта к цели (§1.6/§2.2): прогресс/темп/прогноз — арифметика
 * приложения (R-2: модель числа не вычисляет). Цель — profiles.goal_weight_kg
 * только чтение через WeightRepository.goalWeightKg(). Предусловие «цель
 * задана» проверяет UI; здесь отсутствие цели = секция «нет данных».
 *
 * Замороженная строка недостижимого прогноза (§1.6): «Прогноз не строится:
 * темп не ведёт к цели».
 */
class GoalCollector(gateway: SqlGateway) {

    private val repository = WeightRepository(
        object : ru.myfit.data.SqlGateway {
            override fun exec(sql: String, args: List<Any?>) = gateway.exec(sql, args)
            override fun query(sql: String, args: List<Any?>) = gateway.query(sql, args)
        },
    )

    /** Секция «Прогресс»: старт периода → сейчас → цель, % пути (без прозы). */
    fun progress(range: ReportRange): BriefSection {
        val goal = repository.goalWeightKg()
            ?: return BriefSection("goal_progress", "Прогресс", "Целевой вес не задан в профиле.", prose = false, noData = true)
        val inRange = entriesInRange(range)
        if (inRange.isEmpty()) return noData("goal_progress", "Прогресс")
        val start = inRange.first().weightKg
        val current = inRange.last().weightKg
        val passed = start - current
        val total = start - goal
        val percentPath = if (abs(total) < 1e-9) null else passed / total * 100.0
        val lines = buildString {
            appendLine("- Вес в начале периода: ${Fmt.kg(start)}")
            appendLine("- Текущий вес: ${Fmt.kg(current)}")
            appendLine("- Целевой вес: ${Fmt.kg(goal)}")
            appendLine("- Пройдено за период: ${Fmt.kg(passed)}")
            if (percentPath != null && percentPath.isFinite()) {
                append("- Путь до цели выполнен: ${Fmt.num(percentPath.coerceIn(-999.0, 999.0))} %")
            } else {
                append("- Путь до цели: цель совпадает со стартом периода")
            }
        }
        return BriefSection("goal_progress", "Прогресс", lines, prose = false)
    }

    /** Секция «Темп»: средний кг/нед по EMA-7 (§1.6). */
    fun pace(range: ReportRange): BriefSection {
        if (repository.goalWeightKg() == null) return noGoal("pace", "Темп")
        val inRange = entriesInRange(range)
        if (inRange.size < 2) return noData("pace", "Темп")
        val series = fullSeries()
        val windowed = WeightTrend.window(series, daysBetween(range), range.toDay)
        val spanDays = ChronoUnit.DAYS.between(
            LocalDate.parse(windowed.days.first()), LocalDate.parse(windowed.days.last()),
        )
        if (spanDays <= 0) return noData("pace", "Темп")
        val perWeek = (windowed.ema.last() - windowed.ema.first()) / spanDays * 7.0
        val lines = buildString {
            appendLine("- Средний темп по EMA-7 за период: ${Fmt.num(perWeek, 2)} кг/нед")
            append("- Остаток до цели: ${Fmt.kg(inRange.last().weightKg - repository.goalWeightKg()!!)}")
        }
        return BriefSection("pace", "Темп", lines, prose = true)
    }

    /**
     * Секция «Прогноз» (§1.6): дата достижения при текущем темпе; темп не ведёт
     * к цели — готовая строка, модель не выдумывает.
     */
    fun forecast(range: ReportRange): BriefSection {
        val goal = repository.goalWeightKg() ?: return noGoal("forecast", "Прогноз")
        val inRange = entriesInRange(range)
        if (inRange.size < 2) return noData("forecast", "Прогноз")
        val series = fullSeries()
        val windowed = WeightTrend.window(series, daysBetween(range), range.toDay)
        val spanDays = ChronoUnit.DAYS.between(
            LocalDate.parse(windowed.days.first()), LocalDate.parse(windowed.days.last()),
        )
        val perWeek = if (spanDays > 0) {
            (windowed.ema.last() - windowed.ema.first()) / spanDays * 7.0
        } else 0.0
        val remaining = windowed.weights.last() - goal
        // Направление темпа должно вести к цели (остаток и изменение — разных знаков).
        if (spanDays <= 0 || perWeek == 0.0 || remaining == 0.0 || remaining * perWeek >= 0.0) {
            return BriefSection(
                "forecast", "Прогноз",
                "Прогноз не строится: темп не ведёт к цели.", prose = false, noData = true,
            )
        }
        val weeks = abs(remaining / perWeek)
        val eta = LocalDate.parse(range.toDay).plusDays((weeks * 7).toLong().coerceAtMost(3650L))
        val lines = buildString {
            appendLine("- Средний темп по EMA-7: ${Fmt.num(perWeek, 2)} кг/нед")
            appendLine("- Осталось до цели: ${Fmt.kg(abs(remaining))}")
            append("- Ориентировочная дата достижения цели: ${eta.toString()}")
        }
        return BriefSection("forecast", "Прогноз", lines, prose = true)
    }

    /** Есть ли цель (UI-предусловие §1.6 «Сначала укажите целевой вес в профиле»). */
    fun hasGoal(): Boolean = repository.goalWeightKg() != null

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

    private fun daysBetween(range: ReportRange): Int =
        ChronoUnit.DAYS.between(LocalDate.parse(range.fromDay), LocalDate.parse(range.toDay)).toInt() + 1

    private fun noData(id: String, title: String) =
        BriefSection(id, title, "Данных о весе за период нет.", prose = false, noData = true)

    private fun noGoal(id: String, title: String) =
        BriefSection(id, title, "Целевой вес не задан в профиле.", prose = false, noData = true)
}
