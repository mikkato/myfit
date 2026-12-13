package ru.myfit.data

/**
 * Строка таблицы user_products (ТЗ §4.2, v1.1: portion_unit/portion_g/
 * off_push_status). КБЖУ на 100 г; nutrition_per '100g' | 'serving'.
 */
data class UserProduct(
    val id: Long,
    val gtin: String?,
    val name: String,
    val brand: String?,
    val kcal100g: Double,
    val protein100g: Double,
    val fat100g: Double,
    val carb100g: Double,
    val sugars100g: Double?,
    val satFat100g: Double?,
    val nutritionPer: String,
    val servingG: Double?,
    val offPushStatus: String?,
    val portionUnit: String?,
    val portionG: Double?,
    val createdAt: Long,
    val updatedAt: Long,
)

/**
 * CRUD пользовательских товаров (user_products, ТЗ §4.2/§9.1.5 «Мои товары»):
 * список с поиском по имени (LIKE) и сортировкой по имени, чтение по gtin для
 * override-правила (§8.2), создание/правка/копирование/удаление.
 *
 * off_push_status: 'pending' выставляется при каждом создании/правке —
 * реальный пуш в OFF делает очередь write_queue в M5 (здесь только статус).
 *
 * Pattern-двойник SqlGateway — см. ProfileRepository.kt (свой тип на модуль).
 */
class UserProductsRepository(private val gateway: SqlGateway) {

    /**
     * Список «Мои товары»: пустой [query] — все товары; непустой — подстрочный
     * поиск по имени без учёта регистра. LIKE в SQLite регистронезависим только
     * для ASCII (Catalonia-грабли: «творог» не ловит «Творог»), а схема v1.1
     * не даёт search-колонки — поэтому LIKE-паттерн вырезается из запроса
     * (спец-символы % и _ — литералы, паттерн CatalogRepository.searchLocal)
     * и фильтр делает в памяти по КАНОНИЧЕСКОЙ сортировке name; list ограничен
     * [limit] строк — масштаб «Моих товаров» на телефоне это допускает.
     * Сортировка — по имени без учёта регистра (NOCASE в SQLite тоже ASCII-only,
     * поэтому порядок добивается в Kotlin).
     */
    fun list(query: String = "", limit: Int = 500): List<UserProduct> {
        val q = query.trim().replace("%", "").replace("_", "")
        val rows = gateway.query(SELECT_ALL + " ORDER BY name COLLATE NOCASE", emptyList())
        val all = rows.map(::rowToProduct)
        val filtered = if (q.isEmpty()) {
            all
        } else {
            all.filter { it.name.contains(q, ignoreCase = true) }
        }
        return filtered.sortedBy { it.name.lowercase() }.take(limit)
    }

    fun get(id: Long): UserProduct? =
        gateway.query(SELECT_ALL + " WHERE id = ?", listOf(id))
            .firstOrNull()?.let(::rowToProduct)

    /** Строка override-правила §8.2: пользовательский товар с этим gtin (или null). */
    fun getByGtin(gtin: String): UserProduct? =
        gateway.query(SELECT_ALL + " WHERE gtin = ? LIMIT 1", listOf(gtin))
            .firstOrNull()?.let(::rowToProduct)

