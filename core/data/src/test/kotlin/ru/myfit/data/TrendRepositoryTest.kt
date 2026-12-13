package ru.myfit.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.sql.Connection

/**
 * TrendRepository на реальном SQLite (sqlite-jdbc) поверх MyFitSchemaV01
 * (паттерн SleepVitalsRepositoryTest / WeightRepositoryTest): шаги —
 * отсутствие строки vs реальный 0; питание — soft-delete исключён, дыра !=
 * 0-день, суммы БЖУ по дням; нормы — частичные дни; границы диапазона
 * включительно, сортировка day ASC, пустой диапазон.
 *
 * DDL-гейт и инстанс схемы — общие с `JdbcGatewayForM45` /
 * `openSchemaV01ForM45` (тот же тестовый source-set).
 */
class TrendRepositoryTest {

    private class Fixture {
        val conn: Connection = openSchemaV01ForM45()
        val repo = TrendRepository(JdbcGatewayForM45(conn))

        /** Строка steps_daily (CHECK source IN ('hc','sensor','zip','manual')). */
        fun step(day: String, steps: Int, source: String = "hc") =
            connRun(
                "INSERT INTO steps_daily (day, source, steps, updated_at) VALUES (?, ?, ?, ?)",
                listOf(day, source, steps, 1L),
            )

        /** Запись дневника; deletedAtMs != null — soft-deleted. */
        fun entry(
            day: String,
            kcal: Double,
            protein: Double = 10.0,
            fat: Double = 5.0,
            carb: Double = 20.0,
            deletedAtMs: Long? = null,
        ) = connRun(
            """
            INSERT INTO food_entries (day, meal_type, product_ref, product_name, grams,
                                      kcal, protein_g, fat_g, carb_g, per_100g_snapshot,
                                      created_at, deleted_at)
            VALUES (?, 'lunch', 'p1', 'Продукт', 100, ?, ?, ?, ?, 0, 1, ?)
            """.trimIndent(),
            listOf(day, kcal, protein, fat, carb, deletedAtMs),
        )

        fun norm(day: String, targetKcal: Double) =
            connRun(
                "INSERT INTO norms_daily (day, bmr, kfa, target_kcal) VALUES (?, 1500, 1.5, ?)",
                listOf(day, targetKcal),
            )

        private fun connRun(sql: String, args: List<Any?>) =
            conn.prepareStatement(sql).use { ps ->
                args.forEachIndexed { i, v -> ps.setObject(i + 1, v) }
                ps.executeUpdate()
            }
    }

    // ── Шаги ──────────────────────────────────────────────────────────────────

    @Test
    fun `steps empty range returns nothing`() {
        val f = Fixture()
        assertTrue(f.repo.stepsRange("2026-01-01", "2026-12-31").isEmpty())
    }

    @Test
    fun `steps missing row is hole while zero row is real zero`() {
        val f = Fixture()
        f.step("2026-12-01", 0)          // реальный ноль
        f.step("2026-12-03", 7_940)      // 2026-12-02 — дыра (строки нет)
        val rows = f.repo.stepsRange("2026-12-01", "2026-12-03")
        assertEquals(listOf("2026-12-01", "2026-12-03"), rows.map { it.day })
        assertEquals(0, rows.first().steps)
        assertEquals(7_940, rows.last().steps)
        assertEquals("hc", rows.last().source)
    }

    @Test
    fun `steps range bounds inclusive and sorted ascending`() {
        val f = Fixture()
        f.step("2026-12-10", 500, source = "sensor")
        f.step("2026-12-05", 600, source = "zip")
        f.step("2026-12-01", 700, source = "manual")
        f.step("2026-11-30", 800)        // до окна
        f.step("2026-12-11", 900)        // после окна
        val rows = f.repo.stepsRange("2026-12-01", "2026-12-10")
        assertEquals(listOf("2026-12-01", "2026-12-05", "2026-12-10"), rows.map { it.day })
        assertEquals(listOf("manual", "zip", "sensor"), rows.map { it.source })
        assertEquals(1, f.repo.stepsRange("2026-12-05", "2026-12-05").size)
    }

