package ru.myfit.health

import androidx.activity.result.contract.ActivityResultContract
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.HeightRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.Vo2MaxRecord
import androidx.health.connect.client.records.WeightRecord

/**
 * Permissions-обёртка Health Connect (ТЗ §6.1) без UI: набор READ_STEPS +
 * WRITE_WEIGHT, проверка выданного и контракт запроса для
 * `registerForActivityResult` в :app. Рационал-строки и экран — вне модуля
 * (rationale-экран рисует :app/feature, манифест-activity объявлена в :app).
 *
 * Чистая часть ([hasReadSteps]) работает на любом [HealthConnectGateway] —
 * host-тесты без Robolectric.
 */
object HealthConnectPermissions {

    /** Минимальный набор для чтения шагов — гейт [HealthConnectSource.dailySteps]. */
    val readStepsPermissions: Set<String> =
        setOf(HealthPermission.getReadPermission(StepsRecord::class))

    /** Запись веса (сохранение ручного взвешивания в HC). */
    val readWeightWritePermissions: Set<String> =
        setOf(HealthPermission.getWritePermission(WeightRecord::class))

    /** Чтение сессий сна — гейт [HcSleepReader]. */
    val readSleepPermissions: Set<String> =
        setOf(HealthPermission.getReadPermission(SleepSessionRecord::class))

    /**
     * Витальные M4.5 — гейт [HcVitalsReader]: пульс покоя, HRV, SpO2, % жира,
     * VO2max, рост. SDK-имена констант (через getReadPermission(KClass)):
     * RESTING_HEART_RATE / HEART_RATE_VARIABILITY / OXYGEN_SATURATION /
     * BODY_FAT / VO2_MAX / HEIGHT. SpO2 в SDK называется OxygenSaturation —
     * сверено с HealthPermission connect-client 1.1.0 (javap по AAR).
     */
    val readVitalsPermissions: Set<String> = setOf(
        HealthPermission.getReadPermission(RestingHeartRateRecord::class),
        HealthPermission.getReadPermission(HeartRateVariabilityRmssdRecord::class),
        HealthPermission.getReadPermission(OxygenSaturationRecord::class),
        HealthPermission.getReadPermission(BodyFatRecord::class),
        HealthPermission.getReadPermission(Vo2MaxRecord::class),
        HealthPermission.getReadPermission(HeightRecord::class),
    )

    /**
     * Полный набор приложения: чтение шагов (Tier hc) + запись веса (ТЗ §6.1) +
     * M4.5 «Все данные телефона» (DATA-SOURCES §4.2). Каждое чтение гейтится
     * своим поднабором ([readSleepPermissions] и др.), поэтому отказ в одном
     * разрешении не глушит остальные метрики. [requestContract] принимает
     * произвольный Set<String> — расширение набора переживается контрактом
     * без изменений (вход = запрашиваемый набор, выход = выданный).
     */
    val permissions: Set<String> = readStepsPermissions + readWeightWritePermissions +
        readSleepPermissions + readVitalsPermissions

    /** Все [permissions] выданы? (getGrantedPermissions через гейт; исключения — на совести вызывающего). */
    suspend fun hasPermissions(gateway: HealthConnectGateway): Boolean =
        gateway.grantedPermissions().containsAll(permissions)

    /** READ_STEPS выдан? Дешёвый гейт перед aggregate-запросом шагов. */
    suspend fun hasReadSteps(gateway: HealthConnectGateway): Boolean =
        gateway.grantedPermissions().containsAll(readStepsPermissions)

    /** WRITE_WEIGHT выдан? Гейт записи веса — НЕ полный [permissions]: отказ в
     *  M4.5-чтениях не должен ломать сохранение взвешивания в HC. */
    suspend fun hasWriteWeight(gateway: HealthConnectGateway): Boolean =
        gateway.grantedPermissions().containsAll(readWeightWritePermissions)

    /** READ_SLEEP выдан? Гейт чтения сна (частичная выдача = метрики нет). */
    suspend fun hasReadSleep(gateway: HealthConnectGateway): Boolean =
        gateway.grantedPermissions().containsAll(readSleepPermissions)

    /** Все витальные READ выданы? Позволяет пропустить сеть-вызовы целиком. */
    suspend fun hasReadVitals(gateway: HealthConnectGateway): Boolean =
        gateway.grantedPermissions().containsAll(readVitalsPermissions)

    /**
     * Подмножество [readVitalsPermissions], реально выданное приложению —
     * пометриковое чтение: витальный читатель дёргает гейт-метод только если
     * его разрешение выдано (§2.3 деградация по одной метрике).
     */
    suspend fun grantedVitalsPermissions(gateway: HealthConnectGateway): Set<String> =
        gateway.grantedPermissions().intersect(readVitalsPermissions)

    /**
     * Контракт для `registerForActivityResult(HealthConnectPermissions.requestContract()) { granted -> … }`:
     * вход — запрашиваемый набор (обычно [permissions]), выход — реально выданный набор.
     * Объект [PermissionController.createRequestPermissionResultContract] UI не показывает.
     */
    fun requestContract(): ActivityResultContract<Set<String>, Set<String>> =
        PermissionController.createRequestPermissionResultContract()
}
