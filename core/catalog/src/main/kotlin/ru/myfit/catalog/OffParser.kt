package ru.myfit.catalog

import org.json.JSONObject
import ru.myfit.model.Nutriments

/**
 * Разобранный ответ OFF v2 (product) — только то, что кладём в каталог.
 * Парсер изолирует миграцию v2→v3 (ТЗ §6.4): смена версии API — здесь.
 */
data class OffProduct(
    val code: String,
    val name: String,
    val brand: String?,
    val nutriments: Nutriments,
    val nutriscore: String?,
    val imageUrl: String?,
    val lastModifiedT: Long?,
)

/**
 * Парсер JSON-ответа OFF (ТЗ §6.4):
 *  - калорийность: `energy-kcal_100g`, фолбэк `energy-kj_100g / 4.184`;
 *    НЕТ калорийности → товар НЕ кладём в каталог (порог заморожен);
 *  - `serving_quantity` (число, г) предпочесть текстовому `serving_size`;
 *  - status 0 («product not found») → null (это приглашение добавить, не ошибка).
 */
object OffParser {

    /** Поля read-v2 (ТЗ §6.4 fields=; v3 search не реализован — read остаётся v2). */
    const val FIELDS = "code,product_name,brands,nutriscore_grade,nutriments," +
        "serving_quantity,serving_size,image_front_url,image_400x400_url,image_url,last_modified_t"

    /** Ответ целиком: product-объект или null (status!=1 / нет калорийности / мусор). */
    fun parseProductResponse(body: String): OffProduct? {
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return null
        if (root.optInt("status", 0) != 1) return null
        val product = root.optJSONObject("product") ?: return null
        return parseProductObject(product)
    }

    /**
     * Slim-объект товара (тот же разрез полей; JSONL-дампы содержат его
     * верхнеуровнево — переиспользуется DumpImporter).
     */
    fun parseProductObject(o: JSONObject): OffProduct? {
        val code = o.optString("code").takeIf { it.isNotBlank() } ?: return null
        val name = o.optString("product_name").takeIf { it.isNotBlank() }
            ?: o.optString("product_name_ru").takeIf { it.isNotBlank() }
            ?: return null
        val nutriments = o.optJSONObject("nutriments") ?: return null

        val kcal = nutriments.optDoubleOrNull("energy-kcal_100g")
            ?: nutriments.optDoubleOrNull("energy-kj_100g")?.let { it / 4.184 }
        // Порог каталога: без калорийности не кладём (ТЗ §6.4).
        if (kcal == null || kcal.isNaN() || kcal <= 0.0 || kcal > 950.0) return null

        val serving = nutrimentsProductServing(o)
        return OffProduct(
            code = code,
            name = name,
            brand = o.optString("brands").takeIf { it.isNotBlank() },
            nutriments = Nutriments(
                kcal100g = kcal,
                protein100g = nutriments.optDoubleOrNull("proteins_100g") ?: 0.0,
                fat100g = nutriments.optDoubleOrNull("fat_100g") ?: 0.0,
                carb100g = nutriments.optDoubleOrNull("carbohydrates_100g") ?: 0.0,
                sugars100g = nutriments.optDoubleOrNull("sugars_100g"),
                satFat100g = nutriments.optDoubleOrNull("saturated-fat_100g"),
                nutritionPer = "100g",
                servingG = serving,
            ),
            nutriscore = o.optString("nutriscore_grade").lowercase()
                .takeIf { it.length == 1 && it[0] in 'a'..'e' },
            imageUrl = o.optString("image_front_url").takeIf { it.isNotBlank() }
                ?: o.optString("image_400x400_url").takeIf { it.isNotBlank() }
                ?: o.optString("image_url").takeIf { it.isNotBlank() },
            lastModifiedT = nutrimentsLastModified(o),
        )
    }

    /** serving_quantity (число, г) > разбор числа из serving_size. */
    private fun nutrimentsProductServing(o: JSONObject): Double? {
        o.opt("serving_quantity")?.let { raw ->
            val d = when (raw) {
                is Number -> raw.toDouble()
                is String -> raw.trim().toDoubleOrNull()
                else -> null
            }
            if (d != null && d > 0.0 && d <= 5000.0) return d
        }
        val size = o.optString("serving_size")
        if (size.isNotBlank()) {
            val m = Regex("^\\s*(\\d+(?:[.,]\\d+)?)").find(size)
            val d = m?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull()
            if (d != null && d > 0.0 && d <= 5000.0) return d
        }
        return null
    }

    private fun nutrimentsLastModified(o: JSONObject): Long? =
        (o.opt("last_modified_t") as? Number)?.toLong()

    /** JSON может отдавать числа строками; null/битое → null. */
    private fun JSONObject.optDoubleOrNull(key: String): Double? {
        if (!has(key) || isNull(key)) return null
        return when (val v = opt(key)) {
            is Number -> v.toDouble().takeIf { !it.isNaN() && !it.isInfinite() }
            is String -> v.trim().toDoubleOrNull()
            else -> null
        }
    }
}
