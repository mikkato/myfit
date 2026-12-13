package ru.myfit.health

import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CancellationException

/**
 * Витальные за канонические сутки 'YYYY-MM-DD' (строка vitals_daily, M4.5).
 * Любое поле NULL = метрика недоступна (нет разрешения / нет записей / битый
 * провайдер) — по одной метрике, без потери остальных (§2.3).
 */
data class VitalsAggregate(
    val day: String,
    val restingHr: Int?,
    val hrvMs: Double?,
    val spo2Avg: Double?,
    val bodyFatPct: Double?,
    val vo2Max: Double?,
    val heightCm: Double?,
) {
    /** Все метрики пусты — строку в БД писать нечего (рефрешер пропускает). */
    val isEmpty: Boolean
        get() = restingHr == null && hrvMs == null && spo2Avg == null &&
            bodyFatPct == null && vo2Max == null && heightCm == null
}

/**
 * Чистое чтение витальных поверх [HealthConnectGateway] (M4.5, DATA-SOURCES §4.2):
 * RHR / HRV(RMSSD) / SpO2 / %жира / VO2max за сутки `[день 04:00, след. 04:00)`
 * ([HealthConnectSource.dayWindow]); рост — последний `HeightRecord` окна, но
 * если за последние [HEIGHT_LOOKBACK_DAYS] суток записей нет, height остаётся
 * null (рестить старый рост в каждый день бессмысленно — профиль уже хранит свой).
 *
 * Пометриковое чтение: дёргается только гейт-метод с выданным разрешением
 * ([HealthConnectPermissions.grantedVitalsPermissions]); исключение по одной
 * метрике обнуляет только её, CancellationException пробрасывается всегда.
 */
class HcVitalsReader(
    private val gateway: HealthConnectGateway,
    private val zone: ZoneId = ZoneId.systemDefault(),
) {

    /** Витальные за сутки [day]; null — ни одна метрика не доступна. */
    suspend fun dailyVitals(day: String, now: Instant = Instant.now()): VitalsAggregate? =
        try {
            val granted = HealthConnectPermissions.grantedVitalsPermissions(gateway)
            if (granted.isEmpty()) return null
            val (start, end) = HealthConnectSource.dayWindow(day, zone)
            val out = VitalsAggregate(
                day = day,
                restingHr = safe(granted, PERM_RHR) {
                    gateway.restingHeartRate(start, end)?.let { clampBpm(it) }
                },
                hrvMs = safe(granted, PERM_HRV) { gateway.hrvAvgMillis(start, end) },
                spo2Avg = safe(granted, PERM_SPO2) { gateway.spo2AvgPercent(start, end) },
                bodyFatPct = safe(granted, PERM_BODY_FAT) { gateway.latestBodyFatPercent(start, end) },
                vo2Max = safe(granted, PERM_VO2MAX) { gateway.latestVo2Max(start, end) },
                heightCm = safe(granted, PERM_HEIGHT) {
                    // HeightRecord — редкая запись: ищем в длинном окне, но
                    // snapshot делаем в строку суток (происхождение 'hc').
                    gateway.latestHeightCm(now.minusSeconds(HEIGHT_LOOKBACK_SECONDS), now)
                },
            )
            out.takeIf { !it.isEmpty }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            null // §2.3: отказ проверки разрешений/всего окна — метрик нет.
        }

    /** Одна метрика: разрешение выдано + вызов не упал → значение, иначе null. */
    private suspend fun <T> safe(
        granted: Set<String>,
        permission: String,
        read: suspend () -> T?,
    ): T? {
        if (permission !in granted) return null
        return try {
            read()
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            null // битый провайдер по одной метрике не роняет остальные (§2.3).
        }
    }

    companion object {
        // Имена констант HealthPermission (connect-client 1.1.0, сверено javap).
        const val PERM_RHR = "android.permission.health.READ_RESTING_HEART_RATE"
        const val PERM_HRV = "android.permission.health.READ_HEART_RATE_VARIABILITY"
        const val PERM_SPO2 = "android.permission.health.READ_OXYGEN_SATURATION"
        const val PERM_BODY_FAT = "android.permission.health.READ_BODY_FAT"
        const val PERM_VO2MAX = "android.permission.health.READ_VO2_MAX"
        const val PERM_HEIGHT = "android.permission.health.READ_HEIGHT"

        /** Сколько суток назад ещё актуален последний HeightRecord. */
        const val HEIGHT_LOOKBACK_DAYS = 365
        const val HEIGHT_LOOKBACK_SECONDS = HEIGHT_LOOKBACK_DAYS * 86_400L

        /** BPM→Int с полкой (как clampToInt для шагов): абсурд HC не ломает UI. */
        internal fun clampBpm(bpm: Long): Int? =
            if (bpm <= 0L || bpm > 300L) null else bpm.toInt()
    }
}
