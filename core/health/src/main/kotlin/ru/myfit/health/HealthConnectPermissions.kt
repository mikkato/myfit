package ru.myfit.health

import androidx.activity.result.contract.ActivityResultContract
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.StepsRecord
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

    /** Полный набор приложения: чтение шагов (Tier hc) + запись веса (ТЗ §6.1). */
    val permissions: Set<String> = setOf(
        HealthPermission.getReadPermission(StepsRecord::class),
        HealthPermission.getWritePermission(WeightRecord::class),
    )

    /** Минимальный набор для чтения шагов — гейт [HealthConnectSource.dailySteps]. */
    val readStepsPermissions: Set<String> =
        setOf(HealthPermission.getReadPermission(StepsRecord::class))

    /** Все [permissions] выданы? (getGrantedPermissions через гейт; исключения — на совести вызывающего). */
    suspend fun hasPermissions(gateway: HealthConnectGateway): Boolean =
        gateway.grantedPermissions().containsAll(permissions)

    /** READ_STEPS выдан? Дешёвый гейт перед aggregate-запросом шагов. */
    suspend fun hasReadSteps(gateway: HealthConnectGateway): Boolean =
        gateway.grantedPermissions().containsAll(readStepsPermissions)

    /**
     * Контракт для `registerForActivityResult(HealthConnectPermissions.requestContract()) { granted -> … }`:
     * вход — запрашиваемый набор (обычно [permissions]), выход — реально выданный набор.
     * Объект [PermissionController.createRequestPermissionResultContract] UI не показывает.
     */
    fun requestContract(): ActivityResultContract<Set<String>, Set<String>> =
        PermissionController.createRequestPermissionResultContract()
}
