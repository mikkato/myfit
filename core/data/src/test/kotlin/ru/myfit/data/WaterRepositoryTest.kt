package ru.myfit.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.sql.Connection
import java.sql.DriverManager

/**
 * WaterRepository на реальном SQLite (sqlite-jdbc) поверх ОДНОГО И ТОГО ЖЕ
 * MyFitSchemaV01, что исполняет MyFitDb.onCreate (паттерн ProfileRepositoryTest):
 * чтение пустого дня, накопление addMl, точный setMl, коэрция отрицательного
 * итога в ноль, изоляция дней.
 */
class WaterRepositoryTest {

    /** JDBC-адаптер локального SqlGateway (паттерн ProfileRepositoryTest). */
    private class JdbcGateway(private val c: Connection) : SqlGateway {
        override fun exec(sql: String, args: List<Any?>) {
            c.prepareStatement(sql).use { ps ->
                args.forEachIndexed { i, v -> ps.setObject(i + 1, v) }
                ps.executeUpdate()
            }
        }

        override fun query(sql: String, args: List<Any?>): List<List<Any?>> {
            return c.prepareStatement(sql).use { ps ->
                args.forEachIndexed { i, v -> ps.setObject(i + 1, v) }
                val rs = ps.executeQuery()
                val n = rs.metaData.columnCount
                val rows = ArrayList<List<Any?>>()
                while (rs.next()) {
                    val row = ArrayList<Any?>(n)
                    for (i in 1..n) row.add(rs.getObject(i))
                    rows.add(row)
                }
                rows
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
        val repo = WaterRepository(JdbcGateway(conn))
    }

    @Test
    fun `empty day reads zero ml`() {
        val f = Fixture()
        assertEquals(0, f.repo.mlFor("2026-12-13"))
    }

    @Test
    fun `addMl accumulates via upsert into single row`() {
        val f = Fixture()
        f.repo.addMl("2026-12-13", 250, nowMs = 1L)
        f.repo.addMl("2026-12-13", 250, nowMs = 2L)
        f.repo.addMl("2026-12-13", 1000, nowMs = 3L)
        assertEquals(1500, f.repo.mlFor("2026-12-13"))
    }

    @Test
    fun `addMl clamps negative total to zero`() {
        val f = Fixture()
        f.repo.addMl("2026-12-13", 200, nowMs = 1L)
        f.repo.addMl("2026-12-13", -500, nowMs = 2L)
        assertEquals(0, f.repo.mlFor("2026-12-13"))
    }

    @Test
    fun `setMl sets exact value and clamps negatives`() {
        val f = Fixture()
        f.repo.setMl("2026-12-13", 900, nowMs = 1L)
        assertEquals(900, f.repo.mlFor("2026-12-13"))
        f.repo.setMl("2026-12-13", -10, nowMs = 2L)
        assertEquals(0, f.repo.mlFor("2026-12-13"))
    }

    @Test
    fun `days are isolated`() {
        val f = Fixture()
        f.repo.addMl("2026-12-13", 250, nowMs = 1L)
        f.repo.addMl("2026-12-14", 500, nowMs = 2L)
        assertEquals(250, f.repo.mlFor("2026-12-13"))
        assertEquals(500, f.repo.mlFor("2026-12-14"))
    }
}
