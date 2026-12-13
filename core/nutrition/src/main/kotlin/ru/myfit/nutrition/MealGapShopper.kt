package ru.myfit.nutrition

/**
 * Кандидат «добора нормы» (ТЗ §12 M5, VK-фича 3; подготовка M5 в M3-B).
 * Родитель маппит `ru.myfit.catalog.vv.VvProduct` в этот тип (модуль
 * :core:nutrition не зависит от :core:catalog — обратная зависимость уже есть,
 * цикл запрещён), поэтому здесь только ккал/макро на 100 г.
 */
data class GapCandidate(
    val id: String,
    val name: String,
    val kcal100g: Double,
    val protein100g: Double,
    val fat100g: Double = 0.0,
    val carb100g: Double = 0.0,
)

/** Итог движка: отсортированные кандидаты + признание по остаткам. */
data class MealGapPlan(
    /** Топ не более [MAX_PICKS] по белок/ккал (фильтры ТЗ §12-M5 применены). */
    val picks: List<GapCandidate>,
    /** true — остаток белка за неделю уже закрыт (добор не нужен). */
    val proteinGapClosed: Boolean,
    /** Сколько белка (г) ещё не набрано за неделю (≤0 → [proteinGapClosed]). */
    val proteinGapG: Double,
)

/**
 * Чистый движок «добор нормы» (подготовка M5; ТЗ §6.3 VK-3, §12): из недельных
 * остатков Б/Ж/У и кандидатов с КБЖУ на 100 г отдаёт топ-8 «закусок» для
 * добора белка. Правила (ТЗ §12-M5):
 *  - порог белка: ≥ [MIN_PROTEIN_PER_100G] г на 100 г;
 *  - лимит калорийности закуски: ≤ [MAX_SNACK_KCAL_PER_100G] ккал на 100 г;
 *  - ранжирование: убывание белок/ккал, tie-break: белок ↓, имя ↑ —
 *    детерминизм без рандома (стабильная сортировка по компаратору);
 *  - при остатке белка ≤0 список пуст (добор не нужен, честный флаг).
 * Остатки Ж/У влияют только на отражение в [MealGapPlan] (UI-плашки), фильтр
 * по ним — фаза M5 (нет канона ТЗ — не выдумываем).
 */
object MealGapShopper {

    /** Топ-8 по ТЗ §12-M5 (шопинг-лист умещается на экран). */
    const val MAX_PICKS = 8

    /** Порог «белкового» кандидата, г/100 г. */
    const val MIN_PROTEIN_PER_100G = 10.0

    /** Лимит калорийности закуски, ккал/100 г. */
    const val MAX_SNACK_KCAL_PER_100G = 120.0

    fun plan(
        proteinRemainingG: Double,
        candidates: List<GapCandidate>,
    ): MealGapPlan {
        if (proteinRemainingG <= 0.0) {
            return MealGapPlan(
                picks = emptyList(),
                proteinGapClosed = true,
                proteinGapG = 0.0,
            )
        }
        val picks = candidates
            // Кандидат без ккал неранжируем (деление); 0 ккал —guarded ниже.
            .filter { it.protein100g >= MIN_PROTEIN_PER_100G }
            .filter { it.kcal100g > 0.0 && it.kcal100g <= MAX_SNACK_KCAL_PER_100G }
            .sortedWith(
                // Белок/ккал по убыванию; ничьи — по белку, затем имя (А→Я).
                compareByDescending<GapCandidate> { it.protein100g / it.kcal100g }
                    .thenByDescending { it.protein100g }
                    .thenBy { it.name.lowercase() },
            )
            .take(MAX_PICKS)
        return MealGapPlan(
            picks = picks,
            proteinGapClosed = false,
            proteinGapG = proteinRemainingG,
        )
    }
}