    /** Создание; возвращает id. Пустая gtin/brand пишутся как NULL (уникальный частичный индекс). */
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
        require(name.isNotBlank()) { "Название товара не может быть пустым" }
        require(kcal100g > 0) { "Калорийность должна быть больше нуля" }
        gateway.exec(
            """
            INSERT INTO user_products(
                gtin, name, brand, kcal_100g, protein_100g, fat_100g, carb_100g,
                nutrition_per, serving_g, off_push_status, portion_unit, portion_g,
                created_at, updated_at
            ) VALUES (?,?,?,?,?,?,?,'100g',?,'pending',?,?,?,?)
            """.trimIndent(),
            listOf(
                gtin?.takeIf { it.isNotBlank() }, name.trim(), brand?.takeIf { it.isNotBlank() },
                kcal100g, protein100g, fat100g, carb100g, servingG,
                portionUnit, portionG, nowMs, nowMs,
            ),
        )
        // last_insert_rowid(): копия SqlGateway в :core:data метода не имеет
        // (см. ProfileRepository.kt) — читаем напрямую, как default-реализация nutrition.
        return (gateway.query("SELECT last_insert_rowid()").first().first() as Number).toLong()
    }

    /** Правка существующего товара; off_push_status сбрасывается в 'pending' (M5). */
    fun update(
        id: Long,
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
    ) {
        require(name.isNotBlank()) { "Название товара не может быть пустым" }
        require(kcal100g > 0) { "Калорийность должна быть больше нуля" }
        gateway.exec(
            """
            UPDATE user_products SET
                gtin = ?, name = ?, brand = ?, kcal_100g = ?, protein_100g = ?,
                fat_100g = ?, carb_100g = ?, serving_g = ?, off_push_status = 'pending',
                portion_unit = ?, portion_g = ?, updated_at = ?
            WHERE id = ?
            """.trimIndent(),
            listOf(
                gtin?.takeIf { it.isNotBlank() }, name.trim(), brand?.takeIf { it.isNotBlank() },
                kcal100g, protein100g, fat100g, carb100g, servingG,
                portionUnit, portionG, nowMs, id,
            ),
        )
    }

    /** Копия товара («Копировать» в «Мои товары», UI-DOC §8.5); новый id, created/updated = now. */
    fun duplicate(id: Long, nowMs: Long = System.currentTimeMillis()): Long {
        val src = get(id) ?: error("Товар не найден")
        return create(
            name = src.name,
            kcal100g = src.kcal100g,
            protein100g = src.protein100g,
            fat100g = src.fat100g,
            carb100g = src.carb100g,
            // Копия — без gtin: уникальный индекс не пустых gtin не допускает дублей,
            // а «копия для правки» по смыслу это новый товар.
            gtin = null,
            brand = src.brand,
            servingG = src.servingG,
            portionUnit = src.portionUnit,
            portionG = src.portionG,
            nowMs = nowMs,
        )
    }

    /** Удаление (undo override-правила §8.2: карточка вернёт справочные данные). */
    fun delete(id: Long) {
        gateway.exec("DELETE FROM user_products WHERE id = ?", listOf(id))
    }

    /** product_ref для food_entries (ТЗ §4.2: usr:<id>). */
    fun ref(id: Long): String = "usr:$id"

    private fun rowToProduct(r: List<Any?>): UserProduct = UserProduct(
        id = (r[0] as Number).toLong(),
        gtin = r[1] as String?,
        name = r[2] as String,
        brand = r[3] as String?,
        kcal100g = (r[4] as Number).toDouble(),
        protein100g = (r[5] as Number).toDouble(),
        fat100g = (r[6] as Number).toDouble(),
        carb100g = (r[7] as Number).toDouble(),
        sugars100g = (r[8] as Number?)?.toDouble(),
        satFat100g = (r[9] as Number?)?.toDouble(),
        nutritionPer = r[10] as String,
        servingG = (r[11] as Number?)?.toDouble(),
        offPushStatus = r[12] as String?,
        portionUnit = r[13] as String?,
        portionG = (r[14] as Number?)?.toDouble(),
        createdAt = (r[15] as Number).toLong(),
        updatedAt = (r[16] as Number).toLong(),
    )

    private companion object {
        const val SELECT_ALL =
            "SELECT id, gtin, name, brand, kcal_100g, protein_100g, fat_100g, carb_100g, " +
                "sugars_100g, sat_fat_100g, nutrition_per, serving_g, off_push_status, " +
                "portion_unit, portion_g, created_at, updated_at FROM user_products"
    }
}
