package ru.myfit.nutrition

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.sql.Connection
import java.sql.DriverManager
import ru.myfit.data.MyFitSchemaV01
import ru.myfit.model.FoodEntry
import ru.myfit.model.MealType

/** JDBC-адаптер SqlGateway — host-тесты DiaryRepository на реальном SQLite (паттерн донора). */
class JdbcSqlGateway(private val c: Connection) : SqlGateway {

    override fun exec(sql: String, args: List<Any?>) {
        c.prepareStatement(sql).use { ps ->
            args.forEachIndexed { i, v -> ps.setObject(i + 1, v) }
            ps.executeUpdate()
        }
    }

    override fun query(sql: String, args: List<Any?>): List<List<Any?>> =
        c.prepareStatement(sql).use { ps ->
            args.forEachIndexed { i, v -> ps.setObject(i + 1, v) }
            ps.executeQuery().let { rs ->
                val n = rs.metaData.columnCount
                buildList {
                    while (rs.next()) add(List(n) { i -> rs.getObject(i + 1) })
                }
            }
        }
}

/** In-memory SQLite c полным MyFitSchemaV01 (DDL — один и тот же, что в MyFitDb.onCreate). */
fun openSchemaV01Connection(): Connection {
    Class.forName("org.sqlite.JDBC")
    val c = DriverManager.getConnection("jdbc:sqlite::memory:")
    c.autoCommit = true
    c.createStatement().use { s -> MyFitSchemaV01.statements.forEach { s.execute(it) } }
    return c
}

class DiaryRepoTest {

    private class Fixture {
        val conn: Connection = openSchemaV01Connection()
        val gateway = JdbcSqlGateway(conn)
        val repo = DiaryRepository(gateway)
    }

    private fun entry(
        day: String = "2026-12-13",
        meal: MealType = MealType.BREAKFAST,
        kcal: Double = 250.0,
        grams: Double = 200.0,
        name: String = "Творог 5%",
    ) = FoodEntry(
        day = day,
        mealType = meal,
        productRef = "usr:1",
        productName = name,
        grams = grams,
        kcal = kcal,
        proteinG = 33.0,
        fatG = 10.0,
        carbG = 6.0,
        createdAt = System.currentTimeMillis(),
    )

    @Test
    fun `insert then aggregate day`() {
        val f = Fixture()
        val id = f.repo.add(entry())
        assertTrue("ожидали rowid > 0", id > 0)
        f.repo.add(entry(kcal = 500.0, grams = 400.0, name = "Гречка"))
        val totals = f.repo.dayTotals("2026-12-13")
        assertEquals(750.0, totals.kcal, 1e-9)
        assertEquals(66.0, totals.proteinG, 1e-9)
        assertEquals(20.0, totals.fatG, 1e-9)
        assertEquals(12.0, totals.carbG, 1e-9)
        assertEquals(2, f.repo.entriesForDay("2026-12-13").size)
        // Чужой день пуст.
        assertEquals(DayTotals.Zero, f.repo.dayTotals("2026-12-14"))
    }

    @Test
    fun `soft delete excluded from aggregate but row physically kept`() {
        val f = Fixture()
        val keep = f.repo.add(entry(kcal = 100.0))
        val gone = f.repo.add(entry(kcal = 900.0, name = "Торт"))
        f.repo.softDelete(gone, nowMs = 123)

        val totals = f.repo.dayTotals("2026-12-13")
        assertEquals(100.0, totals.kcal, 1e-9)
        val left = f.repo.entriesForDay("2026-12-13")
        assertEquals(listOf(keep), left.map { it.id })

        // Строка не удалена физически — soft delete (ТЗ §4.5 deleted_at).
        val physical = f.gateway.query("SELECT COUNT(*) FROM food_entries").first().first()
        assertEquals(2, (physical as Number).toInt())
        val deletedMark = f.gateway
            .query("SELECT deleted_at FROM food_entries WHERE id=?", listOf(gone))
            .first().first()
        assertEquals(123L, (deletedMark as Number).toLong())

        // Идемпотентность повторного soft delete.
        f.repo.softDelete(gone, nowMs = 456)
        val still = f.gateway
            .query("SELECT deleted_at FROM food_entries WHERE id=?", listOf(gone))
            .first().first()
        assertEquals(123L, (still as Number).toLong())
    }

    @Test
    fun `update rewrites snapshot fields`() {
        val f = Fixture()
        val id = f.repo.add(entry(kcal = 100.0))
        val original = f.repo.entriesForDay("2026-12-13").single()
        f.repo.update(original.copy(id = id, kcal = 150.0, grams = 300.0))
        val updated = f.repo.entriesForDay("2026-12-13").single()
        assertEquals(150.0, updated.kcal, 1e-9)
        assertEquals(300.0, updated.grams, 1e-9)
        assertEquals(150.0, f.repo.dayTotals("2026-12-13").kcal, 1e-9)
    }

    @Test
    fun `meal totals grouped`() {
        val f = Fixture()
        f.repo.add(entry(kcal = 300.0))
        f.repo.add(entry(kcal = 200.0, meal = MealType.LUNCH))
        val meals = f.repo.mealTotals("2026-12-13")
        assertEquals(300.0, meals.getValue(MealType.BREAKFAST).kcal, 1e-9)
        assertEquals(200.0, meals.getValue(MealType.LUNCH).kcal, 1e-9)
        assertTrue(MealType.DINNER !in meals)
    }

    @Test
    fun `meal totals by type sums kcal, empty type absent, soft-deleted excluded`() {
        val f = Fixture()
        f.repo.add(entry(kcal = 300.0))                       // завтрак
        f.repo.add(entry(kcal = 120.0, name = "Кофе"))        // завтрак — второй
        val lunch = f.repo.add(entry(kcal = 200.0, meal = MealType.LUNCH))
        f.repo.add(entry(kcal = 500.0, meal = MealType.DINNER, name = "Торт"))
        f.repo.softDelete(lunch, nowMs = 1L)                  // обед удалён мягко
        f.repo.add(entry(day = "2026-12-12", kcal = 999.0))   // чужой день

        val byType = f.repo.mealTotalsByType("2026-12-13")
        assertEquals(420.0, byType.getValue(MealType.BREAKFAST), 1e-9)
        assertEquals(500.0, byType.getValue(MealType.DINNER), 1e-9)
        // Мягко удалённый тип: строки SUM нет -> типа нет в карте (не 0.0).
        assertTrue("удалённый приём отсутствует", MealType.LUNCH !in byType)
        assertTrue("пустой тип отсутствует", MealType.SNACK !in byType)
        assertEquals(setOf(MealType.BREAKFAST, MealType.DINNER), byType.keys)
        // Пустой день — пустая карта.
        assertEquals(emptyMap<MealType, Double>(), f.repo.mealTotalsByType("2026-12-31"))
    }

    @Test
    fun `grams must be positive`() {
        val f = Fixture()
        runCatching { f.repo.add(entry(grams = 0.0)) }
            .onSuccess { error("require(grams > 0) не сработал") }
    }
}
