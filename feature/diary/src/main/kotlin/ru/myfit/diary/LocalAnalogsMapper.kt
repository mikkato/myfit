package ru.myfit.diary

import ru.myfit.nutrition.local.LocalAnalog
import ru.myfit.nutrition.local.LocalFoodRecord
import ru.myfit.nutrition.local.MealIdea

/**
 * Чистые маппинги локального ядра («независимые аналоги» без ВкусВилл) в
 * UI-типы существующего [AnalogsSheet] — отдельного LocalAnalogsSheet нет,
 * sheet переиспользуется 1-в-1. Родитель строит candidates через
 * LocalAnalogEngine.find и передаёт сюда.
 */

/**
 * [LocalAnalog] → строка sheet'а: ккал/белок на 100 г, цена неизвестна (null).
 * [id] — ключ строки задаёт вызывающий (в списке — индекс), hashCode-ключи
 * запрещены: коллизия ломает key-литы LazyColumn в AnalogsSheet.
 */
fun LocalAnalog.toAnalogItem(id: Int): AnalogItem = AnalogItem(
    id = id,
    name = candidate.name,
    kcal100g = candidate.kcal100g,
    protein100g = candidate.protein100g,
    priceRub = null,
)

/** Список движка → список sheet'а (порядок движка сохраняется, ключи 1..N). */
fun List<LocalAnalog>.toAnalogItems(): List<AnalogItem> =
    mapIndexed { index, analog -> analog.toAnalogItem(id = index + 1) }

/**
 * Метка движка → метка sheet'а (одинаковая семантика, разные enum'ы —
 * diary не должен знать про nutrition.local, а nutrition — про diary).
 */
fun LocalAnalog.toAnalogDelta(): AnalogDelta = when (badge) {
    ru.myfit.nutrition.local.AnalogBadge.MoreProtein -> AnalogDelta.BetterProtein
    ru.myfit.nutrition.local.AnalogBadge.FewerKcal -> AnalogDelta.FewerKcal
    ru.myfit.nutrition.local.AnalogBadge.Neutral -> AnalogDelta.Neutral
}

/**
 * Превью идеи приёма пищи одной строкой: «Творог 5% + Гречка + Огурец —
 * 320 ккал · Б 30». Только русские строки; числа — из движка, не из головы.
 */
fun MealIdea.previewRu(): String =
    "$title — ${portionKcal.toInt()} ккал · Б ${proteinG.toInt()}"

/** Компонент ideas-превью: «Творог 5% (150 г)» — граммовки роли из движка. */
fun MealIdea.componentLineRu(item: LocalFoodRecord): String {
    val grams = when (roleByItemId[item.id]) {
        ru.myfit.nutrition.local.MealRole.PROTEIN -> ru.myfit.nutrition.local.RecipeFromOwnMeals.PROTEIN_G
        ru.myfit.nutrition.local.MealRole.SIDE -> ru.myfit.nutrition.local.RecipeFromOwnMeals.SIDE_G
        ru.myfit.nutrition.local.MealRole.VEG -> ru.myfit.nutrition.local.RecipeFromOwnMeals.VEG_G
        null -> 0.0
    }
    return "${item.name.trim()} (${grams.toInt()} г)"
}
