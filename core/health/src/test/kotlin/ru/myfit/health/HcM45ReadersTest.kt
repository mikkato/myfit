package ru.myfit.health

import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * Могучий фейк гейта M4.5: выдаваемые разрешения/значения по каждой метрике,
 * бросаемые исключения по каждой метрике, счётчики вызовов (доказательства
 * «нет разрешения → гейт не дёргался» и «исключение одной метрики не глушит
 * остальные»).
 */
internal open class FakeM45Gateway : HealthConnectGateway {
    var available = true
    var granted: Set<String> = emptySet()
    var throwOnGrant: Throwable? = null
    var throwOnStatus: Throwable? = null

    var sleepResult: List<HcSleepSession> = emptyList()
    var throwOnSleep: Throwable? = null
    var sleepCalls = 0

    var rhrResult: Long? = null
    var throwOnRhr: Throwable? = null
    var rhrCalls = 0

    var hrvResult: Double? = null
    var throwOnHrv: Throwable? = null
    var hrvCalls = 0

    var spo2Result: Double? = null
    var throwOnSpo2: Throwable? = null
    var spo2Calls = 0

    var bodyFatResult: Double? = null
    var throwOnBodyFat: Throwable? = null
    var bodyFatCalls = 0

    var vo2Result: Double? = null
    var throwOnVo2: Throwable? = null
    var vo2Calls = 0

    var heightResult: Double? = null
    var throwOnHeight: Throwable? = null
    var heightCalls = 0

    var lastWindow: Pair<Instant, Instant>? = null

    override fun sdkStatusAvailable(): Boolean {
        throwOnStatus?.let { throw it }
        return available
    }

    override suspend fun grantedPermissions(): Set<String> {
        throwOnGrant?.let { throw it }
        return granted
    }

    override suspend fun totalSteps(start: Instant, end: Instant): Long? = null

    override suspend fun insertWeight(kilograms: Double, time: Instant) = Unit

    override suspend fun sleepSessions(start: Instant, end: Instant): List<HcSleepSession> {
        lastWindow = start to end
        sleepCalls++
        throwOnSleep?.let { throw it }
        return sleepResult
    }

    override suspend fun restingHeartRate(start: Instant, end: Instant): Long? {
        rhrCalls++
        throwOnRhr?.let { throw it }
        return rhrResult
    }

    override suspend fun hrvAvgMillis(start: Instant, end: Instant): Double? {
        hrvCalls++
        throwOnHrv?.let { throw it }
        return hrvResult
    }

    override suspend fun spo2AvgPercent(start: Instant, end: Instant): Double? {
        spo2Calls++
        throwOnSpo2?.let { throw it }
        return spo2Result
    }

    override suspend fun latestBodyFatPercent(start: Instant, end: Instant): Double? {
        bodyFatCalls++
        throwOnBodyFat?.let { throw it }
        return bodyFatResult
    }

    override suspend fun latestVo2Max(start: Instant, end: Instant): Double? {
        vo2Calls++
        throwOnVo2?.let { throw it }
        return vo2Result
    }

    override suspend fun latestHeightCm(start: Instant, end: Instant): Double? {
        heightCalls++
        throwOnHeight?.let { throw it }
        return heightResult
    }
}

/** Точки для фикстур сна (UTC-зона тестов, сутки 2026-12-13 = [04:00,04:00)). */
private fun t(s: String): Instant = Instant.parse(s)

private fun session(
    start: String,
    end: String,
    stages: List<Pair<Pair<String, String>, HcSleepStage>> = emptyList(),
) = HcSleepSession(
    start = t(start),
    end = t(end),
    stages = stages.map { (range, stage) ->
        HcSleepStageSegment(t(range.first), t(range.second), stage)
    },
)

/**
 * HcSleepReader на фейке гейта (M4.5): агрегат сессий за окно 04:00, стадии с
 * пересечением окна, деградация null без разрешения/сессий/при исключениях.
 */
class HcSleepReaderTest {

    private val utc: ZoneId = ZoneOffset.UTC
    private val readSleep = "android.permission.health.READ_SLEEP"

    @Test
    fun `no permission degrades to null without querying`() = runTest {
        val gw = FakeM45Gateway().apply {
            granted = setOf("android.permission.health.READ_STEPS")
            sleepResult = listOf(session("2026-12-13T23:00:00Z", "2026-12-14T06:00:00Z"))
        }
        assertNull(HcSleepReader(gw, utc).dailySleep("2026-12-13"))
        assertEquals(0, gw.sleepCalls)
    }

    @Test
    fun `empty window gives null (no data, not a zero row)`() = runTest {
        val gw = FakeM45Gateway().apply { granted = setOf(readSleep) }
        assertNull(HcSleepReader(gw, utc).dailySleep("2026-12-13"))
        assertEquals(1, gw.sleepCalls)
    }

