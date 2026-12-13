package ru.myfit.reports

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.myfit.reports.collect.NutritionCollector
import ru.myfit.reports.collect.SleepCollector
import ru.myfit.reports.collect.StepsCollector
import ru.myfit.reports.collect.VitalsCollector
import ru.myfit.reports.collect.WeightCollector

/**
 * Collectors на sqlite-jdbc фикстуре TestDb.seedWeek (golden-числа): срывы
 * КБЖУ, EMA веса, шаги к цели; sleep/vitals при ОТСУТСТВИИ таблиц — «нет
 * данных» без падения (§1.4/§7.3).
 */
class CollectorsTest {

    private val range = ReportRange("2026-12-07", "2026-12-13")

    @Test
    fun `nutrition digest golden days and avg kcal`() {
        val (_, gateway) = TestDb.gateway()
        TestDb.seedWeek(gateway)
        val collector = NutritionCollector(gateway)
        val digest = collector.digest(range)
        // 7 дней с дневником; сумма ккал = 14 400 + топы 1000+1000+2000 = 18 400,
        // среднее по 7 дням = 2 628,57…
        assertEquals(7, digest.daysLogged)
        assertEquals(18400.0 / 7, digest.avgKcal, 0.01)
    }

    @Test
    fun `nutrition section golden avg and breakdowns`() {
        val (_, gateway) = TestDb.gateway()
        TestDb.seedWeek(gateway)
        val section = NutritionCollector(gateway).collect(range)
        assertFalse(section.noData)
        assertTrue("средние ккал: ${section.dataLines}", section.dataLines.contains("2 629 ккал"))
        assertTrue("дни с дневником: ${section.dataLines}", section.dataLines.contains("Дней с дневником: 7 из 7"))
        // Срывы (дневная сумма > 2000*1,1 = 2 200): 07=2500, 09=2600, 11=2800,
        // 12=2800, 13=3900 → 5; 08=2000 и 10=1800 не срывы.
        assertTrue("срывы: ${section.dataLines}", section.dataLines.contains("Дней-срывов (профицит над целью более 10 %): 5"))
    }

    @Test
    fun `breakdowns section lists days with kcal`() {
        val (_, gateway) = TestDb.gateway()
        TestDb.seedWeek(gateway)
        val section = NutritionCollector(gateway).breakdowns(range)
        // Отсортировано по убыванию ккал: 13 (3 900) — первый.
        assertTrue(section.dataLines.contains("2026-12-13: 3 900 ккал при цели 2 000 ккал"))
        assertTrue(section.dataLines.contains("2026-12-07: 2 500 ккал при цели 2 000 ккал"))
    }

    @Test
    fun `top products grouped and limited`() {
        val (_, gateway) = TestDb.gateway()
        TestDb.seedWeek(gateway)
        val section = NutritionCollector(gateway).topProducts(range)
        // Суммы по продуктам: Каша 14 400 (7 обедов), Гречка 2 000, Рис 2 000.
        assertTrue("топ: ${section.dataLines}", section.dataLines.startsWith("- 1. Каша: 14 400 ккал"))
        assertTrue("топ: ${section.dataLines}", section.dataLines.contains("Гречка: 2 000 ккал"))
    }

    @Test
    fun `weight section golden ema7 endpoint`() {
        val (_, gateway) = TestDb.gateway()
        TestDb.seedWeek(gateway)
        val section = WeightCollector(gateway).collect(range)
        assertFalse(section.noData)
        assertTrue(section.dataLines.contains("Вес в начале периода: 80,0 кг"))
        assertTrue(section.dataLines.contains("Вес в конце периода: 77,0 кг"))
        // EMA-7 по полному ряду (α=0.25): 80,80,79,79,78,78,77 → 78,409 → «78,4».
        assertTrue("EMA: ${section.dataLines}", section.dataLines.contains("EMA-7 на конец периода: 78,4 кг"))
    }

    @Test
    fun `weight empty table degrades without exception`() {
        val (_, gateway) = TestDb.gateway()
        val section = WeightCollector(gateway).collect(range)
        assertTrue(section.noData)
        assertEquals("Данных о весе за период нет.", section.dataLines)
    }

    @Test
    fun `steps golden sum avg and goal days`() {
        val (_, gateway) = TestDb.gateway()
        TestDb.seedWeek(gateway)
        val section = StepsCollector(gateway).collect(range, goal = ReportCatalog.DEFAULT_STEP_GOAL)
        assertTrue(section.dataLines.contains("Шаги всего: 52 500 шаг."))
        assertTrue(section.dataLines.contains("Средние шаги в сутки: 7 500 шаг."))
        assertTrue(section.dataLines.contains("Дней у цели и выше: 4"))
        assertTrue(section.dataLines.contains("Цель: 8 000 шаг. в сутки"))
    }

