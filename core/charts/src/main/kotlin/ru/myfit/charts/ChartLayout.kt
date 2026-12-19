package ru.myfit.charts

/**
 * Порядок слоёв и области (CHARTS-DESIGN §8 «сетка -> дыры-риски ->
 * бары/стек -> goal -> линии/MA7 -> маркеры»). Чистые функции, ноль
 * Canvas/Compose-типов: отрисовка идёт через интерфейс [ChartCanvas] (C-3),
 * поэтому один и тот же план рисуют и экран (DrawScopePainter), и будущий
 * PNG-бэкенд (wave-2).
 *
 * Конвенция смешанных графиков (заморожено волной 1, см. kdoc ChartSeries):
 * - kind == BAR: серией-столбцами является ПЕРВАЯ серия, остальные — линии;
 * - kind == STACKED_BAR: столбцы-стеки — серии с stackGroup != null,
 *   первая не-стековая серия — суммарная длительность (хвост-штриховка по
 *   §3 «стадии недоступны»);
 * - серые столбцы «в цели/недобор» (§5.2 Шаги): при kind == BAR,
 *   goalValue != null и стиле баров PRIMARY — value >= goal рисуется PRIMARY,
 *   иначе DIM (не красный);
 * - stepLine == true: линия серии со стилем OUTLINE рисуется ступенью
 *   (линия нормы norms_daily разрежен: сегменты только по дням с нормой).
 */
data class ChartLayoutPlan(
    /** Ключи дней окна (общие для всех серий; плотность даёт binByDay). */
    val days: List<String>,
    /** Ось Y (формула WeightScreen:178-189; для баров min = 0). */
    val scale: ChartYScale,
    val barMode: Boolean,
    val stack: Boolean,
    /** Серии-столбцы (BAR: первая; STACKED_BAR: все со stackGroup). */
    val barSeries: List<ChartSeries>,
    /** Серии-линии (MA7, факт-линия, ступень нормы, суммарная длительность). */
    val lineSeries: List<ChartSeries>,
    /** Суммарная длительность по дням для стека (первая не-стековая серия). */
    val stackTotals: Map<String, Double>,
    val goalValue: Double?,
    val stepLine: Boolean,
    val markers: List<PointMarker>,
) {
    val isEmpty: Boolean get() = days.isEmpty()
}

object ChartLayout {

    /** Пунктир EMA/ghost — WeightScreen-манера [8f, 6f] (px, константа слоя). */
    val DASH_PATTERN = floatArrayOf(8f, 6f)

    /** Ширина выразительной линии (MA7/EMA/факт-линия) — 2dp. */
    const val LINE_WIDTH_DP = 2f

    /** Ширина приглушённой линии факта (BAR-режим, C-5) — 1dp. */
    const val DIM_LINE_WIDTH_DP = 1f

    /** Точка на линии (вес) — r = 3dp (WeightScreen:212). */
    const val DOT_RADIUS_DP = 3f

    /** Вертикальная риса «нет данных» в пустом слоте баров (§3) — 8dp. */
    const val HOLE_TICK_DP = 8f

    /** Радиус warn-маркера (§5.2 Здоровье) — 4dp. */
    const val MARKER_RADIUS_DP = 4f

    /** Разбор спецификации в план (без размеров — размеры даёт геометрия). */
    fun of(spec: ChartSpec): ChartLayoutPlan {
        val days = spec.series.firstOrNull()?.points?.map { it.day } ?: emptyList()
        val barMode = spec.kind == ChartKind.BAR || spec.kind == ChartKind.STACKED_BAR
        val stack = spec.kind == ChartKind.STACKED_BAR
        val barSeries = when {
            stack -> spec.series.filter { it.stackGroup != null }
            // Правка 19.12: явные bar-серии (иначе — первая, обратная совместимость);
            // скрытие бара тумблером не должно превращать MA7 в столбцы.
            spec.kind == ChartKind.BAR ->
                spec.series.filter { it.bar }.ifEmpty { spec.series.take(1) }
            else -> emptyList()
        }
        val lineSeries = when {
            stack -> spec.series.filter { it.stackGroup == null }
            spec.kind == ChartKind.BAR -> spec.series.filter { it !in barSeries }
            else -> spec.series
        }
        val stackTotals: Map<String, Double> =
            if (stack) {
                lineSeries.firstOrNull()?.points
                    ?.mapNotNull { p -> p.value?.let { p.day to it } }
                    ?.toMap() ?: emptyMap()
            } else emptyMap()
        val values = spec.series.flatMap { s -> s.points.mapNotNull { it.value } } +
            stackTotals.values
        val scale = ChartYScale.of(values, spec.goalValue, minPad = 0.0, barMode = barMode)
        return ChartLayoutPlan(
            days = days,
            scale = scale,
            barMode = barMode,
            stack = stack,
            barSeries = barSeries,
            lineSeries = lineSeries,
            stackTotals = stackTotals,
            goalValue = spec.goalValue,
            stepLine = spec.stepLine,
            markers = spec.markers,
        )
    }