    @Test
    fun `session without stages aggregates duration and bed-wake times`() = runTest {
        val gw = FakeM45Gateway().apply {
            granted = setOf(readSleep)
            sleepResult = listOf(session("2026-12-13T23:10:00Z", "2026-12-14T06:40:00Z"))
        }
        val agg = HcSleepReader(gw, utc).dailySleep("2026-12-13")!!
        // Окно [13T04:00, 14T04:00): из сессии внутрь попадает 23:10→04:00 = 290 мин.
        assertEquals(290L, agg.durationMin)
        assertNull(agg.deepMin) // стадий провайдер не дал
        assertNull(agg.lightMin)
        assertNull(agg.remMin)
        assertNull(agg.awakeMin)
        assertEquals("23:10", agg.bedTime)
        assertEquals("06:40", agg.wakeTime)
    }

    @Test
    fun `stages clipped to day window and summed per type`() = runTest {
        val gw = FakeM45Gateway().apply {
            granted = setOf(readSleep)
            sleepResult = listOf(
                session(
                    "2026-12-13T22:00:00Z", "2026-12-14T07:00:00Z",
                    listOf(
                        ("2026-12-13T22:00:00Z" to "2026-12-13T22:20:00Z") to HcSleepStage.AWAKE,
                        ("2026-12-13T22:20:00Z" to "2026-12-14T01:20:00Z") to HcSleepStage.LIGHT,
                        ("2026-12-14T01:20:00Z" to "2026-12-14T02:20:00Z") to HcSleepStage.DEEP,
                        ("2026-12-14T02:20:00Z" to "2026-12-14T03:50:00Z") to HcSleepStage.REM,
                        // полностью после 04:00 — в сутки 13-го не входят вообще
                        ("2026-12-14T04:10:00Z" to "2026-12-14T04:30:00Z") to HcSleepStage.REM,
                    ),
                ),
            )
        }
        val agg = HcSleepReader(gw, utc).dailySleep("2026-12-13")!!
        // Окно до 04:00: awake 20, light 180, deep 60, rem 02:20→03:50 = 90.
        assertEquals(20L, agg.awakeMin)
        assertEquals(180L, agg.lightMin)
        assertEquals(60L, agg.deepMin)
        assertEquals(90L, agg.remMin)
        assertEquals(330L, agg.durationMin) // только сон: deep+light+rem
        assertEquals("22:00", agg.bedTime)
        assertEquals("07:00", agg.wakeTime)
    }

    @Test
    fun `HC exceptions degrade to null`() = runTest {
        for (ex in listOf(
            SecurityException("no permission"),
            IOException("RemoteException"),
            IllegalStateException("ResourceUnavailable"),
            RuntimeException("OperationCanceled"),
        )) {
            val gw = FakeM45Gateway().apply {
                granted = setOf(readSleep)
                throwOnSleep = ex
            }
            assertNull("expected null on $ex", HcSleepReader(gw, utc).dailySleep("2026-12-13"))
        }
    }

    @Test
    fun `permission check failure degrades to null`() = runTest {
        val gw = FakeM45Gateway().apply { throwOnGrant = IOException("RemoteException") }
        assertNull(HcSleepReader(gw, utc).dailySleep("2026-12-13"))
    }

    @Test
    fun `cancellation propagates`() {
        val gw = FakeM45Gateway().apply {
            granted = setOf(readSleep)
            throwOnSleep = CancellationException("scope dead")
        }
        assertThrows(CancellationException::class.java) {
            kotlinx.coroutines.runBlocking { HcSleepReader(gw, utc).dailySleep("2026-12-13") }
        }
    }

    @Test
    fun `queries exactly the 04-00 window`() = runTest {
        val gw = FakeM45Gateway().apply { granted = setOf(readSleep) }
        HcSleepReader(gw, utc).dailySleep("2026-12-13")
        assertEquals(
            t("2026-12-13T04:00:00Z") to t("2026-12-14T04:00:00Z"),
            gw.lastWindow,
        )
    }
}

/**
 * HcVitalsReader на фейке: пометриковые разрешения, независимость метрик при
 * исключениях, полки BPM, пустой агрегат → null.
 */
class HcVitalsReaderTest {

    private val utc: ZoneId = ZoneOffset.UTC
    private val all = HealthConnectPermissions.readVitalsPermissions
    private val now: Instant = t("2026-12-13T12:00:00Z")

    private fun fullGateway() = FakeM45Gateway().apply {
        granted = all
        rhrResult = 54L
        hrvResult = 42.5
        spo2Result = 97.0
        bodyFatResult = 21.5
        vo2Result = 44.0
        heightResult = 178.0
    }

