package ru.myfit.nutrition.local

import ru.myfit.nutrition.GapCandidate
import ru.myfit.nutrition.MealGapPlan
import ru.myfit.nutrition.MealGapShopper

/**
 * Мост «локальные данные → MealGapShopper» (ТЗ §12-M5 без ВкусВилл):
 * нейтральный [LocalFoodRecord] рисуется родителем из
 * `CatalogRepository.searchLocal` (OFF-дамп products / off_cache) и
 * `UserProductsRepository.list` — :core:nutrition не тянет зависимость от
 * :core:catalog/:core:data (обратная уже есть, цикл запрещён).
 */
data class LocalFoodRecord(
    /** Стабильный id строки источника ("usr:12", "dump:gtin", "off:4600..."). */
    val id: String,
    val name: String,
    val kcal100g: Double,
    val protein100g: Double,
    val fat100g: Double = 0.0,
    val carb100g: Double = 0.0,
    /** "dump" | "usr" | "off" — происхождение строки. */
    val source: String = "dump",
)

/** Локальная запись → [GapCandidate] (ровно маппинг, без логики). */
fun LocalFoodRecord.toGapCandidate(): GapCandidate = GapCandidate(
    id = id,
    name = name,
    kcal100g = kcal100g,
    protein100g = protein100g,
    fat100g = fat100g,
    carb100g = carb100g,
)

/** Список локальных записей → кандидаты для движка. */
fun List<LocalFoodRecord>.toGapCandidates(): List<GapCandidate> = map { it.toGapCandidate() }

/**
 * Тонкая обёртка «добор белка» на локальных записях: гейты ТЗ §12
 * (белок ≥10 г/100 г, ккал ≤120/100 г, топ-8) и ранжирование НЕ дублируются —
 * всё делает [MealGapShopper.plan], здесь только маппинг входа.
 * (Параметр [kcalBudget] — это недельный ОСТАТОК белка в граммах, который
 * ещё надо набрать; ≤0 → пустой план с proteinGapClosed=true, канон движка.)
 */
object LocalProteinGaps {

    fun pick(records: List<LocalFoodRecord>, kcalBudget: Double): MealGapPlan =
        MealGapShopper.plan(
            proteinRemainingG = kcalBudget,
            candidates = records.toGapCandidates(),
        )
}
