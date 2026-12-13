package ru.myfit.health

import java.time.Instant
import kotlinx.coroutines.CancellationException

/**
 * Write-путь веса в Health Connect (ТЗ §6.1): одна запись `WeightRecord` на
 * момент измерения. Гейт правдоподобия [MIN_KG]..[MAX_KG] — чистая валидация
 * ([validateKilograms]), сама вставка через [HealthConnectGateway]; любое
 * исключение HC → false (деградация §2.3: вес остаётся в weight_log, HC-копия
 * не обязательна).
 */
class WeightToHealthConnectWriter(
    private val gateway: HealthConnectGateway,
) {

    /**
     * Вставить вес [kilograms] кг на момент [time] (обычно Instant.now()).
     * @return true — запись принята; false — невалидный вес или отказ HC.
     */
    suspend fun writeWeight(kilograms: Double, time: Instant = Instant.now()): Boolean =
        try {
            if (!validateKilograms(kilograms)) return false
            // Гейт только WRITE_WEIGHT: полный набор (M4.5-чтения) не требуется —
            // иначе отказ в сон/витальные ломал бы сохранение веса в HC.
            if (!HealthConnectPermissions.hasWriteWeight(gateway)) return false
            gateway.insertWeight(kilograms, time)
            true
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            false // §2.3: отказ HC не роняет взвешивание — вес уже в weight_log.
        }

    companion object {
        /** Правдоподобные границы веса человека, кг (гейт мусора/ошибок ввода). */
        const val MIN_KG = 30.0
        const val MAX_KG = 400.0

        /** Чистая валидация: конечный вес в [MIN_KG, MAX_KG]. Границы включительно. */
        fun validateKilograms(kilograms: Double): Boolean =
            !kilograms.isNaN() &&
                !kilograms.isInfinite() &&
                kilograms >= MIN_KG &&
                kilograms <= MAX_KG
    }
}
