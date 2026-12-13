package ru.myfit.reports

import ru.myfit.inference.MfLog
import ru.myfit.reports.collect.GoalCollector
import ru.myfit.reports.collect.NutritionCollector
import ru.myfit.reports.collect.SleepCollector
import ru.myfit.reports.collect.StepsCollector
import ru.myfit.reports.collect.VitalsCollector
import ru.myfit.reports.collect.WeightCollector

/**
 * Фасад сбора data-brief (§2, §9): ReportSpec → DataBrief. Композиция
 * collector'ов; каждый вызов collector'а обёрнут runCatching — упавший
 * collector даёт секцию «Данных нет» (noData), НЕ исключение (§7.3).
 *
 * [data] — гейт weight/profiles/sleep/vitals, [nutrition] — гейт
 * food/norms/steps (в AppContainer это одна БД через адаптер-делегат, §5.4 п.4).
 */
class ReportDataCollector(
    private val data: SqlGateway,
    private val nutrition: SqlGateway = data,
    private val stepGoalProvider: () -> Int = { ReportCatalog.DEFAULT_STEP_GOAL },
) {

    private val nutritionCollector = NutritionCollector(nutrition)
    private val weightCollector = WeightCollector(data)
    private val stepsCollector = StepsCollector(nutrition)
    private val sleepCollector = SleepCollector(data)
    private val vitalsCollector = VitalsCollector(data)
    private val goalCollector = GoalCollector(data)

    /** Имя владельца из profiles (персонализация отчётов, правка 13.12); нет — null. */
    private fun ownerName(): String? = runCatching {
        data.query("SELECT name FROM profiles WHERE id = 1")
            .firstOrNull()?.firstOrNull() as? String
    }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }

    /**
     * Детерминированный brief: секции в порядке каталога §1. Промах collector'а
     * или пустая таблица — секция «Данных нет», генератор такую секцию сушит.
     */
    fun collect(spec: ReportSpec, createdAtMs: Long = System.currentTimeMillis()): DataBrief {
        val sections = when (spec.type) {
            ReportTypeId.WEEKLY_PROGRESS -> weeklySections(spec.range)
            ReportTypeId.MONTHLY_NUTRITION -> monthlySections(spec.range)
            ReportTypeId.WEIGHT_COMPOSITION -> weightCompositionSections(spec.range)
            ReportTypeId.SLEEP_RECOVERY -> sleepSections(spec.range)
            ReportTypeId.ACTIVITY_STEPS -> stepsSections(spec.range)
            ReportTypeId.GOAL_PROGRESS -> goalSections(spec.range)
            ReportTypeId.CUSTOM_RANGE -> customSections(spec.range)
        }
        // План секций (§1) задаёт, где вообще уместна проза: noData-секции её
        // теряют всегда, dry-секции каталога (без prose) — тоже.
        val planById = spec.type.sections.associateBy { it.id }
        val normalized = sections.map { s ->
            val plan = planById[s.id]
            s.copy(prose = s.prose && plan?.prose == true && !s.noData)
        }
        return DataBrief(
            meta = BriefMeta(
                type = spec.type,
                fromDay = spec.range.fromDay,
                toDay = spec.range.toDay,
                createdAtMs = createdAtMs,
                sources = sourcesFor(spec.type),
                ownerName = ownerName(),
            ),
            sections = normalized,
        )
    }

    /** Все секции пустые (noData) — UI не даёт создать отчёт (§7.3). */
    fun allEmpty(brief: DataBrief): Boolean = brief.sections.all { it.noData }

    // ── композиции по типам (§1.1–1.7) ────────────────────────────────────────

    private fun weeklySections(range: ReportRange): List<BriefSection> {
        val nutritionSec = safe("nutrition") { nutritionCollector.collect(range) }
        val weightSec = safe("weight") { weightCollector.collect(range) }
        val stepsSec = safe("steps") { stepsCollector.collect(range, stepGoalProvider()) }
        val digestNutrition = safeValue(NutritionCollector.Digest(0, 0.0), "nutrition.digest") {
            nutritionCollector.digest(range)
        }
        val digestWeight = safeValue(WeightCollector.Digest(0, null), "weight.digest") {
            weightCollector.digest(range)
        }
        val summary = if (digestNutrition.daysLogged == 0 && digestWeight.entriesInRange == 0) {
            BriefSection("week_summary", "Итог недели", "За этот период ещё нет данных.", prose = false, noData = true)
        } else {
            val lines = buildString {
                appendLine("- Дней с дневником питания: ${Fmt.int(digestNutrition.daysLogged.toLong())}")
                if (digestNutrition.daysLogged > 0) {
                    appendLine("- Средние калории: ${Fmt.kcal(digestNutrition.avgKcal)}")
                }
                if (digestWeight.entriesInRange > 0) {
                    append("- Последний вес за период: ${Fmt.kg(digestWeight.lastKg!!)}")
                } else {
                    append("- Взвешиваний за период не было")
                }
            }
            BriefSection("week_summary", "Итог недели", lines, prose = false)
        }
        val conclusion = merge("conclusion", "Вывод", listOf(nutritionSec, weightSec, stepsSec))
        return listOf(summary, nutritionSec, weightSec, stepsSec, conclusion)
    }

    private fun monthlySections(range: ReportRange): List<BriefSection> {
        val discipline = safe("discipline") { nutritionCollector.discipline(range) }
        val macros = safe("avg_macros") { nutritionCollector.avgMacros(range) }
        val breakdowns = safe("breakdowns") { nutritionCollector.breakdowns(range) }
        val tops = safe("top_products") { nutritionCollector.topProducts(range) }
        val weight = safe("weight") { weightCollector.collect(range) }
        val conclusion = merge("conclusion", "Вывод", listOf(discipline, macros, breakdowns, tops, weight))
        return listOf(discipline, macros, breakdowns, tops, weight, conclusion)
    }

    private fun weightCompositionSections(range: ReportRange): List<BriefSection> {
        val dynamics = safe("weight") { weightCollector.dynamics(range) }
        val plateau = safe("plateau") { weightCollector.plateau(range) }
        val composition = safe("body_composition") { vitalsCollector.bodyComposition(range) }
        val conclusion = merge("conclusion", "Вывод", listOf(dynamics, plateau, composition))
        return listOf(dynamics, plateau, composition, conclusion)
    }

    private fun sleepSections(range: ReportRange): List<BriefSection> {
        val sleep = safe("sleep") { sleepCollector.collect(range) }
        val vitals = safe("vitals") { vitalsCollector.collect(range) }
        // «Что влияет»/«Рекомендации» — проза по обоим блокам; если оба сухи,
        // и они сухи (§1.4: проза по пустым данным не генерируется).
        val basis = listOf(sleep, vitals)
        val bothEmpty = basis.all { it.noData }
        val drivers = if (bothEmpty) {
            BriefSection("drivers", "Что влияет", "Данных для анализа нет.", prose = false, noData = true)
        } else {
            merge("drivers", "Что влияет", basis)
        }
        val recommendations = if (bothEmpty) {
            BriefSection("recommendations", "Рекомендации", "Данных для рекомендаций нет.", prose = false, noData = true)
        } else {
            merge("recommendations", "Рекомендации", basis)
        }
        return listOf(sleep, vitals, drivers, recommendations)
    }

    private fun stepsSections(range: ReportRange): List<BriefSection> {
        val goal = stepGoalProvider()
        val summary = safe("steps_summary") { stepsCollector.summary(range) }
        val goalDays = safe("goal_days") { stepsCollector.goalDays(range, goal) }
        val dynamics = safe("weekday_dynamics") { stepsCollector.weekdayDynamics(range) }
        val conclusion = merge("conclusion", "Вывод", listOf(summary, goalDays, dynamics))
        return listOf(summary, goalDays, dynamics, conclusion)
    }

    private fun goalSections(range: ReportRange): List<BriefSection> {
        val progress = safe("goal_progress") { goalCollector.progress(range) }
        val pace = safe("pace") { goalCollector.pace(range) }
        val forecast = safe("forecast") { goalCollector.forecast(range) }
        val adjustments = merge("adjustments", "Что корректировать", listOf(progress, pace, forecast))
        return listOf(progress, pace, forecast, adjustments)
    }

    /** custom_range: все сводки диапазона, кроме секций прогноза (§1.7). */
    private fun customSections(range: ReportRange): List<BriefSection> {
        val parts = listOf(
            safe("nutrition") { nutritionCollector.collect(range) },
            safe("top_products") { nutritionCollector.topProducts(range) },
            safe("weight") { weightCollector.collect(range) },
            safe("steps") { stepsCollector.collect(range, stepGoalProvider()) },
            safe("sleep") { sleepCollector.collect(range) },
            safe("vitals") { vitalsCollector.collect(range) },
        )
        return listOf(merge("custom", "Ответ на запрос", parts))
    }

    // ── внутреннее ────────────────────────────────────────────────────────────

    /** runCatching-обёртка collector'а: падение = секция «Данных нет» (§7.3). */
    private fun safe(id: String, block: () -> BriefSection): BriefSection =
        runCatching(block).getOrElse { error ->
            MfLog.w("Reports", "collector $id упал, секция сушится: ${error.message}", error)
            BriefSection(id, id, "Данных нет.", prose = false, noData = true)
        }

    /** То же для сводок digest: промах collector'а = нулевой сводочный объект. */
    private fun <T> safeValue(fallback: T, id: String, block: () -> T): T =
        runCatching(block).getOrElse { error ->
            MfLog.w("Reports", "collector $id упал, сводка обнулена: ${error.message}", error)
            fallback
        }

    /**
     * Секция-основа для прозы «Вывод/Что влияет»: склеивает dataLines блоков,
     * которые не сухи; все сухи → noData.
     */
    private fun merge(id: String, title: String, parts: List<BriefSection>): BriefSection {
        val alive = parts.filter { !it.noData }
        if (alive.isEmpty()) {
            return BriefSection(id, title, "Данных для выводов за период нет.", prose = false, noData = true)
        }
        val lines = alive.joinToString("\n") { "**${it.title}**\n${it.dataLines}" }
        return BriefSection(id, title, lines, prose = true)
    }

    private fun sourcesFor(type: ReportTypeId): List<String> = when (type) {
        ReportTypeId.WEEKLY_PROGRESS -> listOf("food_entries", "norms_daily", "weight_log", "steps_daily")
        ReportTypeId.MONTHLY_NUTRITION -> listOf("food_entries", "norms_daily", "weight_log")
        ReportTypeId.WEIGHT_COMPOSITION -> listOf("weight_log", "vitals_daily")
        ReportTypeId.SLEEP_RECOVERY -> listOf("sleep_daily", "vitals_daily")
        ReportTypeId.ACTIVITY_STEPS -> listOf("steps_daily")
        ReportTypeId.GOAL_PROGRESS -> listOf("weight_log", "profiles", "norms_daily")
        ReportTypeId.CUSTOM_RANGE -> listOf(
            "food_entries", "norms_daily", "weight_log", "steps_daily", "sleep_daily", "vitals_daily",
        )
    }
}
