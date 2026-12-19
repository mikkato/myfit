package ru.myfit.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.myfit.charts.ChartKind
import ru.myfit.charts.SeriesStyle
import ru.myfit.charts.TrendMath
import ru.myfit.data.SleepDay
import ru.myfit.data.TrendRepository
import ru.myfit.data.VitalsDay

private const val NBSP = "\u00A0"

private fun steps(day: String, n: Int) = TrendRepository.StepsDay(day, n, "hc")
private fun nutrition(day: String, kcal: Double, p: Double = 0.0, f: Double = 0.0, c: Double = 0.0) =
    TrendRepository.NutritionDay(day, kcal, p, f, c)

private fun sleep(
    day: String,
    dur: Long,
    deep: Long? = 90,
    light: Long? = 250,
    rem: Long? = 80,
    awake: Long? = 0,
) = SleepDay(day, dur, deep, light, rem, awake, "23:00", "07:00", "hc")

/**
 * Чистые мапперы TrendSpecs (CHARTS-DESIGN §9): столбец-в-цели/недобор,
 * ступенчатая норма, стек-порядок стадий, NULL-стадия остаётся дырой,
 * итоговые строки с русскими форматами (разряд — неразделительный пробел).
 */
class TrendSpecsTest {

    // ── Форматирование ────────────────────────────────────────────────────────

    @Test
    fun `fmtInt groups thousands with nbsp`() {
        assertEquals("7${NBSP}940", TrendSpecs.fmtInt(7940.0))
        assertEquals("8${NBSP}000", TrendSpecs.fmtInt(8000.0))
        assertEquals("999", TrendSpecs.fmtInt(999.4))
        assertEquals("1${NBSP}000${NBSP}000", TrendSpecs.fmtInt(1_000_000.0))
        assertEquals("0", TrendSpecs.fmtInt(0.0))
    }

    @Test
    fun `fmt1 uses russian comma`() {
        assertEquals("7,4", TrendSpecs.fmt1(7.4))
        assertEquals("0,0", TrendSpecs.fmt1(0.0))
        assertEquals("-1,3", TrendSpecs.fmt1(-1.25))
    }

    @Test
    fun `russian plural forms`() {
        assertEquals("день", TrendSpecs.plural(1, "день", "дня", "дней"))
        assertEquals("дня", TrendSpecs.plural(3, "день", "дня", "дней"))
        assertEquals("дней", TrendSpecs.plural(5, "день", "дня", "дней"))
        assertEquals("дней", TrendSpecs.plural(11, "день", "дня", "дней"))
        assertEquals("день", TrendSpecs.plural(21, "день", "дня", "дней"))
    }

    @Test
    fun `duration formats hours and minutes`() {
        assertEquals("7${NBSP}ч${NBSP}36${NBSP}мин", TrendSpecs.fmtDurationMin(456.0))
        assertEquals("8${NBSP}ч", TrendSpecs.fmtDurationMin(480.0))
        assertEquals("45${NBSP}мин", TrendSpecs.fmtDurationMin(45.0))
    }

    // ── Шаги ──────────────────────────────────────────────────────────────────

    @Test
    fun `steps spec is one bar series with goal line and legend ids`() {
        // Правка владельца 19.12 («график шагов — треш»): ОДНА бар-серия
        // факта (раскраску «в цели/недобор» делает ChartLayout.barArgb),
        // горизонталь цели, MA7 акцентом; легенда привязана к сериям id.
        val spec = TrendSpecs.stepsSpec(
            "2026-12-01", "2026-12-03",
            listOf(steps("2026-12-01", 9_000), steps("2026-12-03", 5_000)),
        )
        assertEquals(ChartKind.BAR, spec.kind)
        assertEquals(8_000.0, spec.goalValue!!, 1e-9)
        val bars = spec.series.first { it.id == "steps" }
        assertTrue(bars.bar)
        // Плотный ряд binByDay: 3 дня; 2026-12-02 — дыра (null ≠ 0, C-4).
        assertEquals(3, bars.points.size)
        assertEquals(9_000.0, bars.points[0].value!!, 1e-9)
        assertNull(bars.points[1].value)
        assertEquals(5_000.0, bars.points[2].value!!, 1e-9)
        assertTrue(spec.series.any { it.id == "steps_ma7" && !it.bar })
        assertEquals(
            setOf("steps", "goal", "steps_ma7"),
            spec.legend.map { it.seriesId }.toSet(),
        )
        assertEquals("График шагов", spec.semanticsLabel)
        assertTrue(spec.emptyText.isNotBlank())
    }

    @Test
    fun `withoutHidden hides series and goal for legend toggles`() {
        val spec = TrendSpecs.stepsSpec(
            "2026-12-01", "2026-12-03",
            listOf(steps("2026-12-01", 9_000)),
        )
        val hidden = spec.withoutHidden(setOf("steps_ma7", "goal"))
        assertEquals(listOf("steps"), hidden.series.map { it.id })
        assertNull(hidden.goalValue)
        assertEquals(listOf("steps"), hidden.legend.map { it.seriesId })
        // Пустой набор — тот же объект (remember-стабильность).
        assertEquals(spec, spec.withoutHidden(emptySet()))
    }

