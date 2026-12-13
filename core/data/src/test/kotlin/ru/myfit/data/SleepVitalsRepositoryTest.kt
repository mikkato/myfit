package ru.myfit.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.sql.Connection
import java.sql.DriverManager

/** JDBC-гейт для host-тестов M4.5 (паттерн WeightRepositoryTest.JdbcGateway). */
internal class JdbcGatewayForM45(private val c: Connection) : SqlGateway {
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

internal fun openSchemaV01ForM45(): Connection {
    Class.forName("org.sqlite.JDBC")
    val c = DriverManager.getConnection("jdbc:sqlite::memory:")
    c.autoCommit = true
    c.createStatement().use { s -> MyFitSchemaV01.statements.forEach { s.execute(it) } }
    return c
}

/**
 * SleepRepository на реальном SQLite поверх MyFitSchemaV01 (паттерн
 * WeightRepositoryTest): upsert по day PK, замена при повторном рефреше,
 * диапазон дней, NULL-стадии различимы от 0, provenance 'hc'.
 */
class SleepRepositoryTest {

    private class Fixture {
        val conn: Connection = openSchemaV01ForM45()
        val repo = SleepRepository(JdbcGatewayForM45(conn))
    }

    private fun day(
        d: String,
        dur: Long = 420,
        deep: Long? = 90,
        light: Long? = 250,
        rem: Long? = 80,
        awake: Long? = 12,
        bed: String? = "23:10",
        wake: String? = "07:05",
        src: String = "hc",
    ) = SleepDay(d, dur, deep, light, rem, awake, bed, wake, src)

    @Test
    fun `empty table has no rows`() {
        val f = Fixture()
        assertNull(f.repo.forDay("2026-12-13"))
        assertNull(f.repo.latest())
        assertTrue(f.repo.range("2026-01-01", "2026-12-31").isEmpty())
    }

    @Test
    fun `upsert writes full row and reads it back`() {
        val f = Fixture()
        f.repo.upsert(day("2026-12-13"))
        val e = f.repo.forDay("2026-12-13")!!
        assertEquals(420L, e.durationMin)
        assertEquals(90L, e.deepMin!!)
        assertEquals(250L, e.lightMin!!)
        assertEquals(80L, e.remMin!!)
        assertEquals(12L, e.awakeMin!!)
        assertEquals("23:10", e.bedTime)
        assertEquals("07:05", e.wakeTime)
        assertEquals("hc", e.source)
    }

    @Test
    fun `repeat upsert same day replaces values not duplicates`() {
        val f = Fixture()
        f.repo.upsert(day("2026-12-13", dur = 400))
        f.repo.upsert(day("2026-12-13", dur = 430, deep = null, light = null, rem = null, awake = null))
        val rows = f.repo.range("2026-12-01", "2026-12-31")
        assertEquals(1, rows.size)
        assertEquals(430L, rows.first().durationMin)
        assertNull(rows.first().deepMin)
    }

    @Test
    fun `null stages differ from zero stages`() {
        val f = Fixture()
        f.repo.upsert(day("2026-12-12", deep = null, light = null, rem = null, awake = null))
        f.repo.upsert(day("2026-12-13", deep = 0, light = 0, rem = 0, awake = 0))
        val noStages = f.repo.forDay("2026-12-12")!!
        assertNull(noStages.deepMin)
        val zeroStages = f.repo.forDay("2026-12-13")!!
        assertEquals(0L, zeroStages.deepMin!!)
    }

    @Test
    fun `range filters by day bounds inclusive`() {
        val f = Fixture()
        f.repo.upsert(day("2026-12-01"))
        f.repo.upsert(day("2026-12-05"))
        f.repo.upsert(day("2026-12-10"))
        assertEquals(1, f.repo.range("2026-12-05", "2026-12-05").size)
        assertEquals(listOf("2026-12-01", "2026-12-05", "2026-12-10"),
            f.repo.range("2026-12-01", "2026-12-10").map { it.day })
        assertTrue(f.repo.range("2026-12-11", "2027-01-01").isEmpty())
    }

