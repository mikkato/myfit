package ru.myfit.charts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Правила смешанной раскладки (замороженная конвенция волны 1 + §5.2):
 * BAR — первая серия столбцы, остальные линии; «в цели PRIMARY / недобор
 * DIM»; STACKED_BAR — стеки по stackGroup, суммарная линия даёт хвост-штриховку;
 * ступень нормы; lineSegments рвёт линию на null (C-4).
 */
class ChartLayoutTest {

    private class Recorder : ChartCanvas {
        val lines = ArrayList<Pair<Float, Float>>()
        val paths = ArrayList<List<Pair<Float, Float>>>()
        val rects = ArrayList<Quad>()
        val circles = ArrayList<Triple<Float, Float, Int>>()
        val hatches = ArrayList<Quad>()
        data class Quad(val x: Float, val y: Float, val w: Float, val h: Float, val color: Int)
        override fun line(x1: Float, y1: Float, x2: Float, y2: Float, widthPx: Float, colorArgb: Int, dash: FloatArray?) { lines += x1 to y1 }
        override fun path(points: List<Pair<Float, Float>>, widthPx: Float, colorArgb: Int, dash: FloatArray?) { paths += points }
        override fun filledRect(x: Float, y: Float, w: Float, h: Float, colorArgb: Int, cornerPx: Float) { rects += Quad(x, y, w, h, colorArgb) }
        override fun filledCircle(cx: Float, cy: Float, rPx: Float, colorArgb: Int) { circles += Triple(cx, cy, colorArgb) }
        override fun arc(cx: Float, cy: Float, rPx: Float, startDeg: Float, sweepDeg: Float, widthPx: Float, colorArgb: Int) = Unit
        override fun hatchRect(x: Float, y: Float, w: Float, h: Float, colorArgb: Int) { hatches += Quad(x, y, w, h, colorArgb) }
        override fun text(s: String, x: Float, y: Float, sizePx: Float, colorArgb: Int) = Unit
    }

    // цвет-роль: уникальный маркер на SeriesStyle (без ARGB-магии)
    private val colorOf: (SeriesStyle) -> Int = { 1000 + it.ordinal }

    private fun barSpec(values: List<Double?>) = ChartSpec(
        kind = ChartKind.BAR,
        series = listOf(
            ChartSeries("steps", "шаги", values.mapIndexed { i, v -> ChartPoint("d$i", v) }, SeriesStyle.PRIMARY),
            ChartSeries("ma7", "MA7", values.mapIndexed { i, v -> ChartPoint("d$i", v?.plus(100)) }, SeriesStyle.STEPS_ACCENT),
        ),
        fromDay = "d0", toDay = "d3",
        goalValue = 8000.0,
        emptyText = "Данных пока мало",
        semanticsLabel = "График шагов",
    )

    @Test fun bar_mode_first_series_bars_rest_lines() {
        val plan = ChartLayout.of(barSpec(listOf(9000.0, 7000.0, null, 8000.0)))
        assertTrue(plan.barMode)
        assertEquals(listOf("steps"), plan.barSeries.map { it.id })
        assertEquals(listOf("ma7"), plan.lineSeries.map { it.id })
        assertEquals(0.0, plan.scale.min, 1e-9) // бары: база 0
    }

    @Test fun goal_rule_in_target_primary_shortfall_dim() {
        val plan = ChartLayout.of(barSpec(listOf(9000.0, 7000.0)))
        assertEquals(colorOf(SeriesStyle.PRIMARY), ChartLayout.barArgb(plan, plan.barSeries[0], 9000.0, colorOf))
        assertEquals(colorOf(SeriesStyle.DIM), ChartLayout.barArgb(plan, plan.barSeries[0], 7999.0, colorOf))
        assertEquals(colorOf(SeriesStyle.PRIMARY), ChartLayout.barArgb(plan, plan.barSeries[0], 8000.0, colorOf)) // ровно цель = в цели
    }

