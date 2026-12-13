package ru.myfit.nutrition

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * WeightTrend (A-M4): усреднение по дням, EMA-7 на полной истории, плато-флаг
 * через BodyAssess, окно 30/90, разбор поля ввода диалога. Ряды — те же
 * инварианты, что BodyAssessTest проверяет на самой формуле.
 */
class WeightTrendTest {

    private fun entry(id: Long, day: String, kg: Double, at: Long = id) =
        WeightTrend.Entry(id, day, kg, "manual", at)

    /** Дни 2026-11-01 + i на i в [0,n). */
    private fun days(n: Int, start: String = "2026-11-01"): List<String> {
        val d0 = java.time.LocalDate.parse(start)
        return (0 until n).map { d0.plusDays(it.toLong()).toString() }
    }

    @Test
    fun `empty entries give empty series`() {
        val s = WeightTrend.series(emptyList(), 70.0)
        assertEquals(0, s.days.size)
        assertFalse(s.plateau)
        assertEquals(70.0, s.goalKg!!, 1e-9)
    }

    @Test
    fun `duplicate days collapse to average`() {
        val s = WeightTrend.series(
            listOf(
                entry(1, "2026-11-02", 80.0),
                entry(2, "2026-11-01", 81.0),
                entry(3, "2026-11-02", 78.0, at = 5), // тот же день другим source
            ),
            goalKg = null,
        )
        assertEquals(listOf("2026-11-01", "2026-11-02"), s.days)
        assertEquals(79.0, s.weights[1], 1e-9)
        assertNull(s.goalKg)
    }

    @Test
    fun `ema follows canonical BodyAssess ema7 on prefixes`() {
        val weights = listOf(82.0, 81.5, 81.0, 80.4, 80.1, 79.8, 79.5, 79.0)
        val s = WeightTrend.series(
            weights.mapIndexed { i, kg -> entry(i.toLong() + 1, days(weights.size)[i], kg) },
            goalKg = 75.0,
        )
        assertEquals(weights.size, s.ema.size)
        assertEquals(weights.first(), s.ema.first(), 1e-9)
        // канон: ema7 на префиксах
        for (i in weights.indices) {
            assertEquals(BodyAssess.ema7(weights.take(i + 1))!!, s.ema[i], 1e-9)
        }
        // EMA сглаживает: последний EMA выше последнего факта при падении
        assertTrue(s.ema.last() > s.weights.last())
    }

    @Test
    fun `plateau flag true on flat 15-day ema, false on moving trend`() {
        val flat = List(15) { 80.0 }
        val sFlat = WeightTrend.series(
            flat.mapIndexed { i, kg -> entry(i.toLong() + 1, days(flat.size)[i], kg) },
            goalKg = null,
        )
        assertTrue(sFlat.plateau)

        val falling = (0 until 15).map { 85.0 - it * 0.5 } // −7.5 за окно > 5 %
        val sFalling = WeightTrend.series(
            falling.mapIndexed { i, kg -> entry(i.toLong() + 1, days(falling.size)[i], kg) },
            goalKg = null,
        )
        assertFalse(sFalling.plateau)

        // Короткая история (<15 точек) — о плато судить рано.
        val short = List(10) { 80.0 }
        val sShort = WeightTrend.series(
            short.mapIndexed { i, kg -> entry(i.toLong() + 1, days(short.size)[i], kg) },
            goalKg = null,
        )
        assertFalse(sShort.plateau)
    }

    @Test
    fun `window truncates days but keeps full-history ema values`() {
        // 100 дней: первые 90 на 80, последние 10 — 70 (EMA ещё не сошёл).
        val all = days(100).mapIndexed { i, d ->
            entry(i.toLong() + 1, d, if (i < 90) 80.0 else 70.0)
        }
        val full = WeightTrend.series(all, goalKg = 68.0)
        val last = full.days.last()
        val w30 = WeightTrend.window(full, WeightTrend.RANGE_30, last)
        assertEquals(30, w30.days.size)
        assertEquals(last, w30.days.last())
        // EMA окна = EMA полного ряда на тех же днях (окно не пересчитывает)
        val idx = full.days.indexOf(w30.days.first())
        assertEquals(full.ema[idx], w30.ema.first(), 1e-9)
        assertEquals(68.0, w30.goalKg!!, 1e-9)
        // 90-дневное окно шире 30-дневного и влезает целиком в историю 100
        val w90 = WeightTrend.window(full, WeightTrend.RANGE_90, last)
        assertEquals(90, w90.days.size)
        assertTrue(w30.ema.last() > 70.0) // сглаживание полной историей заметно
    }

    @Test
    fun `window on empty series is a no-op`() {
        val w = WeightTrend.window(WeightTrend.Series.Empty, 30, "2026-12-13")
        assertEquals(0, w.days.size)
    }

    @Test
    fun `parse kg accepts comma and dot within valid range`() {
        assertEquals(78.5, WeightTrend.parseKg("78.5")!!, 1e-9)
        assertEquals(78.5, WeightTrend.parseKg(" 78,5 ")!!, 1e-9)
        assertEquals(0.1, WeightTrend.parseKg("0,1")!!, 1e-9)
        assertEquals(300.0, WeightTrend.parseKg("300")!!, 1e-9)
        assertNull(WeightTrend.parseKg(""))
        assertNull(WeightTrend.parseKg("abc"))
        assertNull(WeightTrend.parseKg("78,5,5"))
        assertNull(WeightTrend.parseKg("0.05"))
        assertNull(WeightTrend.parseKg("300.1"))
        assertNull(WeightTrend.parseKg("-5"))
    }
}
