package ru.myfit.nutrition

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.myfit.model.Sex

/**
 * Табличные кейсы BodyAssess (ТЗ §3.3 US Navy, §9.1 EMA-7/плато, §5.5 ИМТ):
 * ожидаемые значения — рукописные из формул ТЗ (Python double, точность 1e-6).
 */
class BodyAssessTest {

    // ── US Navy (константы — дословно ТЗ §3.3) ────────────────────────────────

    @Test
    fun `us navy male table cases`() {
        // ♂ 180/шея 38/талия 90: log10(52)=1.7160033, log10(180)=2.2552725
        // 495/(1.0324 − 0.19077×1.7160033 + 0.15456×2.2552725) − 450 = 19.811988…
        assertEquals(
            19.811988,
            BodyAssess.usNavyBodyFatPct(Sex.MALE, 180.0, 38.0, 90.0, null)!!,
            1e-5,
        )
        // ♂ 175/40/105 → 29.078089…
        assertEquals(
            29.078089,
            BodyAssess.usNavyBodyFatPct(Sex.MALE, 175.0, 40.0, 105.0, null)!!,
            1e-5,
        )
    }

    @Test
    fun `us navy female table cases`() {
        // ♀ 165/шея 33/талия 80/бедро 95: log10(142)=2.1522883, log10(165)=2.2174839
        // 495/(1.29579 − 0.35004×2.1522883 + 0.221×2.2174839) − 450 = 29.434238…
        assertEquals(
            29.434238,
            BodyAssess.usNavyBodyFatPct(Sex.FEMALE, 165.0, 33.0, 80.0, 95.0)!!,
            1e-5,
        )
        // ♀ 170/35/70/100 → 24.584705…
        assertEquals(
            24.584705,
            BodyAssess.usNavyBodyFatPct(Sex.FEMALE, 170.0, 35.0, 70.0, 100.0)!!,
            1e-5,
        )
    }

    @Test
    fun `us navy clamps to min and max`() {
        // Нижняя граница: муж. рост 160/шея 10/талия 11 → raw −91.6 → clamp 3.
        assertEquals(
            3.0,
            BodyAssess.usNavyBodyFatPct(Sex.MALE, 160.0, 10.0, 11.0, null)!!,
            1e-9,
        )
        // Верхняя граница: муж. рост 160/шея 10/талия 400 → raw 113.3 → clamp 70.
        assertEquals(
            70.0,
            BodyAssess.usNavyBodyFatPct(Sex.MALE, 160.0, 10.0, 400.0, null)!!,
            1e-9,
        )
    }

    @Test
    fun `us navy undefined inputs return null`() {
        // waist ≤ neck → log10 ≤ 0 → неопределено.
        assertNull(BodyAssess.usNavyBodyFatPct(Sex.MALE, 180.0, 90.0, 90.0, null))
        assertNull(BodyAssess.usNavyBodyFatPct(Sex.MALE, 180.0, 95.0, 90.0, null))
        // ♀ без бедра — формула неопределима.
        assertNull(BodyAssess.usNavyBodyFatPct(Sex.FEMALE, 165.0, 33.0, 80.0, null))
        // ♀ талия+бедро ≤ шеи.
        assertNull(BodyAssess.usNavyBodyFatPct(Sex.FEMALE, 165.0, 200.0, 60.0, 70.0))
    }

    // ── ИМТ (классы ТЗ §5.5: under|normal|over|obese, пороги ВОЗ) ─────────────

    @Test
    fun `bmi value and classes with boundary ownership`() {
        // 80 кг / 180 см: 80/1.69²… = 80/(1.8²) = 24.6913… → normal
        assertEquals(24.691358, BodyAssess.bmi(80.0, 180.0), 1e-5)
        assertEquals(BmiClass.NORMAL, BodyAssess.bmiClass(80.0, 180.0))
        // Границы belong верхнему классу (18.5→normal, 25→over, 30→obese).
        // При росте 169 см: 18.5×1.69² = 52.83795; 25×1.69² = 71.4025; 30×1.69² = 85.683.
        assertEquals(BmiClass.UNDER, BodyAssess.bmiClass(52.83, 169.0))   // 18.4972… < 18.5
        assertEquals(BmiClass.NORMAL, BodyAssess.bmiClass(52.84, 169.0))  // 18.5007…
        assertEquals(BmiClass.NORMAL, BodyAssess.bmiClass(71.40, 169.0))  // 24.9991…
        assertEquals(BmiClass.OVER, BodyAssess.bmiClass(71.41, 169.0))    // 25.0026…
        assertEquals(BmiClass.OVER, BodyAssess.bmiClass(85.68, 169.0))    // 29.999…
        assertEquals(BmiClass.OBESE, BodyAssess.bmiClass(85.69, 169.0))   // 30.0027…
    }

    // ── EMA-7 (α = 2/8 = 0.25) ────────────────────────────────────────────────