    @Test
    fun `steps summary russian numbers`() {
        val rows = listOf(
            steps("2026-12-01", 8_000), steps("2026-12-02", 7_880),
            steps("2026-12-03", 8_000), steps("2026-12-04", 7_000),
        )
        // среднее 7720 -> 'в среднем 7 720 · цель достигнута 2 из 4'
        assertEquals(
            "в среднем 7${NBSP}720 · цель достигнута 2 из 4",
            TrendSpecs.stepsSummary(rows),
        )
        assertNull(TrendSpecs.stepsSummary(emptyList()))
    }

    // ── Питание ───────────────────────────────────────────────────────────────

    @Test
    fun `nutrition spec is stepped bar with norm line sorted by day`() {
        val spec = TrendSpecs.nutritionSpec(
            "2026-12-01", "2026-12-03",
            listOf(nutrition("2026-12-01", 1_800.0), nutrition("2026-12-03", 2_200.0)),
            mapOf("2026-12-03" to 2_000.0, "2026-12-01" to 1_900.0),
        )
        assertTrue(spec.stepLine)
        assertEquals(ChartKind.BAR, spec.kind)
        val norm = spec.series.first { it.id == "kcal_norm" }.points
        assertEquals(listOf("2026-12-01", "2026-12-03"), norm.map { it.day })
        assertNull(spec.goalValue)  // норма — линия, не горизонталь
        val kcal = spec.series.first { it.id == "kcal" }.points
        assertEquals(3, kcal.size)
        assertNull(kcal[1].value)   // дыра != ноль (2026-12-02 дневника нет)
    }

    @Test
    fun `nutrition summary russian average`() {
        assertEquals(
            "в среднем 2${NBSP}000 ккал",
            TrendSpecs.nutritionSummary(listOf(nutrition("2026-12-01", 1_500.0), nutrition("2026-12-02", 2_500.0))),
        )
        assertNull(TrendSpecs.nutritionSummary(emptyList()))
    }

    @Test
    fun `macros spec stacks one group with protein fat carb colors`() {
        val spec = TrendSpecs.macrosSpec(
            "2026-12-01", "2026-12-01",
            listOf(nutrition("2026-12-01", 500.0, p = 30.0, f = 20.0, c = 40.0)),
        )
        assertEquals(ChartKind.STACKED_BAR, spec.kind)
        assertEquals(setOf("macros"), spec.series.mapNotNull { it.stackGroup }.toSet())
        assertEquals(
            listOf(SeriesStyle.PROTEIN, SeriesStyle.FAT, SeriesStyle.CARBS),
            spec.series.map { it.style },
        )
        assertEquals(120.0, spec.series[0].points.first().value!!, 1e-9)  // 30 г × 4
        assertEquals(180.0, spec.series[1].points.first().value!!, 1e-9)  // 20 г × 9
    }

    // ── Сон ───────────────────────────────────────────────────────────────────

    @Test
    fun `sleep spec stacks stages bottom-up and keeps null stage as hole`() {
        val spec = TrendSpecs.sleepSpec(
            "2026-12-01", "2026-12-02",
            listOf(
                sleep("2026-12-01", dur = 450, deep = 90, light = 250, rem = 80, awake = 30),
                sleep("2026-12-02", dur = 420, deep = null, light = null, rem = null, awake = null),
            ),
        )
        assertEquals(ChartKind.STACKED_BAR, spec.kind)
        val stages = spec.series.filter { it.stackGroup == "sleep_stages" }
        assertEquals(
            listOf("sleep_deep", "sleep_light", "sleep_rem", "sleep_awake"),
            stages.map { it.id },   // порядок снизу вверх (§3)
        )
        val deep = stages.first().points
        assertEquals(90.0, deep[0].value!!, 1e-9)
        assertNull(deep[1].value)    // NULL-стадия — дыра (рендер штрихует), не 0
        val duration = spec.series.first { it.id == "sleep_duration" }.points
        assertEquals(420.0, duration[1].value!!, 1e-9)
    }

    @Test
    fun `sleep summary average duration and deep rem share`() {
        val rows = listOf(
            sleep("2026-12-01", dur = 480, deep = 96, rem = 96),
            sleep("2026-12-02", dur = 480, deep = 48, rem = 48),
        )
        // среднее 480 мин = 8 ч; (96+96+48+48)/960 = 30 %
        assertEquals(
            "в среднем 8${NBSP}ч · глубокий + REM 30${NBSP}%",
            TrendSpecs.sleepSummary(rows),
        )
        assertNull(TrendSpecs.sleepSummary(emptyList()))
    }

    @Test
    fun `sleep summary without stages omits share`() {
        assertEquals(
            "в среднем 7${NBSP}ч${NBSP}30${NBSP}мин",
            TrendSpecs.sleepSummary(listOf(sleep("2026-12-01", dur = 450, deep = null, light = null, rem = null, awake = null))),
        )
    }

