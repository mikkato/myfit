package ru.myfit.charts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Parity-золото §9: таблица (min,max,goal) -> (scale.min, scale.max,
 * fraction) против ДОСЛОВНОЙ формулы WeightScreen.kt:178-189
 * (pad = max((max-min)*0.08, floor); min-=pad; max+=pad; frac=(max-v)/(max-min)).
 */
class ChartScaleTest {

    /** Эталон — копия формулы WeightScreen (weights + goal, floor minPad);
     *  fraction по контракту §2 — «0 = низ, 1 = верх», то есть 1 минус
     *  WeightScreen-доля сверху (y_top = (maxV - v)/(maxV - minV)).
     *  Нулевой размах (span 0) WeightScreen даёт NaN — контракт ChartYScale
     *  фиксирует вместо NaN центр (0.5), здесь это отдельная ветка эталона. */
    private fun golden(values: List<Double>, goal: Double?, minPad: Double): Triple<Double, Double, (Double) -> Float> {
        val all = values + listOfNotNull(goal)
        var minV = all.min()
        var maxV = all.max()
        val pad = ((maxV - minV) * 0.08).coerceAtLeast(minPad)
        minV -= pad
        maxV += pad
        val span = maxV - minV
        return Triple(minV, maxV) { v ->
            if (span <= 0.0) 0.5f else (1f - ((maxV - v) / span).toFloat()).coerceIn(0f, 1f)
        }
    }

    private val cases = listOf(
        Triple(listOf(70.0, 90.0), null as Double?, 0.5),
        Triple(listOf(78.0, 82.0), 75.0, 0.5),
        Triple(listOf(80.0), 80.0, 0.5),          // одна точка, нулевой размах данных
        Triple(listOf(50.0, 50.0, 50.0), null, 0.0), // равные значения, floor 0
        Triple(listOf(1000.0, 9000.0), 8000.0, 0.0), // шаги
    )

    @Test fun parity_golden_table_against_weightscreen_formula() {
        for ((values, goal, floor) in cases) {
            val (gMin, gMax, gFrac) = golden(values, goal, floor)
            val s = ChartYScale.of(values, goal, minPad = floor)
            assertEquals("min для $values/$goal", gMin, s.min, 1e-12)
            assertEquals("max для $values/$goal", gMax, s.max, 1e-12)
            for (v in values + listOfNotNull(goal)) {
                assertEquals("fraction($v)", gFrac(v), s.fraction(v), 1e-6f)
            }
        }
    }

    @Test fun pad_floor_half_vs_zero() {
        // нулевой размах: floor 0.5 -> [v-0.5, v+0.5]; floor 0 -> span 0, fraction 0.5
        val a = ChartYScale.of(listOf(80.0, 80.0), null, minPad = 0.5)
        assertEquals(79.5, a.min, 1e-12)
        assertEquals(80.5, a.max, 1e-12)
        assertEquals(0.5f, a.fraction(80.0), 1e-6f)
        val b = ChartYScale.of(listOf(80.0, 80.0), null, minPad = 0.0)
        assertEquals(b.min, b.max, 1e-12)
        assertEquals(0.5f, b.fraction(80.0), 1e-6f) // нулевой размах — центр
    }

    @Test fun single_point_span_from_pad() {
        val s = ChartYScale.of(listOf(42.0), null, minPad = 0.0)
        // pad = max(0*0.08, 0) = 0 -> span 0 -> fraction 0.5 (центр)
        assertEquals(0.5f, s.fraction(42.0), 1e-6f)
    }

    @Test fun fraction_of_goal_outside_data() {
        // цель ниже всех данных (входит в scale): fraction(goal) = 0 (низ),
        // fraction(min данных) > 0 — доля цели читается под данными.
        val s = ChartYScale.of(listOf(90.0, 100.0), goal = 70.0)
        assertEquals(1f, s.fraction(s.max), 1e-6f)
        assertEquals(0f, s.fraction(s.min), 1e-6f)
        assertTrue(s.fraction(70.0) < s.fraction(90.0))
    }

    @Test fun empty_values_fallback() {
        val s = ChartYScale.of(emptyList(), null)
        assertEquals(0.0, s.min, 1e-12)
        assertEquals(1.0, s.max, 1e-12)
    }

    @Test fun bar_mode_min_forced_zero_top_padded() {
        val s = ChartYScale.of(listOf(2000.0, 6000.0), goal = 8000.0, minPad = 0.0, barMode = true)
        assertEquals(0.0, s.min, 1e-12)                    // база 0
        assertEquals(8000.0 + 8000.0 * 0.08, s.max, 1e-9)  // pad только сверху
        assertEquals(0f, s.fraction(0.0), 1e-6f)
    }
}
