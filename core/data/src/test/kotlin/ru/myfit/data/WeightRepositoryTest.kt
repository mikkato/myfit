package ru.myfit.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.myfit.model.ActivityLevel
import ru.myfit.model.Profile
import ru.myfit.model.Sex
import java.sql.Connection
import java.sql.DriverManager
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * WeightRepository на реальном SQLite (sqlite-jdbc) поверх MyFitSchemaV01
 * (паттерн ProfileRepositoryTest): upsert ручной точки дня, последний замер,
 * диапазон created_at, удаление, цель из profiles, ключ суток 04:00.
 */
class WeightRepositoryTest {

    private class JdbcGateway(private val c: Connection) : SqlGateway {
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

    private class Fixture {
        val conn: Connection = run {
            Class.forName("org.sqlite.JDBC")
            val c = DriverManager.getConnection("jdbc:sqlite::memory:")
            c.autoCommit = true
            c.createStatement().use { s -> MyFitSchemaV01.statements.forEach { s.execute(it) } }
            c
        }
        val repo = WeightRepository(JdbcGateway(conn))
    }

    /** Мск-зона фикстур: ключ дня считается в явной зоне — тест не зависит от TZ CI. */
    private val msk = ZoneId.of("Europe/Moscow")

    private fun ms(y: Int, mo: Int, d: Int, h: Int, mi: Int = 0): Long =
        LocalDateTime.of(y, mo, d, h, mi).atZone(msk).toInstant().toEpochMilli()

    @Test
    fun `empty log has no latest entry`() {
        val f = Fixture()
        assertNull(f.repo.latest())
        assertTrue(f.repo.all().isEmpty())
    }

    @Test
    fun `insert stores manual entry with day key and returns id`() {
        val f = Fixture()
        val id = f.repo.insert(80.5, ms(2026, 12, 13, 9, 0), msk)
        assertTrue(id > 0)
        val e = f.repo.latest()!!
        assertEquals(80.5, e.weightKg, 1e-9)
        assertEquals("2026-12-13", e.day)
        assertEquals("manual", e.source)
        assertEquals(id, e.id)
    }

    @Test
    fun `day key rolls at 04_00 boundary`() {
        val f = Fixture()
        f.repo.insert(80.0, ms(2026, 12, 13, 3, 30), msk) // до 04:00 — вчерашние сутки
        f.repo.insert(80.2, ms(2026, 12, 13, 4, 0), msk) // порог — уже сегодня
        val days = f.repo.all().map { it.day }
        assertEquals(listOf("2026-12-12", "2026-12-13"), days)
    }

    @Test
    fun `repeat insert same day upserts manual point only`() {
        val f = Fixture()
        // Чужая точка того же дня (zip) не должна схлопываться ручной записью.
        f.repo.insert(79.0, ms(2026, 12, 10, 12), msk)
        f.repo.insert(79.5, ms(2026, 12, 10, 18), msk)
        val rows = f.repo.all().filter { it.day == "2026-12-10" }
        assertEquals(1, rows.size)
        assertEquals(79.5, rows.first().weightKg, 1e-9)
        f.repo.insert(79.4, ms(2026, 12, 10, 19), msk)
        assertEquals(1, f.repo.all().size)
        assertEquals(79.4, f.repo.latest()!!.weightKg, 1e-9)
    }

    @Test
    fun `latest orders by day then id`() {
        val f = Fixture()
        f.repo.insert(81.0, ms(2026, 12, 12, 8), msk)
        f.repo.insert(80.0, ms(2026, 12, 13, 8), msk)
        f.repo.insert(79.0, ms(2026, 12, 14, 8), msk)
        assertEquals(79.0, f.repo.latest()!!.weightKg, 1e-9)
    }

    @Test
    fun `range filters by created_at inclusive`() {
        val f = Fixture()
        f.repo.insert(80.0, ms(2026, 12, 1, 8), msk)
        f.repo.insert(79.5, ms(2026, 12, 5, 8), msk)
        f.repo.insert(79.0, ms(2026, 12, 10, 8), msk)
        val mid = f.repo.range(ms(2026, 12, 5, 0), ms(2026, 12, 5, 23, 59))
        assertEquals(1, mid.size)
        assertEquals(79.5, mid.first().weightKg, 1e-9)
        assertEquals(3, f.repo.range(ms(2026, 11, 1, 0), ms(2026, 12, 31, 23, 59)).size)
        assertTrue(f.repo.range(ms(2027, 1, 1, 0), ms(2027, 2, 1, 0)).isEmpty())
    }

    @Test
    fun `delete removes only target row`() {
        val f = Fixture()
        f.repo.insert(80.0, ms(2026, 12, 1, 8), msk)
        val second = f.repo.insert(79.5, ms(2026, 12, 2, 8), msk)
        f.repo.delete(second)
        assertEquals(1, f.repo.all().size)
        assertEquals(80.0, f.repo.latest()!!.weightKg, 1e-9)
        f.repo.delete(999_999L) // несуществующий id — без краша
        assertEquals(1, f.repo.all().size)
    }

    @Test
    fun `insert rejects out of dialog and schema ranges`() {
        val f = Fixture()
        for (bad in listOf(0.05, 0.09, 300.1, 500.0)) {
            runCatching { f.repo.insert(bad, ms(2026, 12, 13, 9), msk) }
                .onSuccess { error("диапазон не отклонил $bad") }
        }
        assertTrue(f.repo.all().isEmpty())
    }

    @Test
    fun `goal weight read from profiles singleton`() {
        val f = Fixture()
        assertNull(f.repo.goalWeightKg())
        f.conn.createStatement().use { s ->
            s.execute("UPDATE profiles SET goal_weight_kg=72.5 WHERE id=1")
        }
        // profiles пуст (анкеты нет) — UPDATE не задел строк, цель всё ещё null.
        assertNull(f.repo.goalWeightKg())
        ProfileRepository(JdbcGateway(f.conn)).save(
            Profile(
                sex = Sex.FEMALE,
                birthDate = "1992-03-01",
                heightCm = 168.0,
                activity = ActivityLevel.LIGHT,
                updatedAt = 1_735_000_000_000L,
            ),
        )
        assertNull(f.repo.goalWeightKg())
        f.conn.createStatement().use { s ->
            s.execute("UPDATE profiles SET goal_weight_kg=72.5 WHERE id=1")
        }
        assertEquals(72.5, f.repo.goalWeightKg()!!, 1e-9)
    }

    @Test
    fun `zip and hc rows visible to readers and untouched by manual upsert`() {
        val f = Fixture()
        f.conn.createStatement().use { s ->
            s.execute(
                "INSERT INTO weight_log (day, weight_kg, source, created_at) " +
                    "VALUES ('2026-12-10', 78.0, 'zip', 1)",
            )
        }
        f.repo.insert(79.0, ms(2026, 12, 10, 9), msk)
        val sameDay = f.repo.all().filter { it.day == "2026-12-10" }
        assertEquals(2, sameDay.size)
        assertNotNull(sameDay.firstOrNull { it.source == "zip" })
    }
}
