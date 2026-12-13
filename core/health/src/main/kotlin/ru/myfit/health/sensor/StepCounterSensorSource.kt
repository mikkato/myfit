package ru.myfit.health.sensor

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.core.content.ContextCompat
import ru.myfit.health.DayDelta
import ru.myfit.health.DayKeys
import ru.myfit.health.NeatEstimator
import ru.myfit.health.SqlGateway
import ru.myfit.health.StepDeltaCalculator
import ru.myfit.health.StepSource
import ru.myfit.health.StepStateStore

/**
 * Tier 0 лестницы Huawei (ТЗ §6.2): `Sensor.TYPE_STEP_COUNTER` + foreground-сервис
 * health-типа ([StepCounterService]). Низкопотребляющий аккумуляторный сенсор даёт
 * кумулятивное
 * значение с момента загрузки; дельты/ребут-детект — [StepDeltaCalculator], всё
 * состояние — [StepStateStore] (step_counter_state + steps_daily).
 *
 * Профиль (рост/вес) подставляет вызывающий: distance/kcal — свои оценки
 * [NeatEstimator] (ТЗ §4.6). Отсутствие профиля → запись шагов без оценок.
 */
class StepCounterSensorSource(
    private val gateway: SqlGateway,
    private val profile: () -> SensorProfile?,
) : StepSource, SensorEventListener {

    /** Рост/вес для оценок дистанции/ккал (снапшот профиля на момент записи). */
    data class SensorProfile(val heightCm: Double, val weightKg: Double?)

    private val store = StepStateStore(gateway)

    override val sourceId: String = SOURCE_ID

    override suspend fun dailySteps(day: String): Int? = store.dailySteps(day)

    override fun isAvailable(context: Context): Boolean =
        stepCounter(context) != null && hasActivityRecognition(context)

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_STEP_COUNTER) return
        val raw = event.values[0].toLong()
        applySample(raw, System.currentTimeMillis())
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // TYPE_STEP_COUNTER accuracy не несёт смысла (аккумуляция).
    }

    /**
     * Обработка одного сырого значения (публично — чтобы host-тест прогонял
     * boot-последовательности без Android). Возвращает дни, записанные в steps_daily.
     */
    fun applySample(raw: Long, nowMs: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): List<DayDelta> {
        val day = DayKeys.dayKey(nowMs, zone)
        val (next, closed) = StepDeltaCalculator.apply(store.loadState(), raw, day)
        store.saveState(next, nowMs)
        val out = mutableListOf<DayDelta>()
        // Закрытые дни + текущий (last_day_total меняется на каждом сэмпле).
        for (d in closed + listOf(DayDelta(next.lastDay, next.lastDayTotal))) {
            writeDay(d.day, d.steps, nowMs)
            out += d
        }
        return out
    }

    private fun writeDay(day: String, steps: Int, nowMs: Long) {
        val p = runCatching { profile() }.getOrNull()
        val distanceM = p?.let { NeatEstimator.distanceMeters(steps, it.heightCm) }
        val activeKcal = p?.weightKg?.let { w -> NeatEstimator.activeKcal(steps, p.heightCm, w) }
        store.upsertDaily(day, SOURCE_ID, steps, distanceM, activeKcal, nowMs)
    }

    companion object {
        const val SOURCE_ID = "sensor"

        fun hasActivityRecognition(context: Context): Boolean =
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACTIVITY_RECOGNITION) ==
                PackageManager.PERMISSION_GRANTED

        fun stepCounter(context: Context): Sensor? =
            context.getSystemService(SensorManager::class.java)
                ?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
    }
}