    @Test
    fun `sleep share spec marks stage-less day as hole`() {
        val spec = TrendSpecs.sleepShareSpec(
            "2026-12-01", "2026-12-02",
            listOf(
                sleep("2026-12-01", dur = 400, deep = 100, rem = 100),
                sleep("2026-12-02", dur = 400, deep = null, light = null, rem = null, awake = null),
            ),
        )
        val pts = spec.series.first().points
        assertEquals(50.0, pts[0].value!!, 1e-9)
        assertNull(pts[1].value)
    }

    // ── Здоровье ──────────────────────────────────────────────────────────────

    @Test
    fun `vitals spec has rhr and hrv lines and keeps nulls`() {
        val rows = listOf(
            VitalsDay("2026-12-01", 56, 40.0, null, null, null, null, "hc"),
            VitalsDay("2026-12-02", null, null, null, null, null, null, "hc"),
        )
        val spec = TrendSpecs.vitalsSpec("2026-12-01", "2026-12-02", rows)
        assertEquals(ChartKind.LINE, spec.kind)
        val rhr = spec.series.first { it.id == "rhr" }.points
        assertEquals(56.0, rhr[0].value!!, 1e-9)
        assertNull(rhr[1].value)
        val hrv = spec.series.first { it.id == "hrv" }.points
        assertEquals(40.0, hrv[0].value!!, 1e-9)
        assertNull(hrv[1].value)
    }

    @Test
    fun `vitals warn markers flow from rhrWarnDays`() {
        // Маркеры — сквозная проводка: days(spec.markers) == TrendMath.rhrWarnDays
        // (медиана/+6/серия-3 — тестирует ядро core/charts, здесь только связь).
        val rows = (1..6).map { i ->
            VitalsDay(
                "2026-12-0$i",
                restingHr = if (i <= 3) 55 else 61 + i,
                hrvMs = null, spo2Avg = null, bodyFatPct = null, vo2Max = null, heightCm = null,
                source = "hc",
            )
        }
        val dense = TrendMath.binByDay(
            "2026-12-01", "2026-12-06",
            rows.mapNotNull { v -> v.restingHr?.let { v.day to it.toDouble() } }.toMap(),
        )
        val spec = TrendSpecs.vitalsSpec("2026-12-01", "2026-12-06", rows)
        assertEquals(TrendMath.rhrWarnDays(dense), spec.markers.map { it.day })
        assertTrue(spec.markers.all { it.label != null })
    }

    @Test
    fun `vitals summary numbers and warn suffix`() {
        val rows = (1..3).map { i ->
            VitalsDay("2026-12-0$i", 55 + i, (38 + i).toDouble(), null, null, null, null, "hc")
        }
        val s = TrendSpecs.vitalsSummary("2026-12-01", "2026-12-03", rows)!!
        assertTrue(s.startsWith("в среднем") || s.startsWith("пульс"))
        assertTrue("содержит уд/мин: $s", s.contains("уд/мин"))
        assertTrue("содержит HRV: $s", s.contains("HRV"))
        assertNull(TrendSpecs.vitalsSummary("2026-12-01", "2026-12-03", emptyList()))
    }

    // ── Пороги данных / дыры ──────────────────────────────────────────────────

    @Test
    fun `hasEnoughData needs three valued points`() {
        val two = TrendSpecs.stepsSpec(
            "2026-12-01", "2026-12-05",
            listOf(steps("2026-12-01", 100), steps("2026-12-02", 200)),
        )
        assertTrue(!TrendSpecs.hasEnoughData(two))
        val three = TrendSpecs.stepsSpec(
            "2026-12-01", "2026-12-05",
            listOf(steps("2026-12-01", 100), steps("2026-12-02", 200), steps("2026-12-03", 300)),
        )
        assertTrue(TrendSpecs.hasEnoughData(three))
    }

    @Test
    fun `gap days text appears only above twenty percent`() {
        val dense20 = TrendMath.binByDay("2026-12-01", "2026-12-05", mapOf("2026-12-01" to 1.0))
        // 4 дыры из 5 = 80 % > 20 % -> подпись «4 дня без данных»
        assertEquals("4 дня без данных", TrendSpecs.gapDaysText(dense20))
        val denseOk = TrendMath.binByDay(
            "2026-12-01", "2026-12-05",
            mapOf("2026-12-01" to 1.0, "2026-12-02" to 1.0, "2026-12-03" to 1.0, "2026-12-04" to 1.0),
        )
        assertNull(TrendSpecs.gapDaysText(denseOk))
        val noGaps = TrendMath.binByDay(
            "2026-12-01", "2026-12-03",
            mapOf("2026-12-01" to 1.0, "2026-12-02" to 1.0, "2026-12-03" to 1.0),
        )
        assertNull(TrendSpecs.gapDaysText(noGaps))
    }
}
