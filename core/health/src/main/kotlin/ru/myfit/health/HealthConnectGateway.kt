package ru.myfit.health

import java.time.Instant

/** Стадия сна HC в чистом представлении (маппинг STAGE_TYPE_* делает
 *  [AndroidHealthConnectGateway]; AWAKE = AWAKE + AWAKE_IN_BED, OTHER = всё
 *  остальное — SLEEPING/UNKNOWN/OUT_OF_BED, в стадионные минуты не входит). */
enum class HcSleepStage { AWAKE, LIGHT, DEEP, REM, OTHER }

/** Один сегмент стадии внутри сессии сна (чистый DTO гейта). */
data class HcSleepStageSegment(val start: Instant, val end: Instant, val stage: HcSleepStage)

/** Сессия сна `SleepSessionRecord` в чистом DTO (stages пустой — провайдер
 *  не отдаёт стадии, деградация по §2.3). */
data class HcSleepSession(
    val start: Instant,
    val end: Instant,
    val stages: List<HcSleepStageSegment> = emptyList(),
)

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
 *
 * M4.5 (DATA-SOURCES §4.2): методы чтения сна/виталей имеют default-реализации
 * («метрик нет») — старые фейки и сторонние реализации интерфейса не ломаются;
 * [AndroidHealthConnectGateway] переопределяет все.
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

    // ── M4.5 «Все данные телефона» (read-only; все окна — [start, end)) ──────

    /** Сессии сна (`SleepSessionRecord`) в окне; пустой список — данных нет. */
    suspend fun sleepSessions(start: Instant, end: Instant): List<HcSleepSession> = emptyList()

    /**
     * Пульс покоя (`RestingHeartRateRecord`): bpm последней по времени записи
     * окна; null — записей нет.
     */
    suspend fun restingHeartRate(start: Instant, end: Instant): Long? = null

    /** Средний RMSSD (`HeartRateVariabilityRmssdRecord`, мс) по всем записям окна; null — нет. */
    suspend fun hrvAvgMillis(start: Instant, end: Instant): Double? = null

    /** Среднесуточное SpO2 (`OxygenSaturationRecord`, %) по всем записям окна; null — нет. */
    suspend fun spo2AvgPercent(start: Instant, end: Instant): Double? = null

    /** % жира (`BodyFatRecord.percentage`) последней записи окна; null — нет. */
    suspend fun latestBodyFatPercent(start: Instant, end: Instant): Double? = null

    /**
     * VO2max (`Vo2MaxRecord.vo2MillilitersPerMinuteKilogram`) последней записи
     * окна; null — нет (класс есть в connect-client 1.1.0, проверено по AAR).
     */
    suspend fun latestVo2Max(start: Instant, end: Instant): Double? = null

    /** Рост (`HeightRecord`) последней записи окна, см; null — нет. */
    suspend fun latestHeightCm(start: Instant, end: Instant): Double? = null

    // TODO(M4.5+): BasalMetabolicRateRecord — запись в SDK есть
    // (READ_BASAL_METABOLIC_RATE, BASAL_CALORIES_TOTAL), но vitals_daily по
    // замороженному контракту колонок BMR-слота не имеет — не читаем.
}
