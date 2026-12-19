package ru.myfit.settings

import ru.myfit.charts.ChartGoals
import ru.myfit.charts.ChartKind
import ru.myfit.charts.ChartPoint
import ru.myfit.charts.ChartSeries
import ru.myfit.charts.ChartSpec
import ru.myfit.charts.LegendEntry
import ru.myfit.charts.PointMarker
import ru.myfit.charts.SeriesStyle
import ru.myfit.charts.TrendMath
import ru.myfit.data.SleepDay
import ru.myfit.data.TrendRepository
import ru.myfit.data.VitalsDay
import kotlin.math.roundToLong

/**
 * Чистые мапперы DTO читателя -> ChartSpec для экрана «Динамика»
 * (CHARTS-DESIGN §5.2, §9 — хост-тестуемые; SQL не знает, Android не знает).
 *
 * Вкладки (нумерация заморожена §5.1): 0 = Шаги, 1 = Питание, 2 = Сон,
 * 3 = Здоровье. Математика рядов (binByDay/ma7/rhrWarnDays/gapShare) —
 * канон `ru.myfit.charts.TrendMath` (§3); недельная агрегация на 365 —
 * ответственность рендера (C-6), здесь всегда суточные точки.
 *
 * Формат чисел — русский: неразделительный пробел в разрядах, запятая в
 * дробях (доктрина русских строк, формат `fmtKg`-манеры WeightScreen).
 */
object TrendSpecs {

    const val TAB_STEPS = 0
    const val TAB_NUTRITION = 1
    const val TAB_SLEEP = 2
    const val TAB_HEALTH = 3

    /** Заголовки сегмент-контрола (тот же порядок, что `trendsTab` в Overlays). */
    val TAB_TITLES = listOf("Шаги", "Питание", "Сон", "Здоровье")

    /** Минимум точек с значением для рисования графика (§3.5 / §5.3). */
    const val MIN_POINTS = 3

    // ── Форматирование (русское) ──────────────────────────────────────────────

    /** Неразделительный пробел-разделитель разрядов ('7 940'). */
    private const val NBSP = "\u00A0"

    /** CHARTS-DESIGN C-6: длинные окна (>120 слотов) — недельная агрегация. */
    fun denseOrWeekly(points: List<ChartPoint>): List<ChartPoint> =
        if (points.size > 120) TrendMath.weeklyAggregate(points) else points

    /** '7 940' — целое с неразделительными пробелами в разрядах тысяч. */
    fun fmtInt(v: Double): String {
        val neg = v < 0
        val digits = kotlin.math.abs(v.roundToLong()).toString()
        val grouped = digits.reversed().chunked(3).joinToString(NBSP).reversed()
        return (if (neg) "-" else "") + grouped
    }

    /** '7,4' — одно десятичное с запятой (манера fmtKg без единицы). */
    fun fmt1(v: Double): String {
        val tenths = kotlin.math.abs(v * 10).roundToLong()
        val sign = if (v < 0) "-" else ""
        return "$sign${tenths / 10},${tenths % 10}"
    }

    /** Русская плюрализация: 1 «день», 2 «дня», 5 «дней». */
    fun plural(n: Long, one: String, few: String, many: String): String {
        val m10 = n % 10
        val m100 = n % 100
        return when {
            m10 == 1L && m100 != 11L -> one
            m10 in 2..4 && (m100 < 12 || m100 > 14) -> few
            else -> many
        }
    }

    /** '456 мин' -> '7\u00A0ч\u00A036\u00A0мин' (полные часы — без нулевых минут: '8\u00A0ч'). */
    fun fmtDurationMin(totalMin: Double): String {
        val m = totalMin.roundToLong()
        val h = m / 60
        val min = m % 60
        return when {
            h <= 0L -> "$min${NBSP}мин"
            min == 0L -> "$h${NBSP}ч"
            else -> "$h${NBSP}ч$NBSP$min${NBSP}мин"
        }
    }

    /** Порог §3: доля дыр > 20 % окна — подпись «N дней без данных»;
     *  иначе null (подпись не нужна). `dense` — плотный ряд binByDay. */
    fun gapDaysText(dense: List<ChartPoint>): String? {
        val holes = dense.count { it.value == null }
        if (holes == 0 || TrendMath.gapShare(dense) <= 0.2) return null
        return "$holes ${plural(holes.toLong(), "день", "дня", "дней")} без данных"
    }

    /** Дыры по сырому окну: плотности нет в маппинге серии — считаем от
     *  фактических значений вкладки (значения вкладок, а не серия-в-цели). */
    fun gapDaysText(fromDay: String, toDay: String, values: Map<String, Double>): String? =
        gapDaysText(TrendMath.binByDay(fromDay, toDay, values))

