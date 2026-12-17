package ru.myfit.catalog

import org.json.JSONArray
import ru.myfit.nutrition.SqlGateway
import java.io.InputStream

/**
 * Импортёр встроенного каталога (seed): JSON-массив объектов
 * {"name","category","kcal","protein","fat","carbs","gi","contraindications","allergens":[...]}
 * — не gzip, в отличие от дампа [DumpImporter].
 *
 * GTIN синтезируется стабильно: 'seed:' + категория + ':' + индекс в массиве
 * (0-based), поэтому повторный импорт того же файла апдейтит те же строки.
 * Основные поля идут в products (source='dump', external_id=gtin), доп. поля
 * (category/gi/contraindications/allergens) — в product_extra (INSERT OR REPLACE,
 * таблица-расширение V5). В products.category пишется канон ProductCategories.KEYS
 * (mapCategory), сырое значение JSON остаётся в product_extra.category.
 * Порог тот же, что у live-OFF/дампа: пустое имя или
 * kcal <= 0 → skipped. Одна транзакция BEGIN IMMEDIATE (прецедент DumpImporter).
 */
class CatalogSeedImporter(private val gateway: SqlGateway) {

    data class SeedReport(val inserted: Int, val skipped: Int)

    /**
     * Импорт JSON-массива целиком (UTF-8). Возвращает число вставленных/обновленных
     * и отброшенных элементов.
     */
    fun importJson(jsonStream: InputStream, nowMs: Long = System.currentTimeMillis()): SeedReport {
        val text = jsonStream.readBytes().toString(Charsets.UTF_8)
        val arr = JSONArray(text)
        var inserted = 0
        var skipped = 0
        gateway.exec("BEGIN IMMEDIATE")
        try {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i)
                // optString на JSON-null вернёт литерал "null" — имени/категории
                // это не подходит, читаем только не-NULL значения.
                val name = if (obj == null || obj.isNull("name")) "" else obj.optString("name", "").trim()
                val kcal = obj?.optDouble("kcal", Double.NaN) ?: Double.NaN
                // Порог (поправка 17.12): калорийность 0 допустима (вода/чай без
                // сахара); отбрасываем только мусор — отсутствие имени/числа, NaN.
                if (obj == null || name.isEmpty() || kcal.isNaN() || kcal < 0.0) {
                    skipped++
                    continue
                }
                val category = if (obj.isNull("category")) "" else obj.optString("category", "")
                val gtin = "seed:$category:$i"
                gateway.exec(
                    """
                    INSERT INTO products(gtin, source, external_id, name, brand, kcal_100g,
                        protein_100g, fat_100g, carb_100g, nutrition_per, category,
                        nutriscore, image_url, fetched_at)
                    VALUES (?,'dump',?,?,NULL,?,?,?,?,'100g',?,NULL,NULL,?)
                    ON CONFLICT(gtin) DO UPDATE SET
                        name=excluded.name, kcal_100g=excluded.kcal_100g,
                        protein_100g=excluded.protein_100g, fat_100g=excluded.fat_100g,
                        carb_100g=excluded.carb_100g, category=excluded.category,
                        fetched_at=excluded.fetched_at
                    """.trimIndent(),
                    listOf(
                        gtin, gtin, name,
                        kcal,
                        obj.optNullableDouble("protein"),
                        obj.optNullableDouble("fat"),
                        obj.optNullableDouble("carbs"),
                        mapCategory(category),
                        nowMs,
                    ),
                )
                // gi null → JSONObject.NULL → null (JSONObject.isNull ловит оба случая).
                val gi = if (obj.isNull("gi")) null else obj.optInt("gi")
                val allergens = obj.optJSONArray("allergens")
                val allergensCsv = if (allergens == null) {
                    null
                } else {
                    (0 until allergens.length()).joinToString(",") { allergens.optString(it, "") }
                }
                gateway.exec(
                    """
                    INSERT OR REPLACE INTO product_extra(gtin, category, gi, contraindications, allergens)
                    VALUES (?,?,?,?,?)
                    """.trimIndent(),
                    listOf(
                        gtin, category, gi,
                        if (obj.isNull("contraindications")) null else obj.optString("contraindications", ""),
                        allergensCsv?.ifEmpty { null },
                    ),
                )
                inserted++
            }
            gateway.exec("COMMIT")
        } catch (e: Exception) {
            runCatching { gateway.exec("ROLLBACK") }
            throw e
        }
        return SeedReport(inserted, skipped)
    }

    /** Число или null: отсутствие ключа и JSONObject.NULL трактуются одинаково. */
    private fun org.json.JSONObject.optNullableDouble(key: String): Double? =
        if (isNull(key)) null else optDouble(key, Double.NaN).takeUnless { it.isNaN() }

    /**
     * Сырое значение category из seed-JSON → канонический ключ ProductCategories.KEYS
     * для products.category: poultry сворачивается в meat, grains — в grocery,
     * drinks — в beverages; остальные seed-значения уже каноничны. Неизвестное
     * значение сохраняем как есть (колонка nullable, фильтр UI сам отбросит).
     */
    private fun mapCategory(raw: String): String = when (raw) {
        "meat" -> "meat"
        "poultry" -> "meat"
        "fish" -> "fish"
        "grains" -> "grocery"
        "vegetables" -> "vegetables"
        "fruits" -> "fruits"
        "drinks" -> "beverages"
        else -> raw
    }
}
