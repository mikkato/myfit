package ru.myfit.catalog

import ru.myfit.model.Product

/**
 * Правило override (ТЗ §8.2, v1.1 A-M5): «моя запись важнее OFF/дампа».
 * Чистая функция — точки чтения (карточка, скан, план) выбирают победителя
 * здесь; удаление пользовательской строки возвращает справочные данные
 * (ветка `user == null`).
 */

/** Результат выбора: победивший товар + флаг «пользовательский перекрывает справочный». */
data class PickedProduct(
    val product: Product?,
    val overridden: Boolean,
) {
    /** Есть ли вообще товар (обе ветки пусты — MISS). */
    val found: Boolean get() = product != null
}

/**
 * При наличии пользовательского товара с непустым `gtin` (тот же gtin_norm —
 * совпадение гарантирует вызывающий, доставая строку по этому коду) карточка/
 * каскад приоритетно отдаёт [userProductOrNull]; иначе — [productFromOff]
 * (products/off_cache/REST — для функции без разницы, она просто «не-usr»).
 *
 * `overridden == true` — победил пользовательский И под ним есть справочный:
 * UI показывает бейдж [OVERRIDE_BADGE] (ТЗ §8.2 «мой товар (переопределён)»).
 */
fun pickPriority(productFromOff: Product?, userProductOrNull: Product?): PickedProduct {
    val user = userProductOrNull
    val userWins = user != null && user.source == USER_SOURCE && !user.gtin.isNullOrBlank()
    return if (userWins) {
        PickedProduct(product = user, overridden = productFromOff != null)
    } else {
        PickedProduct(product = productFromOff, overridden = false)
    }
}

/** Текст бейджа переопределения (UI-DOC §8.5, ТЗ §8.2). */
const val OVERRIDE_BADGE: String = "мой товар (переопределён)"

/** Источник пользовательских строк в Product-представлении каскада. */
const val USER_SOURCE: String = "usr"
