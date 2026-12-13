package ru.myfit.nutrition.llm

/**
 * Разрешённый продукт для плана через BYO-LLM (ТЗ §7.3 myfit_meal_plan,
 * независимый от ВкусВилл путь M5-подготовки). Родитель маппит записи дневника
 * (`FoodEntry`) или продукты каталога в этот нейтральный тип — модуль llm
 * ничего не знает ни о БД, ни о каталоге (тот же принцип, что RecipeDraft
 * в RecipeResolver).
 *
 * КБЖУ на 100 г — из данных пользователя; LLM оперирует только [id] и [name],
 * числа для итогов система пересчитывает сама ([kcalFor]) и не верит kcal_est
 * из ответа модели.
 */
data class MealPlanRecord(
    val id: Int,
    val name: String,
    val kcal100g: Double,
    val protein100g: Double = 0.0,
    val fat100g: Double = 0.0,
    val carb100g: Double = 0.0,
) {
    /** Ккал порции [grams] из данных записи (единственный источник правды). */
    fun kcalFor(grams: Double): Double = kcal100g * grams / 100.0
}
