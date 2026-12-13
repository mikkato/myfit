package ru.myfit.health

import ru.myfit.data.SleepDay
import ru.myfit.data.SleepRepository
import ru.myfit.data.VitalsDay
import ru.myfit.data.VitalsRepository
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeParseException
import kotlinx.coroutines.CancellationException

/**
 * M4.5 «Все данные телефона» (DATA-SOURCES §4.2): единая точка
 * «Health Connect → sleep_daily/vitals_daily» за сегодня и вчера — ровно то,
 * что нужно родителю из `AppContainer.boot()` и после granting-колбэка.
 *
 * Деградация по ТЗ §2.3: недоступный HC / отсутствие разрешений / битый
 * провайдер → ничего не пишем, исключений наружу не выпускаем (кроме
 * [CancellationException]). Провенанс всех строк — 'hc' ([HealthConnectSource.SOURCE_ID]);
 * пустые агрегаты (все метрики null) в БД не пишутся — «храни только то, что дал HC».
 *
 * Чистые зависимости ([HealthConnectGateway] + репозитории :core:data) —
 * host-тесты на фейках без Robolectric (паттерн HealthConnectSourceTest).
 */
class HcDailyMetricsRefresher(
    private val gateway: HealthConnectGateway,
    private val sleepRepository: SleepRepository,
    private val vitalsRepository: VitalsRepository,
    private val zone: ZoneId = ZoneId.systemDefault(),
) {

    /**
     * Тянет сон и витальные за сутки [DAY_COUNT] последних канонических дней
     * ([now] — якорь «сегодня», по умолчанию текущий момент) и делает upsert
     * всего доступного. Возвращает число записанных строк (для логов/тестов);
     * 0 — HC недоступен или данных нет.
     */
    suspend fun refreshHcDailyMetrics(now: Instant = Instant.now()): Int {
        return try {
            if (!gateway.sdkStatusAvailable()) return 0
            val today = DayKeys.dayKey(now.toEpochMilli(), zone)
            val yesterday = java.time.LocalDate.parse(today).minusDays(1).toString()
            var written = 0
            val sleepReader = HcSleepReader(gateway, zone)
            val vitalsReader = HcVitalsReader(gateway, zone)
            for (day in listOf(yesterday, today)) {
                sleepReader.dailySleep(day)?.let { agg ->
                    sleepRepository.upsert(agg.toRow())
                    written++
                }
                vitalsReader.dailyVitals(day, now)?.let { agg ->
                    vitalsRepository.upsert(agg.toRow())
                    written++
                }
            }
            written
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: DateTimeParseException) {
            0 // мусорный ключ дня из DayKeys невозможен, но контракт — без исключений
        } catch (e: Exception) {
            0 // §2.3: битый провайдер = источники недоступны, приложение живёт дальше
        }
    }

    private fun SleepAggregate.toRow() = SleepDay(
        day = day,
        durationMin = durationMin,
        deepMin = deepMin,
        lightMin = lightMin,
        remMin = remMin,
        awakeMin = awakeMin,
        bedTime = bedTime,
        wakeTime = wakeTime,
        source = HealthConnectSource.SOURCE_ID,
    )

    private fun VitalsAggregate.toRow() = VitalsDay(
        day = day,
        restingHr = restingHr,
        hrvMs = hrvMs,
        spo2Avg = spo2Avg,
        bodyFatPct = bodyFatPct,
        vo2Max = vo2Max,
        heightCm = heightCm,
        source = HealthConnectSource.SOURCE_ID,
    )

    companion object {
        /** Глубина окна рефреша: сегодня + вчера (граница суток 04:00). */
        const val DAY_COUNT = 2
    }
}