    @Test
    fun `all permissions reads every metric`() = runTest {
        val gw = fullGateway()
        val v = HcVitalsReader(gw, utc).dailyVitals("2026-12-13", now)!!
        assertEquals(54, v.restingHr)
        assertEquals(42.5, v.hrvMs!!, 1e-9)
        assertEquals(97.0, v.spo2Avg!!, 1e-9)
        assertEquals(21.5, v.bodyFatPct!!, 1e-9)
        assertEquals(44.0, v.vo2Max!!, 1e-9)
        assertEquals(178.0, v.heightCm!!, 1e-9)
        assertEquals("2026-12-13", v.day)
    }

    @Test
    fun `no permissions gives null without any gateway read`() = runTest {
        val gw = FakeM45Gateway().apply { granted = setOf("android.permission.health.READ_STEPS") }
        assertNull(HcVitalsReader(gw, utc).dailyVitals("2026-12-13", now))
        assertEquals(0, gw.rhrCalls + gw.hrvCalls + gw.spo2Calls +
            gw.bodyFatCalls + gw.vo2Calls + gw.heightCalls)
    }

    @Test
    fun `partial permissions read only granted metrics`() = runTest {
        val gw = fullGateway().apply {
            granted = setOf(HcVitalsReader.PERM_RHR, HcVitalsReader.PERM_SPO2)
        }
        val v = HcVitalsReader(gw, utc).dailyVitals("2026-12-13", now)!!
        assertEquals(54, v.restingHr)
        assertEquals(97.0, v.spo2Avg!!, 1e-9)
        assertNull(v.hrvMs)
        assertNull(v.bodyFatPct)
        assertNull(v.vo2Max)
        assertNull(v.heightCm)
        assertEquals(0, gw.hrvCalls + gw.bodyFatCalls + gw.vo2Calls + gw.heightCalls)
    }

    @Test
    fun `one metric exception nulls only that metric`() = runTest {
        val gw = fullGateway().apply { throwOnHrv = IOException("provider hiccup") }
        val v = HcVitalsReader(gw, utc).dailyVitals("2026-12-13", now)!!
        assertNull(v.hrvMs)
        assertEquals(54, v.restingHr)
        assertEquals(97.0, v.spo2Avg!!, 1e-9)
    }

    @Test
    fun `all metrics absent gives null not empty row`() = runTest {
        val gw = FakeM45Gateway().apply { granted = all } // все results = null/пусто
        assertNull(HcVitalsReader(gw, utc).dailyVitals("2026-12-13", now))
    }

    @Test
    fun `permission grant failure degrades to null`() = runTest {
        val gw = FakeM45Gateway().apply { throwOnGrant = IllegalStateException("provider gone") }
        assertNull(HcVitalsReader(gw, utc).dailyVitals("2026-12-13", now))
    }

    @Test
    fun `absurd bpm is shelved to null`() = runTest {
        val gw = fullGateway().apply { rhrResult = 999L }
        assertNull(HcVitalsReader(gw, utc).dailyVitals("2026-12-13", now)!!.restingHr)
        gw.rhrResult = 0L
        assertNull(HcVitalsReader(gw, utc).dailyVitals("2026-12-13", now)!!.restingHr)
        gw.rhrResult = 54L
        assertEquals(54, HcVitalsReader(gw, utc).dailyVitals("2026-12-13", now)!!.restingHr)
    }

    @Test
    fun `height searched in lookback window ending now`() = runTest {
        val gw = fullGateway()
        HcVitalsReader(gw, utc).dailyVitals("2026-12-13", now)
        assertEquals(1, gw.heightCalls)
        // heightCalls не хранит окно — проверяем через отдельный захват:
        // окно height = [now-365d, now], не окно суток (регрессия на «04:00-окно для роста»).
        var seen: Pair<Instant, Instant>? = null
        val capturing = object : FakeM45Gateway() {
            init {
                granted = all
                heightResult = 178.0
            }
            override suspend fun latestHeightCm(start: Instant, end: Instant): Double? {
                seen = start to end
                return 178.0
            }
        }
        HcVitalsReader(capturing, utc).dailyVitals("2026-12-13", now)
        assertEquals(
            now.minusSeconds(HcVitalsReader.HEIGHT_LOOKBACK_SECONDS) to now,
            seen,
        )
    }

    @Test
    fun `cancellation propagates`() {
        val gw = fullGateway().apply { throwOnSpo2 = CancellationException("scope dead") }
        assertThrows(CancellationException::class.java) {
            kotlinx.coroutines.runBlocking {
                HcVitalsReader(gw, utc).dailyVitals("2026-12-13", now)
            }
        }
    }
}
