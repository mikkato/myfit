package ru.myfit.catalog

import ru.myfit.nutrition.SqlGateway

/**
 * HTTP-кэш ответов OFF (таблица off_cache, ТЗ §4.4): TTL 30 дней.
 * Ключ — нормализованный код (ТЗ §5.2: в БД храним нормализованным).
 */
class OffCache(private val gateway: SqlGateway) {

    /** Свежий JSON ответа (TTL 30 дней), null — промах (miss) или протух. */
    fun get(code: String, nowMs: Long = System.currentTimeMillis()): String? {
        val row = gateway.query(
            "SELECT json FROM off_cache WHERE code=? AND fetched_at>?",
            listOf(code, nowMs - TTL_MS),
        ).firstOrNull()
        if (row == null) return null
        // hit_count — диагностика покрытия; не обязан быть точным.
        runCatching {
            gateway.exec("UPDATE off_cache SET hit_count = hit_count + 1 WHERE code=?", listOf(code))
        }
        return row[0] as String
    }

    /** MISS тоже кэшируем коротко? Нет: кладём только найденные ответы (status 1). */
    fun put(code: String, json: String, lastModifiedT: Long?, nowMs: Long = System.currentTimeMillis()) {
        gateway.exec(
            """
            INSERT INTO off_cache(code, json, fetched_at, last_modified_t, hit_count)
            VALUES (?,?,?,?,0)
            ON CONFLICT(code) DO UPDATE SET json=excluded.json, fetched_at=excluded.fetched_at,
                last_modified_t=excluded.last_modified_t
            """.trimIndent(),
            listOf(code, json, nowMs, lastModifiedT),
        )
    }

    companion object {
        const val TTL_MS = 30L * 24 * 3600 * 1000
    }
}

/**
 * In-memory TTL-мемо разобранных OFF-товаров «UpCache» (ТЗ §12-M2): повторный
 * скан того же кода в сессии не пере-парсит JSON и не дёрнет БД. TTL — как
 * off_cache (30 дней) фактически не актуален для памяти процесса, взят 10 мин —
 * переиспользование в рамках одной сессии сканирования.
 */
class UpCache(private val ttlMs: Long = DEFAULT_TTL_MS) {

    private data class Entry(val product: OffProduct?, val at: Long)
    private val map = java.util.concurrent.ConcurrentHashMap<String, Entry>()

    fun get(code: String, nowMs: Long = System.currentTimeMillis()): OffProduct? {
        val e = map[code] ?: return null
        if (nowMs - e.at > ttlMs) { map.remove(code); return null }
        return e.product
    }

    fun put(code: String, product: OffProduct?, nowMs: Long = System.currentTimeMillis()) {
        map[code] = Entry(product, nowMs)
    }

    fun clear() = map.clear()

    companion object { const val DEFAULT_TTL_MS = 10L * 60 * 1000 }
}
