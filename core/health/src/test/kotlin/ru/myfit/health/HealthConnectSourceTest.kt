package ru.myfit.health

import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Фейк HC-гейта: окно агрегации, выдаваемые permissions, бросаемые исключения. */
private class FakeHcGateway : HealthConnectGateway {
    var available = true
    var granted: Set<String> = emptySet()
    var stepsResult: Long? = null
    var throwOnSteps: Throwable? = null
    var throwOnGrant: Throwable? = null
    var throwOnInsert: Throwable? = null
    var insertCalls = mutableListOf<Pair<Double, Instant>>()
    var lastWindow: Pair<Instant, Instant>? = null

    override fun sdkStatusAvailable(): Boolean = available

    override suspend fun grantedPermissions(): Set<String> {
        throwOnGrant?.let { throw it }
        return granted
    }

    override suspend fun totalSteps(start: Instant, end: Instant): Long? {
        lastWindow = start to end
        throwOnSteps?.let { throw it }
        return stepsResult
    }

    override suspend fun insertWeight(kilograms: Double, time: Instant) {
        throwOnInsert?.let { throw it }
        insertCalls += kilograms to time
    }
}

/**
 * Чистая логика Tier hc (ТЗ §6.1/§2.3) на фейке [HealthConnectGateway]
 * без Robolectric: окна 04:00 по [DayKeys], гейт разрешений, деградация null,
 * маппинг LONG→Int, валидация веса 30–400 кг.
 */
class HealthConnectSourceTest {

    private val utc: ZoneId = ZoneOffset.UTC
    private val readSteps = "android.permission.health.READ_STEPS"
    private val writeWeight = "android.permission.health.WRITE_WEIGHT"

    @Test
    fun `day window is 04-00 to next day 04-00 in given zone`() {
        val (start, end) = HealthConnectSource.dayWindow("2026-12-13", utc)
        assertEquals(Instant.parse("2026-12-13T04:00:00Z"), start)
        assertEquals(Instant.parse("2026-12-14T04:00:00Z"), end)
    }

    @Test
    fun `day window in offset zone converts to absolute instants`() {
        val moscow = ZoneId.of("Europe/Moscow") // UTC+3, без DST с 2014
        val (start, end) = HealthConnectSource.dayWindow("2026-12-13", moscow)
        assertEquals(Instant.parse("2026-12-13T01:00:00Z"), start)
        assertEquals(Instant.parse("2026-12-14T01:00:00Z"), end)
    }

    @Test
    fun `dailySteps queries exactly the 04-00 window`() = runTest {
        val gw = FakeHcGateway().apply {
            granted = setOf(readSteps)
            stepsResult = 8123L
        }
        val source = HealthConnectSource(gw, zone = utc)
        assertEquals(8123, source.dailySteps("2026-12-13"))
        assertEquals(
            Instant.parse("2026-12-13T04:00:00Z") to Instant.parse("2026-12-14T04:00:00Z"),
            gw.lastWindow,
        )
    }

    @Test
    fun `missing READ_STEPS permission degrades to null without querying`() = runTest {
        val gw = FakeHcGateway().apply { granted = setOf(writeWeight) }
        val source = HealthConnectSource(gw, zone = utc)
        assertNull(source.dailySteps("2026-12-13"))
        assertNull(gw.lastWindow)
    }

    @Test
    fun `absent metric maps to null`() = runTest {
        val gw = FakeHcGateway().apply { granted = setOf(readSteps); stepsResult = null }
        assertNull(HealthConnectSource(gw, zone = utc).dailySteps("2026-12-13"))
    }

    @Test
    fun `HC exceptions degrade to null`() = runTest {
        for (t in listOf(
            SecurityException("no permission"),
            IOException("RemoteException"),
            IllegalStateException("ResourceUnavailable"),
            RuntimeException("OperationCanceled"),
        )) {
            val gw = FakeHcGateway().apply {
                granted = setOf(readSteps)
                throwOnSteps = t
            }
            assertNull("expected null on $t", HealthConnectSource(gw, zone = utc).dailySteps("2026-12-13"))
        }
    }