    /**
     * Отрисовка плана в произвольный [ChartCanvas] в фиксированном порядке
     * слоёв (§8). [dp] переводит dp-токены слоя в пиксели цели (экран:
     * density; PNG: фикс. масштаб); цвета — только через аргументы-роли
     * ([colorOf] по SeriesStyle + grid/base/hole), литералов здесь нет.
     */
    fun draw(
        canvas: ChartCanvas,
        plan: ChartLayoutPlan,
        geom: ChartGeometry,
        colorOf: (SeriesStyle) -> Int,
        baseLineArgb: Int,
        holeArgb: Int,
        highlightIndex: Int = -1,
        dp: (Float) -> Float = { it },
    ) {
        if (plan.isEmpty || geom.slotCount != plan.days.size) return
        val lineW = dp(LINE_WIDTH_DP)
        val dimW = dp(DIM_LINE_WIDTH_DP)
        val dotR = dp(DOT_RADIUS_DP)
        val markerR = dp(MARKER_RADIUS_DP)
        val scale = plan.scale

        // 1. Сетка: базовая линия снизу (outlineVariant, MfSize.divider-манера).
        canvas.line(0f, geom.heightPx - 1f, geom.widthPx, geom.heightPx - 1f, dp(1f), baseLineArgb)

        // 2. Дыры-риски: пустой слот BAR — вертикальная риса по центру слота (§3).
        if (plan.barMode && !plan.stack) {
            plan.barSeries.firstOrNull()?.points?.forEachIndexed { i, p ->
                if (p.value == null && i < geom.slotCount) {
                    val half = dp(HOLE_TICK_DP) / 2f
                    val cx = geom.slotX(i)
                    canvas.line(cx, geom.heightPx / 2f - half, cx, geom.heightPx / 2f + half, dp(1f), holeArgb)
                }
            }
        }

        // 3. Бары / стек.
        if (plan.stack) drawStacked(canvas, plan, geom, colorOf, dp)
        else if (plan.barMode) drawBars(canvas, plan, geom, colorOf, dp)

        // 4. Горизонталь цели (outline 2dp; подпись «цель» — Text хозяина).
        plan.goalValue?.let { g ->
            val gy = geom.yOfFraction(scale.fraction(g))
            canvas.line(0f, gy, geom.widthPx, gy, lineW, colorOf(SeriesStyle.OUTLINE))
        }

        // 5. Линии (MA7/EMA/факт-линия/ступень нормы/суммарная длительность).
        for (s in plan.lineSeries) {
            val step = plan.stepLine && s.style == SeriesStyle.OUTLINE
            val segments = lineSegments(s.points, geom.slotCount, step) { i, v ->
                geom.slotX(i) to geom.yOfFraction(scale.fraction(v))
            }
            val width = if (s.style == SeriesStyle.DIM) dimW else lineW
            val dash = if (s.dashed) DASH_PATTERN else null
            for (seg in segments) canvas.path(seg, width, colorOf(s.style), dash)
            if (s.showDots) s.points.forEachIndexed { i, p ->
                val v = p.value
                if (v != null && i < geom.slotCount) {
                    canvas.filledCircle(geom.slotX(i), geom.yOfFraction(scale.fraction(v)), dotR, colorOf(s.style))
                }
            }
        }

        // 6. Warn-маркеры: точка над значением дня опорной серии (warn-роль).
        if (plan.markers.isNotEmpty()) {
            val dayIndex = plan.days.withIndex().associate { (i, d) -> d to i }
            val ref = plan.barSeries.firstOrNull() ?: plan.lineSeries.firstOrNull()
            for (m in plan.markers) {
                val i = dayIndex[m.day] ?: continue
                if (i >= geom.slotCount) continue
                val v = ref?.points?.getOrNull(i)?.value
                val y = if (v != null) geom.yOfFraction(scale.fraction(v)) - markerR * 2f
                else markerR
                canvas.filledCircle(geom.slotX(i), y.coerceIn(markerR, geom.heightPx - markerR), markerR, colorOf(SeriesStyle.WARN))
            }
        }

        // 7. Подсветка выбранного дня (§5.5): вертикаль outline поверх всего.
        if (highlightIndex in 0 until geom.slotCount) {
            val hx = geom.slotX(highlightIndex)
            canvas.line(hx, 0f, hx, geom.heightPx, dp(1f), colorOf(SeriesStyle.OUTLINE))
        }
    }

