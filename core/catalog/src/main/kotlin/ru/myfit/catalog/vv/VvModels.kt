package ru.myfit.catalog.vv

/**
 * Модели ВкусВилл-слоя (ТЗ §6.3, M3). Типизированные обёртки над ответами
 * MCP-тулов; неизвестные поля выдачи игнорируются толерантным org.json-парсингом,
 * ошибки — [VvError] с русским сообщением ([VvResult.Fail]).
 */

/** Ошибка ВкусВилл-слоя: [message] всегда по-русски и безопасен для UI. */
data class VvError(val message: String)

/** Результат вызова ВкусВилл-тула: значение или русская ошибка. */
sealed interface VvResult<out T> {
    data class Ok<T>(val value: T) : VvResult<T>
    data class Fail(val error: VvError) : VvResult<Nothing>

    companion object {
        fun <T> ok(value: T): VvResult<T> = Ok(value)
        fun fail(message: String): VvResult<Nothing> = Fail(VvError(message))
    }
}

/** Значение или null (ошибка проглатывается — для «украшающих» вызовов). */
fun <T> VvResult<T>.valueOrNull(): T? = (this as? VvResult.Ok)?.value

/** Текст ошибки или null (для плашки «не получилось» в UI). */
fun <T> VvResult<T>.errorOrNull(): VvError? = (this as? VvResult.Fail)?.error

/**
 * Товар каталога ВкусВилла (М3). КБЖУ — на 100 г из текстового `properties`
 * (формат «белки X г, жиры Y г, углеводы Z г; N ккал», ТЗ §6.3); при отсутствии
 * блока КБЖУ поля равны null — потребитель обязан это учитывать.
 */
data class VvProduct(
    val id: Int,
    val name: String,
    val brand: String? = null,
    val priceRub: Int? = null,
    val kcal100g: Double? = null,
    val protein100g: Double? = null,
    val fat100g: Double? = null,
    val carb100g: Double? = null,
    val imageUrl: String? = null,
    val pageUrl: String? = null,
)

/** Ингредиент рецепта ВкусВилла: [grams] — только если quantity в граммах. */
data class VvRecipeIngredient(
    val name: String,
    val quantity: String,
    val grams: Double? = null,
    /** Строковые id товаров ВкусВилла из выдачи (картинка «чем заменить»). */
    val productIds: List<String> = emptyList(),
)

/** Рецепт из `vkusvill_recipes` (ТЗ §7.3 «рецепт под остаток ккал дня», M3). */
data class VvRecipe(
    val id: Long,
    val name: String,
    val ingredients: List<VvRecipeIngredient> = emptyList(),
    val portions: Int = 1,
    /** Пищевая ценность на 100 г (блок `nutritional`), если сервер отдал. */
    val kcal100g: Double? = null,
    val protein100g: Double? = null,
    val fat100g: Double? = null,
    val carb100g: Double? = null,
    val imageUrl: String? = null,
    val pageUrl: String? = null,
)

/** Позиция корзины `vkusvill_cart_link_create` (ТЗ §6.3: до 100 позиций). */
data class VvCartItem(
    val id: Int,
    /** Количество (серверная схема q: 0.01…40). */
    val qty: Double,
)
