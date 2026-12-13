package ru.myfit.catalog

import org.json.JSONObject
import ru.myfit.model.Product
import ru.myfit.nutrition.SqlGateway

/**
 * Репозиторий Open Food Facts (ТЗ §3.3/§6.4): каскад off_cache(TTL) → REST v2
 * (world → ru-зеркало) → upCache-мемо. Изолирует миграцию v2→v3: смена
 * версии/полей — только здесь. Контрольная цифра не сходится — предупреждение
 * (ТЗ §5.2), поиск не блокируем.
 */
class OffRepository(
    private val gateway: SqlGateway,
    private val http: OffHttpLike = OffHttp,
    private val upCache: UpCache = UpCache(),
) {

    private val cache = OffCache(gateway)

    /**
     * Поиск по нормализованному коду. Возвращает null, если товара нет
     * (status 0 — «не найден», это приглашение добавить, ТЗ §5.3) или он без
     * калорийности. 429 пробрасывается [OffRateLimited] — UI показывает
     * «подождите» и делает backoff; сеть недоступна — [OffNetworkError].
     */
    fun byNormalizedCode(normalized: String, rawScanned: String = normalized): OffProduct? {
        upCache.get(normalized)?.let { return it }

        val cachedJson = cache.get(normalized)
        if (cachedJson != null) {
            val parsed = OffParser.parseProductResponse(cachedJson)
            upCache.put(normalized, parsed)
            return parsed
        }

        // В API шлём как отсканировано (сервер нормализует сам — ТЗ §5.2);
        // кэш-ключ — нормализованный код.
        val response = http.getProduct(rawScanned, OffParser.FIELDS)
        if (response.status == 404) {
            upCache.put(normalized, null)
            return null
        }
        if (response.status !in 200..299) {
            throw OffNetworkError("Open Food Facts ответил ошибкой ${response.status}")
        }
        val parsed = OffParser.parseProductResponse(response.body)
        if (parsed != null) {
            cache.put(normalized, response.body, parsed.lastModifiedT)
        } else if (looksLikeNotFound(response.body)) {
            // status 0 — отсутствие товара: не кэшируем надолго, только мемо.
            upCache.put(normalized, null)
        }
        return parsed
    }

    /** Разобранный OFF-товар → строка справочника products (UPSERT по gtin). */
    fun storeAsProduct(p: OffProduct, nowMs: Long = System.currentTimeMillis()): Product {
        gateway.exec(
            """
            INSERT INTO products(gtin, source, external_id, name, brand, kcal_100g,
                protein_100g, fat_100g, carb_100g, sugars_100g, sat_fat_100g,
                nutrition_per, serving_g, nutriscore, image_url, source_updated_t, fetched_at)
            VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
            ON CONFLICT(gtin) DO UPDATE SET
                name=excluded.name, brand=excluded.brand, kcal_100g=excluded.kcal_100g,
                protein_100g=excluded.protein_100g, fat_100g=excluded.fat_100g,
                carb_100g=excluded.carb_100g, sugars_100g=excluded.sugars_100g,
                sat_fat_100g=excluded.sat_fat_100g, serving_g=excluded.serving_g,
                nutriscore=excluded.nutriscore, image_url=excluded.image_url,
                source_updated_t=excluded.source_updated_t, fetched_at=excluded.fetched_at
            """.trimIndent(),
            listOf(
                p.code, "off", p.code, p.name, p.brand,
                p.nutriments.kcal100g, p.nutriments.protein100g, p.nutriments.fat100g,
                p.nutriments.carb100g, p.nutriments.sugars100g, p.nutriments.satFat100g,
                p.nutriments.nutritionPer, p.nutriments.servingG, p.nutriscore, p.imageUrl,
                p.lastModifiedT, nowMs,
            ),
        )
        val row = gateway.query("SELECT id FROM products WHERE gtin=?", listOf(p.code)).first()
        return Product(
            id = (row[0] as Number).toLong(),
            gtin = p.code,
            source = "off",
            externalId = p.code,
            name = p.name,
            brand = p.brand,
            nutriments = p.nutriments,
            nutriscore = p.nutriscore,
            imageUrl = p.imageUrl,
            sourceUpdatedT = p.lastModifiedT,
            fetchedAt = nowMs,
        )
    }

    private fun looksLikeNotFound(body: String): Boolean =
        runCatching { JSONObject(body).optInt("status", 1) == 0 }.getOrDefault(false)
}