    @Test
    fun `permission check failure degrades to null`() = runTest {
        val gw = FakeHcGateway().apply { throwOnGrant = IOException("RemoteException") }
        assertNull(HealthConnectSource(gw, zone = utc).dailySteps("2026-12-13"))
    }

    @Test
    fun `cancellation propagates, not swallowed`() {
        val gw = FakeHcGateway().apply {
            granted = setOf(readSteps)
            throwOnSteps = CancellationException("scope dead")
        }
        assertThrows(CancellationException::class.java) {
            kotlinx.coroutines.runBlocking {
                HealthConnectSource(gw, zone = utc).dailySteps("2026-12-13")
            }
        }
    }

    @Test
    fun `availability mirrors gateway sdk status and swallows its errors`() {
        val gw = FakeHcGateway()
        val source = HealthConnectSource(gw, zone = utc)
        gw.available = true
        assertTrue(source.isAvailable())
        gw.available = false
        assertFalse(source.isAvailable())
    }

    @Test
    fun `availability false when gateway throws`() {
        val gw = object : HealthConnectGateway {
            override fun sdkStatusAvailable() = throw IllegalStateException("provider gone")
            override suspend fun grantedPermissions(): Set<String> = emptySet()
            override suspend fun totalSteps(start: Instant, end: Instant): Long? = null
            override suspend fun insertWeight(kilograms: Double, time: Instant) = Unit
        }
        assertFalse(HealthConnectSource(gw, zone = utc).isAvailable())
    }

    @Test
    fun `step count clamps to Int range`() {
        assertEquals(0, HealthConnectSource.clampToInt(-5L))
        assertEquals(10_000, HealthConnectSource.clampToInt(10_000L))
        assertEquals(Int.MAX_VALUE, HealthConnectSource.clampToInt(Long.MAX_VALUE))
    }
}

/** Гейт permissions-обёртки (чистая часть) и полного набора M4+M4.5. */
class HealthConnectPermissionsTest {

    private val readSteps = "android.permission.health.READ_STEPS"
    private val writeWeight = "android.permission.health.WRITE_WEIGHT"
    private val readSleep = "android.permission.health.READ_SLEEP"
    private val readRhr = "android.permission.health.READ_RESTING_HEART_RATE"
    private val readHrv = "android.permission.health.READ_HEART_RATE_VARIABILITY"
    private val readSpo2 = "android.permission.health.READ_OXYGEN_SATURATION"
    private val readBodyFat = "android.permission.health.READ_BODY_FAT"
    private val readVo2 = "android.permission.health.READ_VO2_MAX"
    private val readHeight = "android.permission.health.READ_HEIGHT"

    @Test
    fun `permission set covers M4 core plus M4_5 reads`() {
        // M4-ядро не поехало: шаги+вес всё ещё внутри (requestContract принимает
        // произвольный Set<String> — расширение набора контракт переживает).
        val core = setOf(readSteps, writeWeight)
        assertTrue(HealthConnectPermissions.permissions.containsAll(core))
        // M4.5 (DATA-SOURCES §4.2): имена констант сверены с HealthPermission 1.1.0.
        val m45 = setOf(readSleep, readRhr, readHrv, readSpo2, readBodyFat, readVo2, readHeight)
        assertTrue(HealthConnectPermissions.permissions.containsAll(m45))
        assertEquals(core + m45, HealthConnectPermissions.permissions)
        assertEquals(setOf(readSteps), HealthConnectPermissions.readStepsPermissions)
        assertEquals(setOf(readSleep), HealthConnectPermissions.readSleepPermissions)
        assertEquals(m45 - readSleep, HealthConnectPermissions.readVitalsPermissions)
    }

    @Test
    fun `hasPermissions requires all, hasReadSteps only read`() = runTest {
        val gw = FakeHcGateway().apply { granted = setOf(readSteps) }
        assertTrue(HealthConnectPermissions.hasReadSteps(gw))
        assertFalse(HealthConnectPermissions.hasPermissions(gw))
        gw.granted = HealthConnectPermissions.permissions
        assertTrue(HealthConnectPermissions.hasPermissions(gw))
        gw.granted = emptySet()
        assertFalse(HealthConnectPermissions.hasReadSteps(gw))
    }