    @Test
    fun `latest returns max day`() {
        val f = Fixture()
        f.repo.upsert(day("2026-12-10"))
        f.repo.upsert(day("2026-12-12"))
        f.repo.upsert(day("2026-12-11"))
        assertEquals("2026-12-12", f.repo.latest()!!.day)
    }

    @Test
    fun `schema check rejects negative duration`() {
        val f = Fixture()
        runCatching {
            f.conn.createStatement().use { s ->
                s.execute("INSERT INTO sleep_daily (day, duration_min, source) VALUES ('2026-12-13',-1,'hc')")
            }
        }.onSuccess { error("CHECK duration_min>=0 не сработал") }
    }
}

/**
 * VitalsRepository на реальном SQLite (паттерн WeightRepositoryTest): upsert
 * по day PK, частичные метрики (NULL = недоступна), диапазон, provenance.
 */
class VitalsRepositoryTest {

    private class Fixture {
        val conn: Connection = openSchemaV01ForM45()
        val repo = VitalsRepository(JdbcGatewayForM45(conn))
    }

    @Test
    fun `empty table has no rows`() {
        val f = Fixture()
        assertNull(f.repo.forDay("2026-12-13"))
        assertNull(f.repo.latest())
    }

    @Test
    fun `upsert full row reads back with types`() {
        val f = Fixture()
        f.repo.upsert(VitalsDay("2026-12-13", 54, 42.5, 97.0, 21.5, 44.0, 178.0, "hc"))
        val e = f.repo.forDay("2026-12-13")!!
        assertEquals(54, e.restingHr)
        assertEquals(42.5, e.hrvMs!!, 1e-9)
        assertEquals(97.0, e.spo2Avg!!, 1e-9)
        assertEquals(21.5, e.bodyFatPct!!, 1e-9)
        assertEquals(44.0, e.vo2Max!!, 1e-9)
        assertEquals(178.0, e.heightCm!!, 1e-9)
        assertEquals("hc", e.source)
    }

    @Test
    fun `partial metrics keep nulls distinct`() {
        val f = Fixture()
        f.repo.upsert(VitalsDay("2026-12-13", restingHr = 54, hrvMs = null, spo2Avg = null,
            bodyFatPct = null, vo2Max = null, heightCm = null, source = "hc"))
        val e = f.repo.forDay("2026-12-13")!!
        assertEquals(54, e.restingHr)
        assertNull(e.hrvMs)
        assertNull(e.spo2Avg)
        assertNull(e.bodyFatPct)
        assertNull(e.vo2Max)
        assertNull(e.heightCm)
    }

    @Test
    fun `repeat upsert merges by replacing whole row`() {
        val f = Fixture()
        f.repo.upsert(VitalsDay("2026-12-13", 54, null, null, null, null, null, "hc"))
        f.repo.upsert(VitalsDay("2026-12-13", 52, 40.0, 96.5, null, null, null, "hc"))
        val rows = f.repo.range("2026-12-01", "2026-12-31")
        assertEquals(1, rows.size)
        assertEquals(52, rows.first().restingHr)
        assertEquals(40.0, rows.first().hrvMs!!, 1e-9)
    }

    @Test
    fun `range and latest over days`() {
        val f = Fixture()
        f.repo.upsert(VitalsDay("2026-12-01", 60, null, null, null, null, null, "hc"))
        f.repo.upsert(VitalsDay("2026-12-05", 58, null, null, null, null, null, "hc"))
        f.repo.upsert(VitalsDay("2026-12-09", 55, null, null, null, null, null, "hc"))
        assertEquals(2, f.repo.range("2026-12-04", "2026-12-09").size)
        assertEquals("2026-12-09", f.repo.latest()!!.day)
        assertNotNull(f.repo.forDay("2026-12-05"))
    }
}
