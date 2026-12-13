package ru.myfit.health

import java.time.Instant

/**
 * Узкая абстракция Health Connect-клиента (паттерн [SqlGateway]): весь
 * `androidx.health.connect.*` инкапсулирован в [AndroidHealthConnectGateway],
 * чистая логика ([HealthConnectSource], [HealthConnectPermissions],
 * [WeightToHealthConnectWriter]) тестируется на фейке без Robolectric.
 *
 * Контракт исключений: методы MAY бросать любые исключения HC
 * (SecurityException, RemoteException, ResourceUnavailableException,
 * OperationCanceledException, IllegalArgumentException от getOrCreate) —
 * деградация по ТЗ §2.3 происходит у потребителей: чтение → null, запись → false.
 * [kotlinx.coroutines.CancellationException] пробрасывается всегда.
 */
interface HealthConnectGateway {

    /** `HealthConnectClient.getSdkStatus(context) == SDK_AVAILABLE`. */
    fun sdkStatusAvailable(): Boolean

    /** Разрешения, реально выданные приложению (PermissionController.getGrantedPermissions). */
    suspend fun grantedPermissions(): Set<String>

    /**
     * Сумма шагов (`StepsRecord.COUNT_TOTAL`) в полуинтервале `[start, end)`;
     * null — метрика отсутствует в агрегате (данных нет).
     */
    suspend fun totalSteps(start: Instant, end: Instant): Long?

    /** Вставка одной записи веса (кг) на момент [time]; исключения — на совести вызывающего. */
    suspend fun insertWeight(kilograms: Double, time: Instant)
}
