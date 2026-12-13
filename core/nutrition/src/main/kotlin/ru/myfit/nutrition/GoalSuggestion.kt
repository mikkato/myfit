package ru.myfit.nutrition

import ru.myfit.model.Profile
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Локальная рекомендация целевых параметров профиля (Поправки v1.3 §B-2):
 * детерминированный расчёт на устройстве, офлайн, БЕЗ сети и ИИ
 * (доктрина BYO-LLM: «модель числа не вычисляет», R-2). ИИ-уточнение —
 * только обогащение поверх этих чисел, с гейтами вызывающего слоя.
 *
 * Формулы — строго переиспользование канона [NormsCalculator]:
 *  - targetKcal = compute(...) (ВОО×КФА×(1+дельта), гейт РПП [KcalFloor]);
 *  - поддержание = ВОО × КФА (Norms.kt:123 — TDEE);
 *  - затраты     = (TDEE − ВОО) + активные ккал шагов (steps_daily.active_kcal);
 *    при NULL активных — считается без них и в [notes] ложится честная пометка;
 *  - темп к целевому весу 0,25..0,75 кг/нед (7700 ккал ≈ 1 кг жира);
 *    при |дельте| > 0 считается срок в неделях ([weeksToTarget]).
 *
 * Всё ниже РПП-пола клампится [KcalFloor] (Ж 1200 / М 1500) с замороженной
 * строкой [KcalFloor.BELOW_FLOOR_MESSAGE_RU] в [notes]. Границы аргументов
 * клампятся как в модели/схеме: вес 20..400 (CHECK weight_log), возраст ≥ 0,
 * дельта −25..+20 (CHECK profiles).
 *
 * Чистый Kotlin, host-тесты GoalSuggestionTest. (Расширение `object` +
 * одноимённый `data class` в Kotlin запрещено — фабрика живёт в companion,
 * вызов читается так же: GoalSuggestion.suggest(...).)
 */
data class GoalSuggestion(
    /** Целевой вес из ввода пользователя (после клампа); null — цель не задана. */
    val targetWeightKg: Double?,
    /** Поддержание: ВОО × КФА (TDEE), ккал/сут. */
    val maintainKcal: Int,
    /** Целевая калорийность рациона, ккал/сут (ниже РПП-пола не бывает). */
    val targetKcal: Int,
    /** Целевые затраты энергии, ккал/сут: (TDEE − ВОО) + активные ккал шагов. */
    val burnKcal: Int,
    /** Безопасный темп к целевому весу, кг/нед; null — темп не определим. */
    val weeklyRateKg: Double?,
    /** Русские пометки (пол, отсутствие данных, срок); пустой список — чисто. */
    val notes: List<String>,
    /** Срок движения к целевому весу, недель; null — цель/темп не определены. */
    val weeksToTarget: Int? = null,
) {

    companion object {

        /**≈ 1 кг жировой ткани в ккал (замороженная константа темпа). */
        const val KCAL_PER_KG = 7700.0

        /** Безопасный коридор темпа к целевому весу (Поправки v1.3 §B-2). */
        const val RATE_MIN_KG_PER_WEEK = 0.25
        const val RATE_MAX_KG_PER_WEEK = 0.75

        /** CHECK(weight_log.weight_kg) схемы V01 — кламп аргументов веса. */
        const val WEIGHT_MIN_KG = 20.0
        const val WEIGHT_MAX_KG = 400.0

        const val NOTE_NO_ACTIVE_KCAL_RU =
            "Активные затраты недоступны — затраты посчитаны без шагов"
        const val NOTE_NO_TARGET_WEIGHT_RU =
            "Целевой вес не задан — темп и срок не рассчитаны"
        const val NOTE_AT_TARGET_RU =
            "Текущий вес совпадает с целевым — темп не рассчитан"
        const val NOTE_MAINTENANCE_RU =
            "Целевая калорийность равна поддержанию — вес меняться не будет"
        const val NOTE_RATE_CLAMPED_UP_RU =
            "Коррекция мала: фактические изменения могут быть медленнее расчётного темпа"

        /**
         * Расчёт рекомендации. [weightKg] — текущий вес (последнее взвешивание),
         * [ageYears] — возраст на сегодня ([ru.myfit.model.ageYears]),
         * [targetWeightKg] — целевой вес из поля/колонки (nullable),
         * [stepsActiveKcal] — активные ккал дня из steps_daily (nullable).
         */
        fun suggest(
            profile: Profile,
            weightKg: Double,
            ageYears: Int,
            targetWeightKg: Double?,
            stepsActiveKcal: Int?,
        ): GoalSuggestion {
            // Кламп границ аргументов (CHECK-диапазоны схемы/модели).
            val w = weightKg.coerceIn(WEIGHT_MIN_KG, WEIGHT_MAX_KG)
            val age = ageYears.coerceAtLeast(0)
            val safe = profile.copy(kcalDeltaPct = profile.kcalDeltaPct.coerceIn(-25, 20))

            val calc = NormsCalculator()
            val bmr = calc.bmr(safe, w, age)
            val maint = bmr * KfaScale.factor(safe.activity)
            val norms = calc.compute(safe, w, age)

            val notes = mutableListOf<String>()
            val floor = KcalFloor.floorKcal(safe.sex)
            // Гейт РПП: ниже пола не отдаём никогда; предупреждение — всегда
            // при срабатывании (и на клампе computed, и на ручном override).
            val target = if (norms.targetKcal < floor) floor else norms.targetKcal
            if (norms.needsFloorWarning || norms.targetKcal < floor) {
                notes += KcalFloor.BELOW_FLOOR_MESSAGE_RU
            }

            val active = stepsActiveKcal?.coerceAtLeast(0)
            if (active == null) notes += NOTE_NO_ACTIVE_KCAL_RU
            val burn = (maint - bmr) + (active ?: 0)

            val targetW = targetWeightKg?.coerceIn(WEIGHT_MIN_KG, WEIGHT_MAX_KG)
            val delta = targetW?.let { it - w } ?: 0.0
            var rate: Double? = null
            var weeks: Int? = null
            when {
                targetW == null -> notes += NOTE_NO_TARGET_WEIGHT_RU
                abs(delta) < 0.05 -> notes += NOTE_AT_TARGET_RU
                else -> {
                    // Темп из фактического дефицита/профицита: ккал/нед ÷ 7700.
                    val rawRate = abs(maint - target) * 7.0 / KCAL_PER_KG
                    if (rawRate <= 0.0) {
                        notes += NOTE_MAINTENANCE_RU
                    } else {
                        rate = rawRate.coerceIn(RATE_MIN_KG_PER_WEEK, RATE_MAX_KG_PER_WEEK)
                        if (rawRate < RATE_MIN_KG_PER_WEEK) notes += NOTE_RATE_CLAMPED_UP_RU
                        weeks = ceil(abs(delta) / rate).roundToInt()
                    }
                }
            }

            return GoalSuggestion(
                targetWeightKg = targetW,
                maintainKcal = maint.roundToInt(),
                targetKcal = target.roundToInt(),
                burnKcal = burn.roundToInt().coerceAtLeast(0),
                weeklyRateKg = rate?.let { (it * 100).roundToInt() / 100.0 },
                notes = notes.toList(),
                weeksToTarget = weeks,
            )
        }
    }
}
