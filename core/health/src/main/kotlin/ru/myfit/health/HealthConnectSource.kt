package ru.myfit.health

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.Mass
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.CancellationException

/**
 * Tier hc (Pixel, ТЗ §6.1): шаги через Health Connect — ровно один
 * `aggregate(StepsRecord.COUNT_TOTAL, TimeRangeFilter.between(dayStart, dayEnd))`
 * на дневной бакет, окно `[день 04:00, след. день 04:00)` по границе суток
 * [DayKeys.DAY_START_HOUR] в [ZoneId.systemDefault()].
 *
 * Любое HC-исключение (SecurityException / RemoteException /
 * ResourceUnavailableException / OperationCanceledException / битый провайдер)
 * → null — деградация к следующему источнику лестницы (ТЗ §2.3), никогда не fatal.
 *
 * Android-клиент изолирован за [HealthConnectGateway] (паттерн [SqlGateway]) —
 * host-тесты без Robolectric гоняют окна/гейты/маппинг/доступность на фейке.
 */
class HealthConnectSource(
    private val gateway: HealthConnectGateway,
    private val zone: ZoneId = ZoneId.systemDefault(),
) : StepSource {

    override val sourceId: String = SOURCE_ID

    override suspend fun dailySteps(day: String): Int? =
        try {
            if (!HealthConnectPermissions.hasReadSteps(gateway)) return null
            val (start, end) = dayWindow(day, zone)
            gateway.totalSteps(start, end)?.let { clampToInt(it) }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            null // §2.3: любой отказ HC — деградация, не исключение.
        }

    /** Чистая доступность (гейт SDK-статуса) — тот же путь, что и overload с Context. */
    fun isAvailable(): Boolean =
        try {
            gateway.sdkStatusAvailable()
        } catch (e: Exception) {
            false // §2.3: недоступный/битый провайдер = источник недоступен.
        }

    override fun isAvailable(context: Context): Boolean = isAvailable()

    companion object {
        const val SOURCE_ID = "hc"

        /**
         * Окно агрегации для канонического дня 'YYYY-MM-DD':
         * `[day 04:00, day+1 04:00)` локальной зоны [zone] (ТЗ §5.1).
         * Сдвиг считаем от LocalDate, чтобы DST-сутки не ломали границу.
         * @throws java.time.format.DateTimeParseException для мусорного ключа.
         */
        fun dayWindow(day: String, zone: ZoneId = ZoneId.systemDefault()): Pair<Instant, Instant> {
            val date = LocalDate.parse(day)
            val fourAm = LocalTime.of(DayKeys.DAY_START_HOUR, 0)
            val start = date.atTime(fourAm).atZone(zone).toInstant()
            val end = date.plusDays(1).atTime(fourAm).atZone(zone).toInstant()
            return start to end
        }

        /** LONG→Int с полкой: абсурдные значения HC не должны ломать UI. */
        internal fun clampToInt(steps: Long): Int =
            when {
                steps < 0L -> 0
                steps > Int.MAX_VALUE.toLong() -> Int.MAX_VALUE
                else -> steps.toInt()
            }
    }
}

/**
 * Продакшн-адаптер [HealthConnectGateway] поверх
 * `androidx.health.connect:connect-client` (1.1.0). Держит applicationContext —
 * создаётся один раз при проводке (:app/AppContainer):
 * `HealthConnectSource(AndroidHealthConnectGateway(context))`.
 *
 * Исключения не глотает — контракт деградации у потребителей
 * ([HealthConnectSource.dailySteps] → null, [WeightToHealthConnectWriter.writeWeight] → false).
 */
class AndroidHealthConnectGateway(context: Context) : HealthConnectGateway {

    private val appContext: Context = context.applicationContext

    /** Клиент ленивый: getOrCreate бросается только при реальном обращении. */
    val client: HealthConnectClient by lazy { HealthConnectClient.getOrCreate(appContext) }

    override fun sdkStatusAvailable(): Boolean =
        HealthConnectClient.getSdkStatus(appContext) == HealthConnectClient.SDK_AVAILABLE

    override suspend fun grantedPermissions(): Set<String> =
        client.permissionController.getGrantedPermissions()

    override suspend fun totalSteps(start: Instant, end: Instant): Long? =
        client.aggregate(
            AggregateRequest(
                metrics = setOf(StepsRecord.COUNT_TOTAL),
                timeRangeFilter = TimeRangeFilter.between(start, end),
            ),
        )[StepsRecord.COUNT_TOTAL]

    override suspend fun insertWeight(kilograms: Double, time: Instant) {
        client.insertRecords(
            listOf(
                WeightRecord(
                    time = time,
                    zoneOffset = time.atZone(ZoneId.systemDefault()).offset,
                    weight = Mass.kilograms(kilograms),
                    metadata = Metadata.manualEntry(),
                ),
            ),
        )
    }

    /** Контракт запроса разрешений для registerForActivityResult (проводка :app). */
    fun requestPermissionsContract() =
        PermissionController.createRequestPermissionResultContract()
}
