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

    /**
     * Третья ступень каскада (правка владельца 19.12): когда КБЖУ-источники
     * (локальный срез, OFF) код не знают, ищем хотя бы НАЗВАНИЕ во внешних
     * справочниках (barcode-list.ru). Товар без калорийности не создаём —
     * название подсказываем в ручную форму. Ошибки источника гасим: он не
     * должен рвать каскад.
     */
    fun nameOnlyByCode(code: String): String? =
        runCatching { BarcodeListRu.nameByCode(code) }.getOrNull()

    /**
     * Ручной поиск по тексту (поправки владельца 17.12): user_products →
     * products_fts (ранг: совпадение с НАЧАЛА слова выше, затем подстрока) с
     * LEFT JOIN product_extra (ГИ/противопоказания/аллергены). LIKE — запасная
     * линия, если FTS-выражение отклонено (спецсимволы кавычек).
     */
    fun searchLocal(text: String, limit: Int = 24): List<Product> {
        val q = text.trim()
        if (q.isEmpty()) return emptyList()
        val userRows = gateway.query(
            """
            SELECT id, gtin, name, brand, kcal_100g, protein_100g, fat_100g, carb_100g,
                   nutrition_per, serving_g
            FROM user_products WHERE name LIKE ?
            LIMIT ?
            """.trimIndent(),
            listOf(likePattern(q), limit),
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
        val catalogRows = ftsRows(q, limit).ifEmpty { likeRows(q, limit) }
        return userRows + catalogRows
    }

    /** LIKE-шаблон: проценты/подчёркивания ввода гасятся (прежняя защита). */
    private fun likePattern(q: String) = "%${q.replace("%", "").replace("_", "")}%"

    /**
     * FTS4-выдача с ранжированием (поправки 17.12, приоритет «начало слова»):
     * каждый вводный токен получает и точное, и префиксное вхождение, а
     * ORDER BY поднимает выше строки, где запрос совпадает с началом имени или
     * слова имени. SELECT-столбцы идентичны [likeRows].
     */
    private fun ftsRows(q: String, limit: Int): List<Product> {
        val tokens = q.split(" ").map { it.trim() }
            .filter { it.isNotEmpty() && it.all { ch -> ch.isLetterOrDigit() } }
        if (tokens.isEmpty()) return emptyList()
        val match = tokens.joinToString(" AND ") { "\"$it\"* OR \"$it\"" }
        val like = likePattern(q)
        return try {
            gateway.query(
                """
                SELECT p.gtin, p.source, p.name, p.brand, p.kcal_100g, p.protein_100g,
                       p.fat_100g, p.carb_100g, p.nutrition_per, p.serving_g, p.image_url,
                       p.category, e.gi, e.contraindications, e.allergens
                FROM products_fts f
                JOIN products p ON p.id = f.docid
                LEFT JOIN product_extra e ON e.gtin = p.gtin
                WHERE products_fts MATCH ?
                  AND (p.name LIKE ? OR products_fts MATCH ?)
                ORDER BY
                  CASE WHEN p.name LIKE ? THEN 0
                       WHEN p.name LIKE ? THEN 1
                       WHEN p.brand LIKE ? THEN 2
                       ELSE 3 END,
                  length(p.name)
                LIMIT ?
                """.trimIndent(),
                listOf(
                    match, like, match,
                    // «Гречка» → «гречка%» (начало имени) / «% гречка%» (начало слова).
                    q.lowercase() + "%", "% " + q.lowercase() + "%", q.lowercase() + "%",
                    limit,
                ),
            ).map { row -> catalogProduct(row) }
        } catch (_: Exception) {
            emptyList() // синтаксис FTS отклонён — вызывающий уйдёт на LIKE
        }
    }

    /** Запасная строка: обычный LIKE по products (без FTS-ранга). */
    private fun likeRows(q: String, limit: Int): List<Product> =
        gateway.query(
            """
            SELECT p.gtin, p.source, p.name, p.brand, p.kcal_100g, p.protein_100g,
                   p.fat_100g, p.carb_100g, p.nutrition_per, p.serving_g, p.image_url,
                   p.category, e.gi, e.contraindications, e.allergens
            FROM products p
            LEFT JOIN product_extra e ON e.gtin = p.gtin
            WHERE p.name LIKE ? ORDER BY CASE WHEN p.name LIKE ? THEN 0 ELSE 1 END,
                  length(p.name) LIMIT ?
            """.trimIndent(),
            listOf(likePattern(q), q.lowercase() + "%", limit),
        ).map { row -> catalogProduct(row) }

    /** Строка SELECT-каталога (15 колонок, порядок ftsRows/likeRows) → Product. */
    private fun catalogProduct(row: List<Any?>): Product = Product(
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
        category = row[11] as String?,
        gi = (row[12] as Number?)?.toInt(),
        contraindications = (row[13] as String?)?.takeIf { it.isNotBlank() },
        allergens = (row[14] as String?)?.split(',')?.map { it.trim() }
            ?.filter { it.isNotEmpty() } ?: emptyList(),
    )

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
            SELECT p.id, p.source, p.external_id, p.name, p.brand, p.kcal_100g, p.protein_100g,
                   p.fat_100g, p.carb_100g, p.sugars_100g, p.sat_fat_100g, p.nutrition_per,
                   p.serving_g, p.nutriscore, p.image_url, p.source_updated_t, p.fetched_at,
                   p.category, e.gi, e.contraindications, e.allergens
            FROM products p
            LEFT JOIN product_extra e ON e.gtin = p.gtin
            WHERE p.gtin=? LIMIT 1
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
                category = row[17] as String?,
                gi = (row[18] as Number?)?.toInt(),
                contraindications = (row[19] as String?)?.takeIf { it.isNotBlank() },
                allergens = (row[20] as String?)?.split(',')?.map { it.trim() }
                    ?.filter { it.isNotEmpty() } ?: emptyList(),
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