    // ── вспомогательное (чистое, хост-тестируемое) ──────────────────────────

    /**
     * Разбиение линии на непрерывные сегменты точек (x,y): через null сегмент
     * НЕ рисуется (C-4), день — атом, порога разрыва нет. Сегмент < 2 точек
     * не выдаётся. [step] = true — ступенчатая линия: между соседними
     * видимыми точками вставляется угол (px, py) -> (x, py) -> (x, y) —
     * линия нормы (день-атом держит значение до следующего дня).
     */
    fun lineSegments(
        points: List<ChartPoint>,
        slotCount: Int,
        step: Boolean = false,
        project: (index: Int, value: Double) -> Pair<Float, Float>,
    ): List<List<Pair<Float, Float>>> {
        val out = ArrayList<List<Pair<Float, Float>>>()
        var cur = ArrayList<Pair<Float, Float>>()
        for ((i, p) in points.withIndex()) {
            if (i >= slotCount) break
            val v = p.value
            if (v == null) {
                if (cur.size >= 2) out += cur
                cur = ArrayList()
                continue
            }
            val pt = project(i, v)
            if (step && cur.isNotEmpty()) {
                val (px, py) = cur.last()
                if (px != pt.first) cur += pt.first to py
            }
            cur += pt
        }
        if (cur.size >= 2) out += cur
        return out
    }

    /** Правило §5.2 Шаги: BAR + цель + PRIMARY => в цели PRIMARY, недобор DIM. */
    fun barArgb(plan: ChartLayoutPlan, series: ChartSeries, value: Double, colorOf: (SeriesStyle) -> Int): Int {
        val goal = plan.goalValue
        return if (plan.barMode && goal != null && series.style == SeriesStyle.PRIMARY && value < goal)
            colorOf(SeriesStyle.DIM) else colorOf(series.style)
    }

    private fun drawBars(
        canvas: ChartCanvas,
        plan: ChartLayoutPlan,
        geom: ChartGeometry,
        colorOf: (SeriesStyle) -> Int,
        dp: (Float) -> Float,
    ) {
        val bars = plan.barSeries
        val bw = geom.barWidthPx(barsPerSlot = bars.size)
        for ((ord, s) in bars.withIndex()) {
            s.points.forEachIndexed { i, p ->
                if (i >= geom.slotCount) return@forEachIndexed
                val v = p.value ?: return@forEachIndexed
                val top = geom.yOfFraction(plan.scale.fraction(v))
                // Реальный ноль — плоский видимый столбец у базовой линии (§3).
                val h = (geom.heightPx - top).coerceAtLeast(dp(1f))
                val rect = geom.barRect(i, top, bw, barOrdinal = ord, barsPerSlot = bars.size)
                canvas.filledRect(rect.x, rect.y, rect.w, h, barArgb(plan, s, v, colorOf), cornerPx = dp(2f))
            }
        }
    }

    private fun drawStacked(
        canvas: ChartCanvas,
        plan: ChartLayoutPlan,
        geom: ChartGeometry,
        colorOf: (SeriesStyle) -> Int,
        dp: (Float) -> Float,
    ) {
        val bars = plan.barSeries
        if (bars.isEmpty()) return
        val bw = geom.barWidthPx()
        for (i in 0 until geom.slotCount) {
            val values = bars.map { s -> s.points.getOrNull(i)?.value }
            val total = plan.stackTotals[plan.days[i]]
            for (seg in ChartGeometry.stackLayout(values, totalOverride = total)) {
                val yTop = geom.yOfFraction(plan.scale.fraction(seg.to))
                val yBottom = geom.yOfFraction(plan.scale.fraction(seg.from))
                val rect = geom.barRect(i, yTop, bw)
                val h = (yBottom - yTop).coerceAtLeast(dp(1f))
                if (seg.hatched) {
                    canvas.hatchRect(rect.x, yTop, rect.w, h, colorOf(SeriesStyle.OUTLINE))
                } else {
                    canvas.filledRect(rect.x, yTop, rect.w, h, colorOf(bars[seg.index].style), cornerPx = 0f)
                }
            }
        }
    }
}
