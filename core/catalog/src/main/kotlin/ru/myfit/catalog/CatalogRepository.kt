package ru.myfit.catalog

import ru.myfit.model.Nutriments
import ru.myfit.model.Product
import ru.myfit.nutrition.SqlGateway

/**
 * Агрегатор-каскад товаров (ТЗ §3.3/§5.3, M2-часть): user_products → products
 * (локальный срез) → off_cache → OFF REST. ВВ-MCP — M3 (слот в каскаде
 * зафиксирован порядком, здесь не вызывается).
 */
class CatalogRepository(
    private val gateway: SqlGateway,
    private val off: OffRepository = OffRepository(gateway),
) {

    /** Каскад по коду: локальные таблицы → off_cache → сеть. null — MISS. */
    fun lookupCode(normalized: String, rawScanned: String = normalized): Product? {
        userByGtin(normalized)?.let { return it }
        productByGtin(normalized)?.let { return it }
        val p = try {
            off.byNormalizedCode(normalized, rawScanned)
        } catch (e: java.io.IOException) {
            throw e // сеть/429 — экран покажет статус, не проглатываем
        } ?: return null
        return off.storeAsProduct(p)
    }

    /** Ручной поиск по тексту: локальный срез (user_products → products LIKE). */
    fun searchLocal(text: String, limit: Int = 24): List<Product> {
        val q = text.trim()
        if (q.isEmpty()) return emptyList()
        val like = "%${q.replace("%", "").replace("_", "")}%"
        val userRows = gateway.query(
            """
            SELECT id, gtin, name, brand, kcal_100g, protein_100g, fat_100g, carb_100g,
                   nutrition_per, serving_g
            FROM user_products WHERE name LIKE ?
            LIMIT ?
            """.trimIndent(),
            listOf(like, limit),
        ).map { row ->
            Product(
                id = (row[0] as Number).toLong(),
                gtin = row[1] as String?,
                source = "usr",
                externalId = (row[0] as Number).toString(),
                name = row[2] as String,
                brand = row[3] as String?,
                nutriments = Nutriments(
                    kcal100g = (row[4] as Number).toDouble(),
                    protein100g = (row[5] as Number).toDouble(),
                    fat100g = (row[6] as Number).toDouble(),
                    carb100g = (row[7] as Number).toDouble(),
                    nutritionPer = row[8] as String,
                    servingG = (row[9] as Number?)?.toDouble(),
                ),
                // user_products картинки не хранят (схема §4.2) —imageUrl null;
                // прежняя выборка image_url валила весь LIKE-запрос (14.12 finding).
                imageUrl = null,
                fetchedAt = 0L,
            )
        }
        val catalogRows = gateway.query(
            """
            SELECT gtin, source, name, brand, kcal_100g, protein_100g, fat_100g, carb_100g,
                   nutrition_per, serving_g, image_url
            FROM products WHERE name LIKE ? LIMIT ?
            """.trimIndent(),
            listOf(like, limit),
        ).map { row ->
            Product(
                id = null,
                gtin = row[0] as String?,
                source = row[1] as String,
                externalId = row[0] as String?,
                name = row[2] as String,
                brand = row[3] as String?,
                nutriments = Nutriments(
                    kcal100g = (row[4] as Number).toDouble(),
                    protein100g = (row[5] as Number).toDouble(),
                    fat100g = (row[6] as Number).toDouble(),
                    carb100g = (row[7] as Number).toDouble(),
                    nutritionPer = row[8] as String,
                    servingG = (row[9] as Number?)?.toDouble(),
                ),
                imageUrl = row[10] as String?,
                fetchedAt = 0L,
            )
        }
        return userRows + catalogRows
    }

    /** product_ref для food_entries (ТЗ §4.3): usr:<id> | <source>:<gtin>. */
    fun refFor(p: Product): String =
        if (p.source == "usr") "usr:${p.externalId}"
        else p.gtin?.let { "${p.source}:$it" } ?: "dump:${p.name}"

    private fun userByGtin(gtin: String): Product? =
        gateway.query(
            """
            SELECT id, name, brand, kcal_100g, protein_100g, fat_100g, carb_100g,
                   nutrition_per, serving_g
            FROM user_products WHERE gtin=? LIMIT 1
            """.trimIndent(),
            listOf(gtin),
        ).firstOrNull()?.let { row ->
            Product(
                id = (row[0] as Number).toLong(),
                gtin = gtin,
                // user_products — пользовательский слой; ref на call site = usr:<id>.
                source = "usr",
                externalId = (row[0] as Number).toString(),
                name = row[1] as String,
                brand = row[2] as String?,
                nutriments = Nutriments(
                    kcal100g = (row[3] as Number).toDouble(),
                    protein100g = (row[4] as Number).toDouble(),
                    fat100g = (row[5] as Number).toDouble(),
                    carb100g = (row[6] as Number).toDouble(),
                    nutritionPer = row[7] as String,
                    servingG = (row[8] as Number?)?.toDouble(),
                ),
                fetchedAt = 0L,
            )
        }

    private fun productByGtin(gtin: String): Product? =
        gateway.query(
            """
            SELECT id, source, external_id, name, brand, kcal_100g, protein_100g,
                   fat_100g, carb_100g, sugars_100g, sat_fat_100g, nutrition_per,
                   serving_g, nutriscore, image_url, source_updated_t, fetched_at
            FROM products WHERE gtin=? LIMIT 1
            """.trimIndent(),
            listOf(gtin),
        ).firstOrNull()?.let { row ->
            Product(
                id = (row[0] as Number).toLong(),
                gtin = gtin,
                source = row[1] as String,
                externalId = row[2] as String?,
                name = row[3] as String,
                brand = row[4] as String?,
                nutriments = Nutriments(
                    kcal100g = (row[5] as Number).toDouble(),
                    protein100g = (row[6] as Number).toDouble(),
                    fat100g = (row[7] as Number).toDouble(),
                    carb100g = (row[8] as Number).toDouble(),
                    sugars100g = (row[9] as Number?)?.toDouble(),
                    satFat100g = (row[10] as Number?)?.toDouble(),
                    nutritionPer = row[11] as String,
                    servingG = (row[12] as Number?)?.toDouble(),
                ),
                nutriscore = row[13] as String?,
                imageUrl = row[14] as String?,
                sourceUpdatedT = (row[15] as Number?)?.toLong(),
                fetchedAt = (row[16] as Number).toLong(),
            )
        }

    companion object {
        /**
         * TEXT-поиск OFF v2 (ТЗ §5.3: только v2, search-as-you-type запрещён —
         * debounce ≥1.5 с делает UI). page_size=24. Пусто по сети — не ошибка,
         * просто пустая выдача (UI покажет офлайн-строку при offline).
         */
        const val SEARCH_FIELDS = "code,product_name,brands,nutriscore_grade,nutriments," +
            "serving_quantity,serving_size,image_front_url,image_400x400_url,image_url,last_modified_t"
    }
}

