package ru.myfit.model

/**
 * КБЖУ на 100 г (или на порцию — см. [nutritionPer]). Чистые числа, без Android.
 * Калорийность — ккал; макросы — граммы.
 */
data class Nutriments(
    val kcal100g: Double,
    val protein100g: Double = 0.0,
    val fat100g: Double = 0.0,
    val carb100g: Double = 0.0,
    val sugars100g: Double? = null,
    val satFat100g: Double? = null,
    val nutritionPer: String = "100g", // '100g' | 'serving' (ТЗ §4.1)
    val servingG: Double? = null,
) {
    /** Пересчёт на произвольную граммовку (пропорция от базы). */
    fun forGrams(grams: Double): NutrimentsScaled = NutrimentsScaled(
        kcal = kcal100g * grams / 100.0,
        proteinG = protein100g * grams / 100.0,
        fatG = fat100g * grams / 100.0,
        carbG = carb100g * grams / 100.0,
    )
}

/** КБЖУ, посчитанные на конкретную граммовку (снапшот в food_entries). */
data class NutrimentsScaled(
    val kcal: Double,
    val proteinG: Double,
    val fatG: Double,
    val carbG: Double,
)

/** Ссылка на товар в каскаде источников (ТЗ §4.3 product_ref: 'off:…' | 'vv:…' | 'dump:…' | 'usr:…'). */
@JvmInline
value class ProductRef(val raw: String) {
    val source: String get() = raw.substringBefore(':', "")
    val externalId: String get() = raw.substringAfter(':', "")

    companion object {
        val SOURCES = setOf("off", "vv", "dump", "usr")
        fun of(source: String, externalId: String): ProductRef {
            require(source in SOURCES) { "неизвестный источник товара: $source" }
            return ProductRef("$source:$externalId")
        }
    }
}

/**
 * Справочный товар каталога (строка таблицы products, ТЗ §4.1).
 * Пользовательские товары — отдельная таблица user_products (§4.2), не смешивать (ODbL).
 */
data class Product(
    val id: Long? = null,
    val gtin: String?,
    val source: String, // 'dump' | 'off' | 'vv'
    val externalId: String?,
    val name: String,
    val brand: String? = null,
    val nutriments: Nutriments,
    val nutriscore: String? = null,
    val imageUrl: String? = null,
    val sourceUpdatedT: Long? = null,
    val fetchedAt: Long,
    // Встроенный каталог (поправки владельца 17.12): категория для иконки,
    // гликемический индекс (NULL — не определён), противопоказания (RU-фраза),
    // список аллергенов. Для OFF/vv-строк — NULL/пусто, если слой расширения
    // молчит.
    val category: String? = null,
    val gi: Int? = null,
    val contraindications: String? = null,
    val allergens: List<String> = emptyList(),
)

/**
 * Запись дневника (строка food_entries, ТЗ §4.5). КБЖУ — снапшот на момент
 * внесения: правки каталога не переписывают историю. deletedAt != null — soft delete.
 */
data class FoodEntry(
    val id: Long? = null,
    val day: String, // 'YYYY-MM-DD' локальной даты
    val mealType: MealType,
    val productRef: String,
    val productName: String,
    val grams: Double,
    val kcal: Double,
    val proteinG: Double,
    val fatG: Double,
    val carbG: Double,
    val per100gSnapshot: Double = 100.0,
    val createdAt: Long,
    val deletedAt: Long? = null,
)
