package ru.myfit.charts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * §9 PureApiTest: ядро загружается и вызывается на хост-JVM без единого
 * Android/Compose-типа (прямые вызовы публичных типов); ChartPoint.value
 * nullable; SeriesStyle исчерпывающ (when-полнота компилятора).
 */
class PureApiTest {

    @Test fun chart_point_value_is_nullable() {
        val hole: ChartPoint = ChartPoint("2026-12-13", null)
        val real: ChartPoint = ChartPoint("2026-12-13", 0.0)
        assertNull(hole.value)
        assertEquals(0.0, real.value!!, 1e-9) // дыра != ноль (C-4)
    }

    @Test fun series_style_exhaustive() {
        val all = SeriesStyle.entries
        assertEquals(8, all.size)
        // when-полнота: компилятор гарантирует исчерпываемость без else
        val names = all.joinToString("|") { style ->
            when (style) {
                SeriesStyle.PRIMARY -> "primary"
                SeriesStyle.STEPS_ACCENT -> "steps"
                SeriesStyle.OUTLINE -> "outline"
                SeriesStyle.DIM -> "dim"
                SeriesStyle.PROTEIN -> "protein"
                SeriesStyle.FAT -> "fat"
                SeriesStyle.CARBS -> "carbs"
                SeriesStyle.WARN -> "warn"
            }
        }
        assertTrue(names.startsWith("primary"))
        assertTrue(names.endsWith("warn"))
    }

    @Test fun step_goal_frozen() {
        assertEquals(8000, ChartGoals.STEP_GOAL)
    }

    @Test fun core_types_instantiate_without_android() {
        // Прямые вызовы всех публичных типов ядра — загрузка классов на JVM.
        val spec = ChartSpec(
            kind = ChartKind.LINE,
            series = listOf(
                ChartSeries(
                    id = "rhr", label = "пульс",
                    points = TrendMath.binByDay("2026-12-01", "2026-12-03", mapOf("2026-12-01" to 60.0, "2026-12-02" to 61.0, "2026-12-03" to 62.0)),
                    style = SeriesStyle.PRIMARY,
                ),
            ),
            fromDay = "2026-12-01", toDay = "2026-12-03",
            markers = listOf(PointMarker("2026-12-03", null)),
            legend = listOf(LegendEntry("пульс", SeriesStyle.PRIMARY, dashed = false)),
            emptyText = "Данных пока мало",
            semanticsLabel = "График пульса",
        )
        val plan = ChartLayout.of(spec)
        assertEquals(3, plan.days.size)
        assertEquals(1, plan.lineSeries.size)
        assertTrue(plan.barSeries.isEmpty())
        // ChartCanvas — чистый интерфейс: тестовая реализация без Android.
        var strokes = 0
        val recorder = object : ChartCanvas {
            override fun line(x1: Float, y1: Float, x2: Float, y2: Float, widthPx: Float, colorArgb: Int, dash: FloatArray?) { strokes++ }
            override fun path(points: List<Pair<Float, Float>>, widthPx: Float, colorArgb: Int, dash: FloatArray?) { strokes++ }
            override fun filledRect(x: Float, y: Float, w: Float, h: Float, colorArgb: Int, cornerPx: Float) = Unit
            override fun filledCircle(cx: Float, cy: Float, rPx: Float, colorArgb: Int) = Unit
            override fun arc(cx: Float, cy: Float, rPx: Float, startDeg: Float, sweepDeg: Float, widthPx: Float, colorArgb: Int) = Unit
            override fun hatchRect(x: Float, y: Float, w: Float, h: Float, colorArgb: Int) = Unit
            override fun text(s: String, x: Float, y: Float, sizePx: Float, colorArgb: Int) = Unit
        }
        ChartLayout.draw(recorder, plan, ChartGeometry(3, 300f, 100f), colorOf = { 0 }, baseLineArgb = 0, holeArgb = 0)
        // как минимум: базовая линия + сегмент линии ряда
        assertTrue(strokes >= 2)
    }
}