    /** График рисуется, только если хотя бы в одной серии ≥ [MIN_POINTS]
     *  точек с значением (§3 «минимум данных», §5.3). */
    fun hasEnoughData(spec: ChartSpec): Boolean =
        spec.series.any { s -> s.points.count { it.value != null } >= MIN_POINTS }

    // ── Шаги ──────────────────────────────────────────────────────────────────

    /**
     * Hero вкладки «Шаги» (§5.2): BAR — в цели PRIMARY, недобор DIM (два
     * взаимодополняющих столбца в одном слоте — у каждого свой null-слот
     * там, где не про него), горизонталь цели [ChartGoals.STEP_GOAL],
     * MA7 — линия PRIMARY.
     */
    fun stepsSpec(fromDay: String, toDay: String, rows: List<TrendRepository.StepsDay>): ChartSpec {
        val dense = denseOrWeekly(TrendMath.binByDay(
            fromDay, toDay,
            rows.associate { it.day to it.steps.toDouble() },
        ))
        // Правка владельца 19.12 («график — треш»): ОДНА бар-серия факта —
        // раскраска «в цели PRIMARY / недобор DIM» делает ChartLayout.barArgb
        // (§5.2). Прежний разрез на in_goal/under серии ломал конвенцию
        // «бар = первая серия»: недоборные дни (у большинства — почти все)
        // рисовались DIM-линией и «рисками дыр», а тап молчал.
        return ChartSpec(
            kind = ChartKind.BAR,
            series = listOf(
                ChartSeries("steps", "шаги", dense, SeriesStyle.PRIMARY, bar = true),
                ChartSeries("steps_ma7", "MA7", TrendMath.ma7(dense), SeriesStyle.STEPS_ACCENT),
            ),
            fromDay = fromDay,
            toDay = toDay,
            goalValue = ChartGoals.STEP_GOAL.toDouble(),
            goalLabel = "цель ${fmtInt(ChartGoals.STEP_GOAL.toDouble())}",
            legend = listOf(
                LegendEntry("шаги", SeriesStyle.PRIMARY, dashed = false, seriesId = "steps"),
                LegendEntry("цель ${fmtInt(ChartGoals.STEP_GOAL.toDouble())}",
                    SeriesStyle.OUTLINE, dashed = false, seriesId = "goal"),
                LegendEntry("MA7", SeriesStyle.STEPS_ACCENT, dashed = false, seriesId = "steps_ma7"),
            ),
            emptyText = "Шагов за период нет",
            semanticsLabel = "График шагов",
        )
    }

    /** Итог окна: «в среднем 7 940 · цель достигнута 4 из 7» (по дням с
     *  данными); null — данных нет вовсе. */
    fun stepsSummary(rows: List<TrendRepository.StepsDay>): String? {
        if (rows.isEmpty()) return null
        val avg = rows.sumOf { it.steps }.toDouble() / rows.size
        val hit = rows.count { it.steps >= ChartGoals.STEP_GOAL }
        return "в среднем ${fmtInt(avg)} · цель достигнута $hit из ${rows.size}"
    }

    // ── Питание ───────────────────────────────────────────────────────────────

    /**
     * Hero вкладки «Питание» (§5.2): BAR факт ккал PRIMARY + ступенчатая
     * линия нормы OUTLINE (`stepLine = true`; [normTargets] разрежен —
     * линия только по дням с нормой) + MA7 PRIMARY.
     */
    fun nutritionSpec(
        fromDay: String,
        toDay: String,
        rows: List<TrendRepository.NutritionDay>,
        normTargets: Map<String, Double>,
    ): ChartSpec {
        val dense = denseOrWeekly(TrendMath.binByDay(
            fromDay, toDay,
            rows.associate { it.day to it.kcal },
        ))
        val normPoints = normTargets.entries.sortedBy { it.key }.map { (day, kcal) -> ChartPoint(day, kcal) }
        return ChartSpec(
            kind = ChartKind.BAR,
            series = listOf(
                ChartSeries("kcal", "ккал", dense, SeriesStyle.PRIMARY, bar = true),
                ChartSeries("kcal_norm", "норма", normPoints, SeriesStyle.OUTLINE),
                ChartSeries("kcal_ma7", "MA7", TrendMath.ma7(dense), SeriesStyle.PRIMARY),
            ),
            fromDay = fromDay,
            toDay = toDay,
            stepLine = true,
            legend = listOf(
                LegendEntry("ккал", SeriesStyle.PRIMARY, dashed = false, seriesId = "kcal"),
                LegendEntry("норма", SeriesStyle.OUTLINE, dashed = false, seriesId = "kcal_norm"),
                LegendEntry("MA7", SeriesStyle.STEPS_ACCENT, dashed = false, seriesId = "kcal_ma7"),
            ),
            emptyText = "Дневника за период нет",
            semanticsLabel = "График калорий",
        )
    }

