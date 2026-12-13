package ru.myfit.nutrition

import ru.myfit.model.Norms
import ru.myfit.model.Sex
import kotlin.math.roundToInt

/**
 * NEAT-адаптация дневной нормы ккал от шагов дня (ТЗ §6.3 VK-5, §12 M5;
 * источник шагов — Huawei/HC, читает родитель через TrendRepository.stepsRange).
 *
 * ТЗ не даёт канонической формулы «ккал от шагов» (KFA-шкала заморожена,
 * «норма по активности дня» — отдельный тумблер BMR×1.4+active_kcal, §3.3) —
 * поэтому адаптация консервативная и симметричная (задач а владельца):
 *  - пороги шагов дня: ниже [LOW_STEPS] — урезание, выше [HIGH_STEPS] — надбавка,
 *    между — норма без изменений ([NEUTRAL_BAND] — честная «не лезем»);
 *  - масштаб ккал/шаг линейно растёт с весом: [KCAL_PER_1000_STEPS_BASE] при
 *    [WEIGHT_ANCHOR_KG] + [KCAL_PER_1000_STEPS_PER_KG] на каждый кг (грубая
 *    физика ≈0.04 ккал/шаг/кг при типовой походке);
 *  - кап ±[MAX_ADJUST_PCT] % от targetKcal — норма не гуляет сильнее, чем
 *    на десятую часть (защита от однодневных выбросов синхронизации);
 *  - пол РПП (C-11): итог никогда не опускается ниже [KcalFloor] — урезание
 *    останавливается у пола, предупреждение [Norms.needsFloorWarning] не
 *    трогается (это решение computed-нормы, не NEAT);
 *  - шаги null (день без данных — дыра C-паттерна) — норма как есть.
 *
 * Макросы пересчитываются из итоговой ккал тем же сплитом 30/30/40
 * ([MacroSplit]), что и базовая норма, bmr/kfa остаются следовыми исходной
 * нормы (NEAT — поправка target'а дня, не переопределение ВОО).
 *
 * Интеграция в отображение — за родителем (NormsCard чужой): одна строка
 * `NeatAdapter.adjust(norms, stepsToday, weightKg)` перед показом.
 */
object NeatAdapter {

    /** Ниже этого шагов дня — день «малоподвижный», норму урезаем. */
    const val LOW_STEPS = 5_000

    /** Выше этого шагов дня — день «активный», норму добавляем. */
    const val HIGH_STEPS = 10_000

    /** Кап адаптации, % от targetKcal (в обе стороны). */
    const val MAX_ADJUST_PCT = 10.0

    /** ккал на 1000 шагов при якорном весе (линейный коэффициент). */
    const val KCAL_PER_1000_STEPS_BASE = 40.0

    /** Вес, при котором действует базовый коэффициент. */
    const val WEIGHT_ANCHOR_KG = 70.0

    /** Прибавка ккал/1000 шагов на каждый кг выше якоря. */
    const val KCAL_PER_1000_STEPS_PER_KG = 0.5

    /** Диапазон правдоподобия веса для коэффициента (за ним — якорь). */
    const val WEIGHT_MIN_KG = 30.0
    const val WEIGHT_MAX_KG = 200.0

    /**
     * Дельта NEAT в ккал (до капа/пола): вне нейтрали [LOW_STEPS]..[HIGH_STEPS]
     * считаем от ближайшего порога полосы. шагов null → 0.0. Чистая функция,
     * тесты границ — здесь.
     */
    fun deltaKcal(steps: Int?, weightKg: Double): Double {
        steps ?: return 0.0
        if (steps in LOW_STEPS..HIGH_STEPS) return 0.0
        val weight = weightKg.coerceIn(WEIGHT_MIN_KG, WEIGHT_MAX_KG)
        val kcalPer1000 = KCAL_PER_1000_STEPS_BASE +
            KCAL_PER_1000_STEPS_PER_KG * (weight - WEIGHT_ANCHOR_KG)
        return if (steps < LOW_STEPS) {
            -(LOW_STEPS - steps) / 1000.0 * kcalPer1000
        } else {
            (steps - HIGH_STEPS) / 1000.0 * kcalPer1000
        }
    }

    /**
     * Адаптированная норма дня: target ± дельта (кап ±[MAX_ADJUST_PCT] %,
     * округление ккал и макросов до 0.1 — как NormsCalculator), пол
     * [KcalFloor] по полу не пробивается. Шаги null/в нейтральной полосе →
     * тот же [norm] (identity — важно: родитель может звать безусловно).
     *
     * @param sex пол профиля — нужен для пола ккал (гейт РПП C-11).
     * @param weightKg текущий вес (EMA/последний замер) — масштаб коэффициента.
     */
    fun adjust(
        norm: Norms,
        steps: Int?,
        weightKg: Double,
        sex: Sex,
    ): Norms {
        val rawDelta = deltaKcal(steps, weightKg)
        if (rawDelta == 0.0) return norm
        val cap = norm.targetKcal * MAX_ADJUST_PCT / 100.0
        val capped = rawDelta.coerceIn(-cap, cap)
        val floor = KcalFloor.floorKcal(sex)
        val adjusted = (norm.targetKcal + capped)
            .coerceAtLeast(floor)
            .roundToInt()
            .toDouble()
        if (adjusted == norm.targetKcal) return norm
        return norm.copy(
            targetKcal = adjusted,
            proteinG = round1(MacroSplit.proteinG(adjusted)),
            fatG = round1(MacroSplit.fatG(adjusted)),
            carbG = round1(MacroSplit.carbG(adjusted)),
        )
    }

    /** Русская подпись адаптации для UI («Активность дня: +120 ккал…» / null — ничего нет). */
    fun adjustLabelRu(norm: Norms, adjusted: Norms): String? {
        val diff = (adjusted.targetKcal - norm.targetKcal).roundToInt()
        if (diff == 0) return null
        val sign = if (diff > 0) "+" else "−"
        // Неразрывный U+00A0 в связке числа с единицей (паттерн DiaryScreenLogic).
        val nbsp = "\u00A0" // неразрывный пробел (паттерн DiaryScreenLogic.NBSP)
        return "Активность дня: $sign${kotlin.math.abs(diff)}${nbsp}ккал к норме по шагам"
    }

    private fun round1(v: Double): Double = (v * 10).roundToInt() / 10.0
}
