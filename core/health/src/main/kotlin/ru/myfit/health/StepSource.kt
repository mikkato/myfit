package ru.myfit.health

import android.content.Context

/**
 * Источник шагов за день (ТЗ §3.3/§6.2, веха M4). Реализации:
 *  - [ru.myfit.health.sensor.StepCounterSensorSource] — Tier 0, Sensor.TYPE_STEP_COUNTER + FGS;
 *  - [ru.myfit.health.HuaweiHealthZipImporter] — Tier 1 (пишет steps_daily, не читает — вне интерфейса);
 *  - [ru.myfit.health.HealthConnectSource] — Tier hc, aggregate COUNT_TOTAL (М4, ТЗ §6.1);
 *  - TODO(M4): ManualSource (Tier 1b, ручной ввод) — по ТЗ §6.2 всегда доступен; экран ввода в feature:settings.
 *
 * `sourceId` — ключ CHECK(steps_daily.source): 'hc' | 'sensor' | 'zip' | 'manual'.
 * Каноническая строка дня одна; конфликт источников решается приоритетом
 * hc > manual > zip > sensor (ТЗ §6.2 «приоритет на день»), ранги — [StepPriority].
 *
 * ОТКЛОНЕНИЕ от ТЗ §3.3 (заморожено было `todaySteps(): StepReading; val id; val available`):
 * сигнатура дня параметризована (`dailySteps(day)`), доступность требует Context
 * (проверка сенсора/runtime-разрешения) — по указанию родителя для вехи M4-подготовки.
 */
interface StepSource {
    /** Ключ источника, значение из CHECK(steps_daily.source). */
    val sourceId: String

    /** Шаги за день 'YYYY-MM-DD' по этому источнику; null — данных нет. */
    suspend fun dailySteps(day: String): Int?

    /** Можно ли вообще обращаться к источнику на этом устройстве прямо сейчас. */
    fun isAvailable(context: Context): Boolean
}

/** Ранги приоритета источников шагов (ТЗ §6.2): выше = сильнее. */
object StepPriority {
    fun rank(source: String): Int = when (source) {
        "sensor" -> 1
        "zip" -> 2
        "manual" -> 3
        "hc" -> 4
        else -> 0
    }

    /** Можно ли строке [newSource] перезаписать существующую [existingSource]. */
    fun canOverwrite(existingSource: String?, newSource: String): Boolean =
        existingSource == null || rank(existingSource) <= rank(newSource)
}