    /** Итог окна питания: «в среднем 1 850 ккал»; null — данных нет. */
    fun nutritionSummary(rows: List<TrendRepository.NutritionDay>): String? {
        if (rows.isEmpty()) return null
        return "в среднем ${fmtInt(rows.sumOf { it.kcal } / rows.size)} ккал"
    }

    /**
     * Mini-карточка «Питание» (96dp, §5.2): STACKED_BAR энергетических
     * граммов Б/Ж/У (стек-группа одна; пропорция по калорийности 4/9/4),
     * цвет — роли PROTEIN/FAT/CARBS. Дни без дневника — пустые слоты.
     */
    fun macrosSpec(fromDay: String, toDay: String, rows: List<TrendRepository.NutritionDay>): ChartSpec {
        fun series(id: String, label: String, style: SeriesStyle, sel: (TrendRepository.NutritionDay) -> Double) =
            ChartSeries(
                id = id,
                label = label,
                points = TrendMath.binByDay(fromDay, toDay, rows.associate { it.day to sel(it) }),
                style = style,
                stackGroup = "macros",
            )
        return ChartSpec(
            kind = ChartKind.STACKED_BAR,
            series = listOf(
                series("macro_protein", "белки", SeriesStyle.PROTEIN) { it.proteinG * 4.0 },
                series("macro_fat", "жиры", SeriesStyle.FAT) { it.fatG * 9.0 },
                series("macro_carb", "углеводы", SeriesStyle.CARBS) { it.carbG * 4.0 },
            ),
            fromDay = fromDay,
            toDay = toDay,
            legend = listOf(
                LegendEntry("белки", SeriesStyle.PROTEIN, dashed = false, seriesId = "macro_protein"),
                LegendEntry("жиры", SeriesStyle.FAT, dashed = false, seriesId = "macro_fat"),
                LegendEntry("углеводы", SeriesStyle.CARBS, dashed = false, seriesId = "macro_carb"),
            ),
            emptyText = "Дневника за период нет",
            semanticsLabel = "График БЖУ",
        )
    }

    // ── Сон ───────────────────────────────────────────────────────────────────

    /**
     * Hero вкладки «Сон» (§5.2): STACKED_BAR стадий — порядок снизу вверх
     * глубокий/лёгкий/REM/бодрство (стек-группа одна), NULL-стадия остаётся
     * null (рендер штрихует заготовку, C-4/§3) + линия суммарной
     * длительности STEPS_ACCENT.
     */
    fun sleepSpec(fromDay: String, toDay: String, rows: List<SleepDay>): ChartSpec {
        fun stage(id: String, label: String, style: SeriesStyle, sel: (SleepDay) -> Long?) =
            ChartSeries(
                id = id, label = label, style = style, stackGroup = "sleep_stages",
                points = denseOrWeekly(TrendMath.binByDay(fromDay, toDay, rows.mapNotNull { d ->
                    sel(d)?.let { d.day to it.toDouble() }
                }.toMap())),
            )
        val duration = ChartSeries(
            id = "sleep_duration", label = "длительность",
            style = SeriesStyle.STEPS_ACCENT,
            points = denseOrWeekly(TrendMath.binByDay(fromDay, toDay, rows.associate { it.day to it.durationMin.toDouble() })),
        )
        return ChartSpec(
            kind = ChartKind.STACKED_BAR,
            series = listOf(
                stage("sleep_deep", "глубокий", SeriesStyle.PRIMARY) { it.deepMin },
                stage("sleep_light", "лёгкий", SeriesStyle.STEPS_ACCENT) { it.lightMin },
                stage("sleep_rem", "REM", SeriesStyle.OUTLINE) { it.remMin },
                stage("sleep_awake", "бодрство", SeriesStyle.DIM) { it.awakeMin },
                duration,
            ),
            fromDay = fromDay,
            toDay = toDay,
            legend = listOf(
                LegendEntry("глубокий", SeriesStyle.PRIMARY, dashed = false, seriesId = "sleep_deep"),
                LegendEntry("лёгкий", SeriesStyle.STEPS_ACCENT, dashed = false, seriesId = "sleep_light"),
                LegendEntry("REM", SeriesStyle.OUTLINE, dashed = false, seriesId = "sleep_rem"),
                LegendEntry("бодрство", SeriesStyle.DIM, dashed = false, seriesId = "sleep_awake"),
                LegendEntry("длительность", SeriesStyle.STEPS_ACCENT, dashed = false, seriesId = "sleep_duration"),
            ),
            emptyText = "Данных о сне за период нет",
            semanticsLabel = "График сна",
        )
    }

