package ru.myfit.health

import android.content.Context

/**
 * Лестница источников шагов (ТЗ §6.2): активный источник выбирается приоритетом
 * hc > manual > zip > sensor; полная деградация без GMS/HC обязательна (ТЗ §2.3) —
 * при недоступности одного источника выбирается следующий, никогда не fatal.
 *
 * TODO(M4): ManualSource (ТЗ Tier 1b, 'manual') — CRUD ручного ввода дня живёт в
 *   feature:settings; сюда приходит как StepSource + вызов store.upsertDaily(...,"manual",...).
 * TODO(M4): WeightSource + запись WeightRecord в HC (ТЗ §6.1) — write-путь веса.
 */
class HealthRepository(
    private val sources: List<StepSource>,
    private val store: StepStateStore,
) {
    init {
        val ids = sources.map { it.sourceId }
        require(ids.distinct().size == ids.size) {
            "дублирующиеся sourceId в списке источников"
        }
    }

    /** Источники, отсортированные по убыванию приоритета (ТЗ §6.2). */
    fun rankedSources(): List<StepSource> =
        sources.sortedByDescending { StepPriority.rank(it.sourceId) }

    /**
     * Канонические шаги за день: первым опрашивается активный источник с высшим
     * приоритетом, далее по убыванию; при пустом ответе источника — последняя
     * каноническая строка steps_daily (её уже защитил приоритет при записи).
     * Чистый overload (предикат доступности) — для host-тестов без Android.
     */
    suspend fun dailySteps(day: String, isAvailable: (StepSource) -> Boolean): Int? {
        for (source in rankedSources()) {
            if (!isAvailable(source)) continue
            source.dailySteps(day)?.let { return it }
        }
        return store.dailySteps(day)
    }

    suspend fun dailySteps(day: String, context: Context): Int? =
        dailySteps(day) { it.isAvailable(context) }

    /** Источник канонической строки дня (чип в Дневнике, UI §4.1). */
    fun dailySource(day: String): String? = store.dailySource(day)
}
