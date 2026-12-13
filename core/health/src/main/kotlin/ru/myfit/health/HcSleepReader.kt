package ru.myfit.health

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException

/**
 * Агрегат сна за канонические сутки 'YYYY-MM-DD' (строка sleep_daily, M4.5).
 * NULL в стадионных полях = провайдер не отдал стадии (graceful-деградация
 * §2.3); 0 = стадии есть, но такой стадии не было. bedTime/wakeTime —
 * локальное 'HH:mm' (минимальный старт / максимальный конец сессий окна).
 */
data class SleepAggregate(
    val day: String,
    val durationMin: Long,
    val deepMin: Long?,
    val lightMin: Long?,
    val remMin: Long?,
    val awakeMin: Long?,
    val bedTime: String?,
    val wakeTime: String?,
)

/**
 * Чистое чтение сна поверх [HealthConnectGateway] (M4.5, DATA-SOURCES §4.2):
 * `SleepSessionRecord` окна `[день 04:00, след. день 04:00)` ([HealthConnectSource.dayWindow])
 * → суточный агрегат [SleepAggregate].
 *
 * Деградация по ТЗ §2.3: нет READ_SLEEP / нет сессий / любое исключение HC
 * (битый провайдер) → null без исключения; CancellationException пробрасывается.
 * Стадии считаются пересечением сегмента с окном суток — сессия, «свалившаяся»
 * за 04:00, не удваивается в двух сутках.
 */
class HcSleepReader(
    private val gateway: HealthConnectGateway,
    private val zone: ZoneId = ZoneId.systemDefault(),
) {

    /** Агрегат сна за сутки [day]; null — метрика недоступна (см. контракт деградации). */
    suspend fun dailySleep(day: String): SleepAggregate? =
        try {
            if (!HealthConnectPermissions.hasReadSleep(gateway)) return null
            val (start, end) = HealthConnectSource.dayWindow(day, zone)
            // Реальный HC вернёт только пересекающие окно сессии; фильтруем и
            // на нашей стороне — фейки/битые провайдеры не должны рождать
            // сутки с нулём из чужой сессии («храни только то, что дал HC»).
            val sessions = gateway.sleepSessions(start, end)
                .filter { it.end.isAfter(start) && it.start.isBefore(end) }
            sessions.takeIf { it.isNotEmpty() }?.let { aggregate(day, it, start, end, zone) }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            null // §2.3: любой отказ HC — метрики нет, не исключение.
        }

    companion object {

        private val HHMM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

        /**
         * Чистая агрегация (хост-тестируется без гейта): длительность =
         * сумма сна (глубокий+светлый+REM, а при отсутствии стадий — всё время
         * сессий за вычетом AWAKE/OTHER-сегментов, иначе полная длина сессий);
         * стадии — пересечение сегментов с окном `[start, end)`.
         * deep/light/rem: null, если НИ У ОДНОЙ сессии нет стадий (провайдер
         * их не отдаёт); awake_min по тому же правилу.
         */
        fun aggregate(
            day: String,
            sessions: List<HcSleepSession>,
            start: Instant,
            end: Instant,
            zone: ZoneId,
        ): SleepAggregate {
            var deepSec = 0L
            var lightSec = 0L
            var remSec = 0L
            var awakeSec = 0L
            var sessionSec = 0L
            var anyStages = false
            var bed: Instant? = null
            var wake: Instant? = null

            for (s in sessions) {
                val sStart = if (s.start.isBefore(start)) start else s.start
                val sEnd = if (s.end.isAfter(end)) end else s.end
                if (sEnd.isAfter(sStart)) {
                    sessionSec += sStart.until(sEnd, java.time.temporal.ChronoUnit.SECONDS)
                }
                // bed/wake — по фактическим границам сессий (не окна): «во сколько лёг/встал».
                if (bed == null || s.start < bed!!) bed = s.start
                if (wake == null || s.end > wake!!) wake = s.end
                for (st in s.stages) {
                    anyStages = true
                    val oStart = if (st.start.isBefore(start)) start else st.start
                    val oEnd = if (st.end.isAfter(end)) end else st.end
                    if (!oEnd.isAfter(oStart)) continue
                    val sec = oStart.until(oEnd, java.time.temporal.ChronoUnit.SECONDS)
                    when (st.stage) {
                        HcSleepStage.DEEP -> deepSec += sec
                        HcSleepStage.LIGHT -> lightSec += sec
                        HcSleepStage.REM -> remSec += sec
                        HcSleepStage.AWAKE -> awakeSec += sec
                        HcSleepStage.OTHER -> Unit // SLEEPING/UNKNOWN/OUT_OF_BED — в duration, не в стадии
                    }
                }
            }

            val durationSec = if (anyStages) deepSec + lightSec + remSec else sessionSec
            fun mins(sec: Long): Long = (sec + 30) / 60 // округление к ближайшей минуте
            fun hhmm(t: Instant?): String? =
                t?.atZone(zone)?.toLocalTime()?.format(HHMM)

            return SleepAggregate(
                day = day,
                durationMin = mins(durationSec),
                deepMin = if (anyStages) mins(deepSec) else null,
                lightMin = if (anyStages) mins(lightSec) else null,
                remMin = if (anyStages) mins(remSec) else null,
                awakeMin = if (anyStages) mins(awakeSec) else null,
                bedTime = hhmm(bed),
                wakeTime = hhmm(wake),
            )
        }
    }
}