    /** Итог окна сна: «в среднем 7 ч 12 мин · глубокий + REM 22 %»
     *  (доля — только по дням с отданными стадиями); null — данных нет. */
    fun sleepSummary(rows: List<SleepDay>): String? {
        if (rows.isEmpty()) return null
        val base = "в среднем ${fmtDurationMin(rows.sumOf { it.durationMin }.toDouble() / rows.size)}"
        val staged = rows.filter { it.deepMin != null || it.remMin != null }
        val denom = staged.sumOf { it.durationMin }
        if (staged.isEmpty() || denom <= 0L) return base
        val share = (staged.sumOf { (it.deepMin ?: 0L) + (it.remMin ?: 0L) } * 100.0 / denom).roundToLong()
        return "$base · глубокий + REM $share$NBSP%"
    }

    /**
     * Mini-карточка «Сон» (96dp, §5.2): BAR доля глубокого+REM от
     * длительности (%), дни без стадий — дыры.
     */
    fun sleepShareSpec(fromDay: String, toDay: String, rows: List<SleepDay>): ChartSpec {
        val values = rows.mapNotNull { d ->
            val dnr = (d.deepMin ?: 0L) + (d.remMin ?: 0L)
            if (d.durationMin <= 0L || (d.deepMin == null && d.remMin == null)) return@mapNotNull null
            d.day to dnr * 100.0 / d.durationMin
        }.toMap()
        return ChartSpec(
            kind = ChartKind.BAR,
            series = listOf(
                ChartSeries(
                    "sleep_deep_rem_share", "глубокий + REM, %",
                    TrendMath.binByDay(fromDay, toDay, values), SeriesStyle.PRIMARY,
                ),
            ),
            fromDay = fromDay,
            toDay = toDay,
            legend = listOf(LegendEntry("глубокий + REM, %", SeriesStyle.PRIMARY, dashed = false)),
            emptyText = "Стадий сна за период нет",
            semanticsLabel = "График доли глубокого и REM сна",
        )
    }

    // ── Здоровье ──────────────────────────────────────────────────────────────

    /**
     * Hero вкладки «Здоровье» (§5.2, §10.1): ОДИН LINE — RHR PRIMARY +
     * HRV STEPS_ACCENT (каждая серия в своей нормировке — рендер, подписи
     * Y для RHR, диапазон HRV — текстом в легенде экрана) + warn-маркеры
     * `TrendMath.rhrWarnDays` (медиана 30, +6, серия 3 — маркер на 3-м дне).
     */
    fun vitalsSpec(fromDay: String, toDay: String, rows: List<VitalsDay>): ChartSpec {
        val rhrDense = TrendMath.binByDay(
            fromDay, toDay,
            rows.mapNotNull { v -> v.restingHr?.let { v.day to it.toDouble() } }.toMap(),
        )
        val hrvDense = TrendMath.binByDay(
            fromDay, toDay,
            rows.mapNotNull { v -> v.hrvMs?.let { v.day to it } }.toMap(),
        )
        val markers = TrendMath.rhrWarnDays(rhrDense).map { day ->
            PointMarker(day, "пульс повышен")
        }
        return ChartSpec(
            kind = ChartKind.LINE,
            series = listOf(
                ChartSeries("rhr", "пульс покоя", rhrDense, SeriesStyle.PRIMARY),
                ChartSeries("hrv", "HRV", hrvDense, SeriesStyle.STEPS_ACCENT),
            ),
            fromDay = fromDay,
            toDay = toDay,
            markers = markers,
            legend = listOf(
                LegendEntry("пульс покоя", SeriesStyle.PRIMARY, dashed = false, seriesId = "rhr"),
                LegendEntry("HRV", SeriesStyle.STEPS_ACCENT, dashed = false, seriesId = "hrv"),
            ),
            emptyText = "Данных о пульсе за период нет",
            semanticsLabel = "График пульса покоя и HRV",
        )
    }

    /** Итог окна здоровья: «пульс в среднем 56 уд/мин · HRV 38–64 мс»
     *  (+ « · заметен рост пульса», есть warn-серии); null — данных нет. */
    fun vitalsSummary(fromDay: String, toDay: String, rows: List<VitalsDay>): String? {
        val spec = vitalsSpec(fromDay, toDay, rows)
        val rhr = spec.series.first().points.mapNotNull { it.value }
        if (rhr.isEmpty()) return null
        val sb = StringBuilder("пульс в среднем ${fmtInt(rhr.average())} уд/мин")
        val hrv = spec.series[1].points.mapNotNull { it.value }
        if (hrv.isNotEmpty()) {
            sb.append(" · HRV ${hrv.min().roundToLong()}–${hrv.max().roundToLong()} мс")
        }
        if (spec.markers.isNotEmpty()) sb.append(" · заметен рост пульса")
        return sb.toString()
    }
}