    @Test
    fun `steps goal days lists dates`() {
        val (_, gateway) = TestDb.gateway()
        TestDb.seedWeek(gateway)
        val section = StepsCollector(gateway).goalDays(range)
        assertTrue(section.dataLines.contains("2026-12-07: 9 000 шаг."))
        assertTrue(section.dataLines.contains("2026-12-10: 12 000 шаг."))
    }

    @Test
    fun `sleep collector degrades when table absent`() {
        // Таблица sleep_daily НЕ создана (параллельный ребёнок ещё не завёл).
        val (_, gateway) = TestDb.gateway(withSleepVitals = false)
        val section = SleepCollector(gateway).collect(range)
        assertTrue(section.noData)
        assertEquals("Данных о сне за период нет.", section.dataLines)
        assertFalse(section.prose)
    }

    @Test
    fun `vitals collector degrades when table absent`() {
        val (_, gateway) = TestDb.gateway(withSleepVitals = false)
        val section = VitalsCollector(gateway).collect(range)
        assertTrue(section.noData)
        assertEquals("Данных о витальных показателях за период нет.", section.dataLines)
        val body = VitalsCollector(gateway).bodyComposition(range)
        assertTrue(body.noData)
        assertEquals("Данных о составе тела нет.", body.dataLines)
    }

    @Test
    fun `sleep collector golden when table present`() {
        val (_, gateway) = TestDb.gateway()
        gateway.exec(
            "INSERT INTO sleep_daily(day, duration_min, deep_min, light_min, rem_min, awake_min, bed_time, wake_time, source) " +
                "VALUES ('2026-12-07', 480, 90, 250, 120, 20, '23:00', '07:00', 'hc')",
        )
        gateway.exec(
            "INSERT INTO sleep_daily(day, duration_min, deep_min, light_min, rem_min, awake_min, bed_time, wake_time, source) " +
                "VALUES ('2026-12-08', 420, 60, 240, 100, 20, '23:30', '06:30', 'hc')",
        )
        val section = SleepCollector(gateway).collect(range)
        assertFalse(section.noData)
        assertTrue(section.dataLines.contains("Средняя длительность сна: 7,5 ч"))
        assertTrue(section.dataLines.contains("Медиана отбоя: 23:00"))
    }

    @Test
    fun `facade weekly brief has five sections and sources`() {
        val (_, gateway) = TestDb.gateway()
        TestDb.seedWeek(gateway)
        val collector = ReportDataCollector(gateway)
        val brief = collector.collect(
            ReportSpec(ReportTypeId.WEEKLY_PROGRESS, range),
            createdAtMs = 0L,
        )
        assertEquals(
            listOf("week_summary", "nutrition", "weight", "steps", "conclusion"),
            brief.sections.map { it.id },
        )
        assertEquals(
            listOf("food_entries", "norms_daily", "weight_log", "steps_daily"),
            brief.meta.sources,
        )
        // A-1: каждое число каждой секции — из БД; conclusion склеивает блоки.
        val conclusion = brief.sections.first { it.id == "conclusion" }
        assertTrue(conclusion.dataLines.contains("**Питание**"))
        assertTrue(conclusion.prose)
        assertFalse(collector.allEmpty(brief))
    }

    @Test
    fun `facade degrades sleep type without sleep tables`() {
        val (_, gateway) = TestDb.gateway(withSleepVitals = false)
        val collector = ReportDataCollector(gateway)
        val brief = collector.collect(
            ReportSpec(ReportTypeId.SLEEP_RECOVERY, range),
            createdAtMs = 0L,
        )
        // Все секции сухи, проза не запрошена ни у одной (§1.4).
        assertTrue(brief.sections.all { it.noData })
        assertTrue(brief.sections.none { it.prose })
        assertTrue(collector.allEmpty(brief))
    }

    @Test
    fun `facade survives broken nutrition gateway`() {
        val (connection, gateway) = TestDb.gateway()
        connection.use {
            TestDb.seedWeek(gateway)
            // Гейт питания «сломан»: любой запрос падает — фасад сушит секции,
            // не бросает (§7.3).
            val broken = object : SqlGateway {
                override fun exec(sql: String, args: List<Any?>) = error("БД занята")
                override fun query(sql: String, args: List<Any?>) = error("БД занята")
            }
            val collector = ReportDataCollector(gateway, nutrition = broken)
            val brief = collector.collect(
                ReportSpec(ReportTypeId.WEEKLY_PROGRESS, range),
                createdAtMs = 0L,
            )
            val nutrition = brief.sections.first { it.id == "nutrition" }
            assertTrue("упавший collector обязан дать noData", nutrition.noData)
            assertEquals("Данных нет.", nutrition.dataLines)
            // Вес живёт через рабочий data-гейт.
            assertFalse(brief.sections.first { it.id == "weight" }.noData)
        }
    }
}