    @Test
    fun `ema7 hand_computed values`() {
        assertNull(BodyAssess.ema7(emptyList()))
        assertEquals(70.0, BodyAssess.ema7(listOf(70.0))!!, 1e-12)
        // [70, 72]: 70 + 0.25×2 = 70.5
        assertEquals(70.5, BodyAssess.ema7(listOf(70.0, 72.0))!!, 1e-12)
        // [70,72,71]: 70.5 + 0.25×0.5 = 70.625
        assertEquals(70.625, BodyAssess.ema7(listOf(70.0, 72.0, 71.0))!!, 1e-12)
        // Постоянный ряд → сам себя.
        assertEquals(75.0, BodyAssess.ema7(List(10) { 75.0 })!!, 1e-12)
    }

    @Test
    fun `collapse by day averages duplicates sorted asc`() {
        val p = BodyAssess.collapseByDay(
            listOf(
                BodyAssess.WeightPoint("2026-12-02", 81.0),
                BodyAssess.WeightPoint("2026-12-01", 80.0),
                BodyAssess.WeightPoint("2026-12-01", 82.0), // другой source того же дня
            ),
        )
        assertEquals(listOf("2026-12-01", "2026-12-02"), p.map { it.day })
        assertEquals(81.0, p[0].weightKg, 1e-12)
        assertEquals(81.0, p[1].weightKg, 1e-12)
    }

    // ── плато: 14 дней, Δ < 5 % (баннер ТЗ §9.1 A-M4) ─────────────────────────

    private fun flatTrend(base: Double, n: Int = 15) = List(n) { base }

    @Test
    fun `plateau requires full window`() {
        assertFalse(BodyAssess.isPlateau(flatTrend(80.0, 14))) // 14 < 15 наблюдений
        assertTrue(BodyAssess.isPlateau(flatTrend(80.0, 15)))
    }

    @Test
    fun `plateau delta strictly under five percent`() {
        // Ровно +5 % за окно — НЕ плато («<5 %» строгое).
        val at5 = List(15) { i -> if (i == 14) 84.0 else 80.0 }
        assertFalse(BodyAssess.isPlateau(at5))
        // 83.9: |3.9|/80 = 4.875 % < 5 % → плато.
        val under5 = List(15) { i -> if (i == 14) 83.9 else 80.0 }
        assertTrue(BodyAssess.isPlateau(under5))
        // −5 % тоже граница: 76.0 ровно → не плато; 76.1 → плато.
        assertFalse(BodyAssess.isPlateau(List(15) { i -> if (i == 14) 76.0 else 80.0 }))
        assertTrue(BodyAssess.isPlateau(List(15) { i -> if (i == 14) 76.1 else 80.0 }))
    }

    @Test
    fun `plateau looks only at window tail`() {
        // Движение было давно, последние 15 точек стабильны → плато.
        val t = List(10) { 90.0 } + flatTrend(80.0, 15)
        assertTrue(BodyAssess.isPlateau(t))
        // Движение внутри окна → не плато.
        val moving = List(14) { 80.0 } + listOf(70.0)
        assertFalse(BodyAssess.isPlateau(moving))
    }

    // ── SqlGateway-путь: EMA/плато из weight_log (М1-паттерн) ─────────────────

    @Test
    fun `ema trend and plateau from weight log`() {
        val conn = openSchemaV01Connection()
        val gw = JdbcSqlGateway(conn)
        conn.use { c ->
            c.createStatement().use { s ->
                // 16 дней по 75.0 (разные source для дублей первых двух)
                for (d in 1..16) {
                    val day = "2026-11-%02d".format(d)
                    s.execute("INSERT INTO weight_log(day, weight_kg, source, created_at) VALUES('$day', 75.0, 'manual', $d)")
                }
                s.execute("INSERT INTO weight_log(day, weight_kg, source, created_at) VALUES('2026-11-01', 77.0, 'hc', 100)")
            }
            val trend = BodyAssess.emaTrendFromWeightLog(gw)
            assertEquals(16, trend.size)
            // Первый день: дубли схлопнуты средним (75+77)/2 = 76.
            assertEquals(76.0, trend.first(), 1e-12)
            // Второй: 76 + 0.25×(75−76) = 75.75
            assertEquals(75.75, trend[1], 1e-12)
            // Стабильный вес → плато true (16 ≥ 15 наблюдений).
            assertTrue(BodyAssess.isPlateauFromWeightLog(gw))
        }
    }

    @Test
    fun `empty weight log yields empty trend and no plateau`() {
        val conn = openSchemaV01Connection()
        val gw = JdbcSqlGateway(conn)
        assertTrue(BodyAssess.emaTrendFromWeightLog(gw).isEmpty())
        assertFalse(BodyAssess.isPlateauFromWeightLog(gw))
        conn.close()
    }
}