    @Test fun draw_emits_bar_per_value_and_hole_tick_per_null() {
        val plan = ChartLayout.of(barSpec(listOf(9000.0, null, 7000.0, 8000.0)))
        val r = Recorder()
        ChartLayout.draw(r, plan, ChartGeometry(4, 300f, 100f), colorOf, baseLineArgb = 7, holeArgb = 8)
        assertEquals(3, r.rects.size)      // три значения, null-слот не рисует бар
        // дыра-риска: две координаты line у null-слота (вертикаль) — всего lines = базовая + goal + риск
        assertTrue(r.lines.size >= 3)
    }

    @Test fun line_breaks_on_null_never_interpolates() {
        val pts = listOf(
            ChartPoint("a", 1.0), ChartPoint("b", 2.0), ChartPoint("c", null), ChartPoint("d", 4.0),
        )
        val segs = ChartLayout.lineSegments(pts, slotCount = 4) { i, v -> i.toFloat() to v.toFloat() }
        // через null линия рвётся; одиночная точка d не рисуется (мин. 2 точки)
        assertEquals(1, segs.size)
        assertEquals(listOf(0f to 1f, 1f to 2f), segs[0])
    }

    @Test fun step_line_inserts_corner() {
        val pts = listOf(ChartPoint("a", 10.0), ChartPoint("b", null), ChartPoint("c", 20.0))
        val straight = ChartLayout.lineSegments(pts, 3, step = false) { i, v -> i.toFloat() to v.toFloat() }
        val step = ChartLayout.lineSegments(pts, 3, step = true) { i, v -> i.toFloat() to v.toFloat() }
        // разрыв по null: с обеих сторон одиночные точки, ни один сегмент не рисуется
        assertEquals(0, straight.size)
        assertEquals(0, step.size)
        // но ступень без дыр даёт угол: две соседние точки -> 3 сегментных точки
        val noHoles = listOf(ChartPoint("a", 10.0), ChartPoint("b", 20.0))
        val s = ChartLayout.lineSegments(noHoles, 2, step = true) { i, v -> i.toFloat() to v.toFloat() }
        assertEquals(listOf(0f to 10f, 1f to 10f, 1f to 20f), s[0])
    }

    @Test fun stacked_bar_grouping_and_hatched_tail() {
        val spec = ChartSpec(
            kind = ChartKind.STACKED_BAR,
            series = listOf(
                ChartSeries("deep", "глубокий", listOf(ChartPoint("d0", 60.0)), SeriesStyle.PRIMARY, stackGroup = "sleep"),
                ChartSeries("light", "лёгкий", listOf(ChartPoint("d0", null)), SeriesStyle.PROTEIN, stackGroup = "sleep"),
                ChartSeries("rem", "REM", listOf(ChartPoint("d0", 40.0)), SeriesStyle.FAT, stackGroup = "sleep"),
                ChartSeries("total", "всего", listOf(ChartPoint("d0", 200.0)), SeriesStyle.OUTLINE),
            ),
            fromDay = "d0", toDay = "d0",
            emptyText = "Данных пока мало", semanticsLabel = "График сна",
        )
        val plan = ChartLayout.of(spec)
        assertEquals(3, plan.barSeries.size)
        assertEquals(listOf("total"), plan.lineSeries.map { it.id })
        assertEquals(mapOf("d0" to 200.0), plan.stackTotals)
        val r = Recorder()
        ChartLayout.draw(r, plan, ChartGeometry(1, 40f, 100f), colorOf, baseLineArgb = 7, holeArgb = 8)
        assertEquals(2, r.rects.size)   // глубокий + REM
        assertEquals(1, r.hatches.size) // неизвестный хвост 100..200 — штриховка
    }

    @Test fun markers_and_highlight_drawn() {
        val spec = barSpec(listOf(9000.0, 7000.0)).copy(markers = listOf(PointMarker("d1", null)))
        val plan = ChartLayout.of(spec)
        val r = Recorder()
        ChartLayout.draw(r, plan, ChartGeometry(2, 100f, 100f), colorOf, baseLineArgb = 7, holeArgb = 8, highlightIndex = 0)
        assertEquals(1, r.circles.size)
        assertEquals(colorOf(SeriesStyle.WARN), r.circles[0].third)
        // подсветка: вертикаль с x=slotX(0)=0, y1=0 (верх) — не базовая (y=99) и не goal
        assertTrue(r.lines.any { it.first == 0f && it.second == 0f })
    }
}