/**
 * Очередь MISS-кодов (scan_miss_queue, ТЗ §4.14): после 3 MISS подряд код
 * ставят сюда; «Заполнить позже» не блокирует скан. Заполнение — filled=1.
 */
class MissQueue(private val gateway: SqlGateway) {

    fun enqueue(code: String, gtinNorm: String? = code, nowMs: Long = System.currentTimeMillis()) {
        gateway.exec(
            """
            INSERT INTO scan_miss_queue(code, gtin_norm, scanned_at, filled)
            VALUES (?,?,?,0)
            ON CONFLICT(code) DO UPDATE SET scanned_at=excluded.scanned_at, filled=0
            """.trimIndent(),
            listOf(code, gtinNorm, nowMs),
        )
    }

    fun unfilled(limit: Int = 100): List<MissItem> =
        gateway.query(
            "SELECT code, gtin_norm, scanned_at FROM scan_miss_queue WHERE filled=0 " +
                "ORDER BY scanned_at DESC LIMIT ?",
            listOf(limit),
        ).map { row ->
            MissItem(row[0] as String, row[1] as String?, (row[2] as Number).toLong())
        }

    fun markFilled(code: String) {
        gateway.exec("UPDATE scan_miss_queue SET filled=1 WHERE code=?", listOf(code))
    }

    data class MissItem(val code: String, val gtinNorm: String?, val scannedAt: Long)
}

/**
 * Создание пользовательских товаров (user_products, ОДбL-изоляция §4.2):
 * ручной ввод и будущий label-LLM (M5). portion_unit/portion_g — колонки v1.1.
 */
class UserProductsRepo(private val gateway: SqlGateway) {

    fun create(
        name: String,
        kcal100g: Double,
        protein100g: Double = 0.0,
        fat100g: Double = 0.0,
        carb100g: Double = 0.0,
        gtin: String? = null,
        brand: String? = null,
        servingG: Double? = null,
        portionUnit: String? = null,
        portionG: Double? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): Long {
        require(kcal100g > 0) { "Калорийность должна быть больше нуля" }
        gateway.exec(
            """
            INSERT INTO user_products(gtin, name, brand, kcal_100g, protein_100g, fat_100g,
                carb_100g, nutrition_per, serving_g, portion_unit, portion_g,
                created_at, updated_at)
            VALUES (?,?,?,?,?,?,?,'100g',?,?,?,?,?)
            """.trimIndent(),
            listOf(
                gtin?.takeIf { it.isNotBlank() }, name, brand?.takeIf { it.isNotBlank() },
                kcal100g, protein100g, fat100g, carb100g, servingG, portionUnit, portionG,
                nowMs, nowMs,
            ),
        )
        return gateway.lastInsertRowId()
    }

    /** ref для food_entries.product_ref (ТЗ §4.2: usr:<id>). */
    fun ref(id: Long): String = "usr:$id"
}
