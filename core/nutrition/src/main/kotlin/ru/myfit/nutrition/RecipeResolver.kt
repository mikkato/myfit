package ru.myfit.nutrition

/**
 * Нейтральные входные типы «рецепт под остаток ккал дня» (ТЗ §7.3 VK-4, M3).
 * :core:nutrition не знает про :core:catalog (зависимость каталога на nutrition
 * уже есть — цикл запрещён), поэтому родитель маппит
 * `ru.myfit.catalog.vv.VvRecipe` в [RecipeDraft] один раз на входе.
 */

/** Ингредиент рецепта в граммовках (grams=null — «4 шт.» и т.п., не в граммах). */
data class RecipeIngredientDraft(
    val name: String,
    val grams: Double?,
)

/** Рецепт-кандидат: name + ингредиенты + ккал на 100 г всего блюда. */
data class RecipeDraft(
    val id: Long,
    val name: String,
    val ingredients: List<RecipeIngredientDraft>,
    val kcal100g: Double?,
    val portions: Int = 1,
)

/** Продукт-кандидат для матчинга ингредиента (КБЖУ на 100 г). */
data class MatchableProduct(
    val ref: String,
    val name: String,
    val kcal100g: Double,
)

/** Ингредиент после матчинга: товар каталога или промах («уточнить»). */
data class ResolvedIngredient(
    val name: String,
    val grams: Double?,
    val matched: MatchableProduct?,
) {
    /** Оценка ккал ингредиента; null — нет граммовок или не сматчился. */
    val kcal: Double?
        get() = matched?.kcal100g?.let { kcal -> grams?.let { kcal * it / 100.0 } }
}

/** Вердикт гейта «остаток ккал дня» для рецепта. */
sealed interface RecipeVerdict {
    /** Предложить можно: [portionKcal] — оценка ккал порции (null — не считается). */
    data class Allowed(val recipe: RecipeDraft, val ingredients: List<ResolvedIngredient>, val portionKcal: Double?) : RecipeVerdict
    /** Отказ по-русски (остаток меньше порции / нет данных). */
    data class Denied(val recipe: RecipeDraft, val reasonRu: String) : RecipeVerdict
}

/**
 * Чистая логика рецепто-потока (M3, без LLM и сети):
 *  1) матчинг ингредиентов к продуктам каталога — эвристика вхождения
 *     подстроки в нижнем регистре (двусторонне: ингредиент⊆имя или имя⊆ингредиент,
 *     минимум [MIN_MATCH_LEN] символов против шума «соль/вода»);
 *  2) гейт «остаток ккал дня» (ТЗ §7.3 VK-4): оценка порции = ккал/100 г ×
 *     граммы всех ингредиентов / порции; при отсутствии ккал/100 г — сумма
 *     ккал сматченных ингредиентов на порцию; порция ≤ остаток → разрешить.
 */
object RecipeResolver {

    /**
     * Короткие ингредиенты-шум (соль, вода, лук, сахар) не матчим — слишком
     * много ложных hits; реальные ингредиенты («печень трески», «огурцы») — 5+.
     */
    const val MIN_MATCH_LEN = 5

    /** Матчинг: двустороннее вхождение подстроки в lower, первый кандидат побеждает. */
    fun matchProducts(
        ingredients: List<RecipeIngredientDraft>,
        products: List<MatchableProduct>,
    ): List<ResolvedIngredient> {
        val haystack = products.map { it to it.name.lowercase().trim() }
        return ingredients.map { ingredient ->
            val needle = ingredient.name.lowercase().trim()
            val hit = if (needle.length < MIN_MATCH_LEN) {
                null
            } else {
                haystack.firstOrNull { (_, hay) ->
                    hay.length >= MIN_MATCH_LEN &&
                        (hay.contains(needle) || needle.contains(hay))
                }?.first
            }
            ResolvedIngredient(ingredient.name, ingredient.grams, hit)
        }
    }

    /**
     * Гейт «остаток ккал дня»: сумма ккал порции ≤ [kcalRemainingOfDay] →
     * [RecipeVerdict.Allowed], иначе русский отказ. Без граммовок/ккал —
     * порция не считается: не выдумываем, отказ «не хватает данных» (честно
     * по доктрине «числа только из данных»).
     */
    fun gate(
        recipe: RecipeDraft,
        products: List<MatchableProduct>,
        kcalRemainingOfDay: Double,
    ): RecipeVerdict {
        val resolved = matchProducts(recipe.ingredients, products)
        val portions = recipe.portions.coerceAtLeast(1)

        val portionKcal: Double? = if (recipe.kcal100g != null) {
            val totalGrams = recipe.ingredients.mapNotNull { it.grams }.sum()
            if (totalGrams > 0) recipe.kcal100g * totalGrams / 100.0 / portions else null
        } else {
            resolved.mapNotNull { it.kcal }.sum().takeIf { it > 0.0 }?.div(portions)
        }

        if (portionKcal == null) {
            return RecipeVerdict.Denied(
                recipe,
                "Не хватает данных о калорийности — рецепт под остаток предложить нельзя",
            )
        }
        if (portionKcal > kcalRemainingOfDay) {
            return RecipeVerdict.Denied(
                recipe,
                "Порция ${portionKcal.toInt()} ккал — больше остатка дня " +
                    "${kcalRemainingOfDay.toInt()} ккал",
            )
        }
        return RecipeVerdict.Allowed(recipe, resolved, portionKcal)
    }
}
