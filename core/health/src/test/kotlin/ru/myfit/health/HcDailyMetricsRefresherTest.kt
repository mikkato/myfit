package ru.myfit.health

import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.myfit.data.SleepRepository
import ru.myfit.data.VitalsRepository

/**
 * HcDailyMetricsRefresher на фейке гейта + реальном SQLite (sleep_daily /
 * vitals_daily из MyFitSchemaV01, паттерн TestDb): сегодня+вчера, provenance
 * 'hc', деградация «битый провайдер = ничего не пишут» (§2.3).
 */
class HcDailyMetricsRefresherTest {

    private val utc: ZoneId = ZoneOffset.UTC
    private val now: Instant = Instant.parse("2026-12-13T12:00:00Z") // сутки 2026-12-13

    private inner class Fixture(val conn: java.sql.Connection = openSchemaV01Connection()) {
        val gw = FakeM45Gateway()
        val sleepRepo = SleepRepository(DataJdbcSqlGateway(conn))
        val vitalsRepo = VitalsRepository(DataJdbcSqlGateway(conn))
        val refresher = HcDailyMetricsRefresher(gw, sleepRepo, vitalsRepo, utc)
    }

    private fun grantAll(gw: FakeM45Gateway) {
        gw.granted = HealthConnectPermissions.readSleepPermissions +
            HealthConnectPermissions.readVitalsPermissions
    }

    @Test
    fun `sdk unavailable writes nothing`() = runTest {
        val f = Fixture()
        f.gw.available = false
        grantAll(f.gw)
        f.gw.rhrResult = 50L
        assertEquals(0, f.refresher.refreshHcDailyMetrics(now))
        assertTrue(f.vitalsRepo.range("2000-01-01", "2100-01-01").isEmpty())
    }

    @Test
    fun `status check exception degrades silently`() = runTest {
        val f = Fixture()
        f.gw.throwOnStatus = IOException("provider gone")
        assertEquals(0, f.refresher.refreshHcDailyMetrics(now))
    }

    @Test
    fun `no permissions writes nothing`() = runTest {
        val f = Fixture()
        f.gw.available = true
        assertEquals(0, f.refresher.refreshHcDailyMetrics(now))
        assertTrue(f.sleepRepo.range("2000-01-01", "2100-01-01").isEmpty())
        assertTrue(f.vitalsRepo.range("2000-01-01", "2100-01-01").isEmpty())
    }

    @Test
    fun `granted data writes today and yesterday with hc provenance`() = runTest {
        val f = Fixture()
        grantAll(f.gw)
        f.gw.sleepResult = listOf(
            HcSleepSession(
                start = Instant.parse("2026-12-12T22:00:00Z"),
                end = Instant.parse("2026-12-13T02:00:00Z"),
            ),
            HcSleepSession(
                start = Instant.parse("2026-12-13T22:30:00Z"),
                end = Instant.parse("2026-12-14T01:00:00Z"),
            ),
        )
        f.gw.rhrResult = 54L
        f.gw.hrvResult = 40.0
        val written = f.refresher.refreshHcDailyMetrics(now)
        // 2 сна (вчера+сегодня) + 2 витальных = 4 строки.
        assertEquals(4, written)

        val sleepDays = f.sleepRepo.range("2026-12-01", "2026-12-31")
        assertEquals(listOf("2026-12-12", "2026-12-13"), sleepDays.map { it.day })
        assertEquals("hc", sleepDays.first().source)
        assertEquals(240L, sleepDays.first().durationMin)
        assertNull(sleepDays.first().deepMin) // стадий фейк не дал

        val vitalsDays = f.vitalsRepo.range("2026-12-01", "2026-12-31")
        assertEquals(listOf("2026-12-12", "2026-12-13"), vitalsDays.map { it.day })
        assertEquals("hc", vitalsDays.first().source)
        assertEquals(54, vitalsDays.first().restingHr)
        assertEquals(40.0, vitalsDays.first().hrvMs!!, 1e-9)
        assertNull(vitalsDays.first().spo2Avg) // фейк молчит — колонка NULL, не ноль
    }

    @Test
    fun `repeat refresh upserts same rows`() = runTest {
        val f = Fixture()
        grantAll(f.gw)
        f.gw.rhrResult = 54L
        assertEquals(2, f.refresher.refreshHcDailyMetrics(now)) // только витальные
        f.gw.rhrResult = 52L
        assertEquals(2, f.refresher.refreshHcDailyMetrics(now))
        val rows = f.vitalsRepo.range("2026-12-01", "2026-12-31")
        assertEquals(2, rows.size) // не задвоено
        assertEquals(52, rows.last().restingHr)
    }

    @Test
    fun `sleep only data still writes sleep rows`() = runTest {
        val f = Fixture()
        grantAll(f.gw)
        f.gw.sleepResult = listOf(
            HcSleepSession(
                start = Instant.parse("2026-12-12T23:00:00Z"),
                end = Instant.parse("2026-12-13T03:00:00Z"),
            ),
        )
        // Сессия принадлежит суткам 12-го (до 04:00 13-го); окно 13-го её не
        // пересекает → строка одна, витальных нет.
        assertEquals(1, f.refresher.refreshHcDailyMetrics(now))
        assertNotNull(f.sleepRepo.forDay("2026-12-12"))
        assertNull(f.sleepRepo.forDay("2026-12-13"))
        assertTrue(f.vitalsRepo.range("2000-01-01", "2100-01-01").isEmpty())
    }

    @Test
    fun `metric read exception degrades to zero rows without crash`() = runTest {
        val f = Fixture()
        grantAll(f.gw)
        f.gw.throwOnSleep = IOException("RemoteException")
        f.gw.throwOnGrant = null
        // витальные живые — пишутся, сон деградирует в null.
        f.gw.vo2Result = 41.0
        assertEquals(2, f.refresher.refreshHcDailyMetrics(now))
        assertTrue(f.sleepRepo.range("2000-01-01", "2100-01-01").isEmpty())
        assertEquals(2, f.vitalsRepo.range("2026-12-01", "2026-12-31").size)
    }
}