    @Test
    fun `sleep and vitals gates open independently`() = runTest {
        val gw = FakeHcGateway().apply { granted = setOf(readSleep) }
        assertTrue(HealthConnectPermissions.hasReadSleep(gw))
        assertFalse(HealthConnectPermissions.hasReadVitals(gw))
        gw.granted = setOf(readRhr, readSpo2)
        assertFalse(HealthConnectPermissions.hasReadVitals(gw))
        assertEquals(setOf(readRhr, readSpo2), HealthConnectPermissions.grantedVitalsPermissions(gw))
        gw.granted = HealthConnectPermissions.readVitalsPermissions
        assertTrue(HealthConnectPermissions.hasReadVitals(gw))
    }
}

/** Валидация веса 30–400 кг и деградация записи (ТЗ §6.1/§2.3). */
class WeightToHealthConnectWriterTest {

    private val readSteps = "android.permission.health.READ_STEPS"
    private val writeWeight = "android.permission.health.WRITE_WEIGHT"
    private val now: Instant = Instant.parse("2026-12-13T10:00:00Z")

    @Test
    fun `validate accepts finite weight within 30-400 inclusive`() {
        assertTrue(WeightToHealthConnectWriter.validateKilograms(30.0))
        assertTrue(WeightToHealthConnectWriter.validateKilograms(87.5))
        assertTrue(WeightToHealthConnectWriter.validateKilograms(400.0))
    }

    @Test
    fun `validate rejects out-of-range and non-finite`() {
        assertFalse(WeightToHealthConnectWriter.validateKilograms(29.99))
        assertFalse(WeightToHealthConnectWriter.validateKilograms(400.01))
        assertFalse(WeightToHealthConnectWriter.validateKilograms(0.0))
        assertFalse(WeightToHealthConnectWriter.validateKilograms(-70.0))
        assertFalse(WeightToHealthConnectWriter.validateKilograms(Double.NaN))
        assertFalse(WeightToHealthConnectWriter.validateKilograms(Double.POSITIVE_INFINITY))
    }

    @Test
    fun `writeWeight inserts when valid and permissions granted`() = runTest {
        val gw = FakeHcGateway().apply { granted = setOf(readSteps, writeWeight) }
        assertTrue(WeightToHealthConnectWriter(gw).writeWeight(87.5, now))
        assertEquals(listOf(87.5 to now), gw.insertCalls)
    }

    @Test
    fun `writeWeight rejects invalid weight without insert`() = runTest {
        val gw = FakeHcGateway().apply { granted = setOf(readSteps, writeWeight) }
        assertFalse(WeightToHealthConnectWriter(gw).writeWeight(25.0, now))
        assertTrue(gw.insertCalls.isEmpty())
    }

    @Test
    fun `writeWeight requires write permission`() = runTest {
        val gw = FakeHcGateway().apply { granted = setOf(readSteps) }
        assertFalse(WeightToHealthConnectWriter(gw).writeWeight(87.5, now))
        assertTrue(gw.insertCalls.isEmpty())
    }

    @Test
    fun `writeWeight HC failure degrades to false`() = runTest {
        val gw = FakeHcGateway().apply {
            granted = setOf(readSteps, writeWeight)
            throwOnInsert = IOException("RemoteException on insert")
        }
        assertFalse(WeightToHealthConnectWriter(gw).writeWeight(87.5, now))
    }

    @Test
    fun `writeWeight cancellation propagates`() {
        val gw = FakeHcGateway().apply {
            granted = setOf(readSteps, writeWeight)
            throwOnInsert = CancellationException("scope dead")
        }
        assertThrows(CancellationException::class.java) {
            kotlinx.coroutines.runBlocking {
                WeightToHealthConnectWriter(gw).writeWeight(87.5, now)
            }
        }
    }
}