    // ── Питание ───────────────────────────────────────────────────────────────

    @Test
    fun `nutrition sums per day and skips diary-less days`() {
        val f = Fixture()
        f.entry("2026-12-01", kcal = 800.0, protein = 30.0, fat = 20.0, carb = 60.0)
        f.entry("2026-12-01", kcal = 500.0, protein = 15.0, fat = 10.0, carb = 40.0)
        f.entry("2026-12-03", kcal = 1_200.0)   // 2026-12-02 — дыра, не ноль
        val rows = f.repo.nutritionRange("2026-12-01", "2026-12-03")
        assertEquals(listOf("2026-12-01", "2026-12-03"), rows.map { it.day })
        val d1 = rows.first()
        assertEquals(1_300.0, d1.kcal, 1e-9)
        assertEquals(45.0, d1.proteinG, 1e-9)
        assertEquals(30.0, d1.fatG, 1e-9)
        assertEquals(100.0, d1.carbG, 1e-9)
    }

    @Test
    fun `nutrition excludes soft-deleted entries`() {
        val f = Fixture()
        f.entry("2026-12-01", kcal = 800.0)
        f.entry("2026-12-02", kcal = 900.0, deletedAtMs = 1_700_000_000_000L)
        f.entry("2026-12-03", kcal = 400.0)
        f.entry("2026-12-03", kcal = 500.0, deletedAtMs = 1L)  // удалённая не входит
        val rows = f.repo.nutritionRange("2026-12-01", "2026-12-03")
        assertEquals(listOf("2026-12-01", "2026-12-03"), rows.map { it.day })
        // 2026-12-03: живая запись 400; удалённая 500 не входит (не 900 —
        // «мягко»-удалённая запись 900 относится к 2026-12-02 и исключена).
        assertEquals(400.0, rows.last().kcal, 1e-9)
    }

    @Test
    fun `nutrition day with only deleted rows is hole not zero`() {
        val f = Fixture()
        f.entry("2026-12-01", kcal = 300.0, deletedAtMs = 5L)
        assertTrue(f.repo.nutritionRange("2026-12-01", "2026-12-01").isEmpty())
    }

    @Test
    fun `nutrition zero-kcal day is real zero row`() {
        val f = Fixture()
        f.entry("2026-12-01", kcal = 0.0, protein = 0.0, fat = 0.0, carb = 0.0)
        val rows = f.repo.nutritionRange("2026-12-01", "2026-12-01")
        assertEquals(1, rows.size)
        assertEquals(0.0, rows.first().kcal, 1e-9)
    }

    @Test
    fun `nutrition range bounds inclusive`() {
        val f = Fixture()
        f.entry("2026-12-04", kcal = 100.0)
        f.entry("2026-12-09", kcal = 200.0)
        assertEquals(1, f.repo.nutritionRange("2026-12-04", "2026-12-04").size)
        assertEquals(2, f.repo.nutritionRange("2026-12-04", "2026-12-09").size)
        assertTrue(f.repo.nutritionRange("2026-12-10", "2027-01-01").isEmpty())
    }

    // ── Нормы ─────────────────────────────────────────────────────────────────

    @Test
    fun `norms returns only days with target`() {
        val f = Fixture()
        f.norm("2026-12-01", 2_100.0)
        f.norm("2026-12-03", 1_950.0)   // 2026-12-02 — нормы нет (разрежена)
        f.norm("2026-11-30", 2_000.0)   // до окна
        val norms = f.repo.normTargetsRange("2026-12-01", "2026-12-03")
        assertEquals(setOf("2026-12-01", "2026-12-03"), norms.keys)
        assertEquals(2_100.0, norms.getValue("2026-12-01"), 1e-9)
        assertEquals(1_950.0, norms.getValue("2026-12-03"), 1e-9)
    }

    @Test
    fun `norms empty range returns empty map`() {
        val f = Fixture()
        f.norm("2026-12-01", 2_100.0)
        assertTrue(f.repo.normTargetsRange("2026-12-02", "2026-12-31").isEmpty())
    }
}
