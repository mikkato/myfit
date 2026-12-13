package ru.myfit.charts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Хост-тесты TrendMath (§9): ma7 (полное окно / null-окна / <3 -> null),
 * weeklyAggregate (iso-неделя с ПН, частичные недели, пустая неделя -> null,
 * фикстура 365), binByDay (плотность, дыры, граница года), gapShare.
 */
class TrendMathTest {

    // ── binByDay ────────────────────────────────────────────────────────────

    @Test fun binByDay_density_and_holes() {
        val pts = TrendMath.binByDay(
            "2026-12-01", "2026-12-05",
            mapOf("2026-12-01" to 1.0, "2026-12-03" to 3.0, "2026-12-05" to 5.0),
        )
        assertEquals(5, pts.size)
        assertEquals(listOf("2026-12-01", "2026-12-02", "2026-12-03", "2026-12-04", "2026-12-05"), pts.map { it.day })
        assertEquals(listOf(1.0, null, 3.0, null, 5.0), pts.map { it.value })
    }

    @Test fun binByDay_year_boundary() {
        val pts = TrendMath.binByDay("2025-12-30", "2026-01-02", mapOf("2026-01-01" to 10.0))
        assertEquals(listOf("2025-12-30", "2025-12-31", "2026-01-01", "2026-01-02"), pts.map { it.day })
        assertEquals(listOf(null, null, 10.0, null), pts.map { it.value })
    }

    @Test fun binByDay_single_day_window() {
        val pts = TrendMath.binByDay("2026-03-09", "2026-03-09", mapOf("2026-03-09" to 1.0))
        assertEquals(1, pts.size)
        assertEquals(1.0, pts[0].value!!, 1e-9)
    }

    // ── ma7 ─────────────────────────────────────────────────────────────────

    @Test fun ma7_full_window_average() {
        val pts = (1..10).map { ChartPoint("d%02d".format(it), it.toDouble()) }
        val m = TrendMath.ma7(pts)
        assertEquals(pts.size, m.size)
        // день 7 (индекс 6): окно 1..7 -> среднее 4.0
        assertEquals(4.0, m[6].value!!, 1e-9)
        // день 10 (индекс 9): окно 4..10 -> (4+10)/2 = 7.0
        assertEquals(7.0, m[9].value!!, 1e-9)
        // индексы 0..1: <3 значений в окне -> null (не выдумываем)
        assertNull(m[0].value)
        assertNull(m[1].value)
        // индекс 2: окно 1..3 -> 2.0
        assertEquals(2.0, m[2].value!!, 1e-9)
    }

    @Test fun ma7_null_skipped_in_window() {
        val pts = listOf(
            ChartPoint("a", 1.0), ChartPoint("b", null), ChartPoint("c", 3.0),
            ChartPoint("d", 5.0), ChartPoint("e", null),
        )
        val m = TrendMath.ma7(pts)
        // индекс 3: непустые в окне a,c,d -> (1+3+5)/3 = 3.0
        assertEquals(3.0, m[3].value!!, 1e-9)
        // индекс 4: те же три -> 3.0
        assertEquals(3.0, m[4].value!!, 1e-9)
        // индекс 1: a + b(null) => 1 значение < 3 -> null
        assertNull(m[1].value)
    }

    @Test fun ma7_less_than_three_values_null() {
        val pts = listOf(ChartPoint("a", 2.0), ChartPoint("b", 4.0))
        assertTrue(TrendMath.ma7(pts).all { it.value == null })
    }

    @Test fun ma7_output_same_days() {
        val pts = TrendMath.binByDay("2026-12-01", "2026-12-12", emptyMap())
        assertEquals(pts.map { it.day }, TrendMath.ma7(pts).map { it.day })
    }

    // ── weeklyAggregate ─────────────────────────────────────────────────────

    @Test fun weeklyAggregate_monday_keys_partial_weeks() {
        // СР 2026-12-02 .. ЧТ 2026-12-10: недели 2026-11-30 (ПН) и 2026-12-07.
        val pts = TrendMath.binByDay(
            "2026-12-02", "2026-12-10",
            mapOf(
                "2026-12-02" to 10.0, "2026-12-03" to 20.0,   // первая неделя
                "2026-12-07" to 100.0, "2026-12-09" to 300.0, // вторая; 12-08 — дыра
            ),
        )
        val w = TrendMath.weeklyAggregate(pts)
        assertEquals(listOf("2026-11-30", "2026-12-07"), w.map { it.day })
        assertEquals(15.0, w[0].value!!, 1e-9)   // (10+20)/2 — дни-дыры не в среднем
        assertEquals(200.0, w[1].value!!, 1e-9)  // (100+300)/2
    }

    @Test fun weeklyAggregate_sunday_belongs_to_monday_week() {
        // ВС 2026-12-06 — iso-неделя с ПН 2026-11-30.
        val w = TrendMath.weeklyAggregate(listOf(ChartPoint("2026-12-06", 7.0)))
        assertEquals("2026-11-30", w[0].day)
    }

    @Test fun weeklyAggregate_fully_empty_week_null() {
        val pts = TrendMath.binByDay("2026-12-07", "2026-12-13", emptyMap())
        val w = TrendMath.weeklyAggregate(pts)
        assertEquals(1, w.size)
        assertNull(w[0].value)
    }

    @Test fun weeklyAggregate_365_days_fixture_size() {
        // 365 дней 2026: 2026-01-01..2026-12-31 — високосный? 2026 нет (365).
        val pts = TrendMath.binByDay(
            "2026-01-02", "2026-12-31",
            (0 until 364).associate { i ->
                java.time.LocalDate.parse("2026-01-02").plusDays(i.toLong()).toString() to (i + 1).toDouble()
            },
        )
        val w = TrendMath.weeklyAggregate(pts)
        // недель с понедельника: от ПН 2025-12-29 до ПН 2026-12-28 включительно
        assertEquals(53, w.size)
        assertTrue(w.all { it.value != null })
        assertTrue(w.map { it.day }.sorted() == w.map { it.day })
    }

    // ── gapShare ────────────────────────────────────────────────────────────

    @Test fun gapShare_zero_and_majority() {
        val full = (1..10).map { ChartPoint("d$it", 1.0) }
        assertEquals(0.0, TrendMath.gapShare(full), 1e-9)
        val holed = (1..10).map { ChartPoint("d$it", if (it <= 7) 1.0 else null) }
        assertEquals(0.3, TrendMath.gapShare(holed), 1e-9)
        assertEquals(0.0, TrendMath.gapShare(emptyList()), 1e-9)
    }
}
