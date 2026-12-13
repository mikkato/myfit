package ru.myfit.data

/**
 * Минимальный репозиторий MISS-очереди (scan_miss_queue, ТЗ §4.14) для
 * «Мои товары»/заполнения из очереди. Полная логика очереди живёт в
 * :core:catalog (`MissQueue` в CatalogRepository.kt), но :core:catalog уже
 * зависит от :core:data — прямое переиспользование создало бы цикл модулей,
 * поэтому здесь
 * минимальный дубль (enqueue/unfilled/markFilled, те же SQL).
 * TODO родителю: свести :app (AppContainer.missQueue) и «Мои товары» на ОДИН
 * из двух репозиториев (поднять MissQueue в :core:data и сделать typealias
 * в :core:catalog, либо вынести в общий модуль) и удалить дубль.
 */
class MissQueueRepository(private val gateway: SqlGateway) {

    data class MissItem(val code: String, val gtinNorm: String?, val scannedAt: Long)

    /** Новый MISS в очередь (повторная постановка обновляет время, filled=0). */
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

    /** Незаполненные коды (заполнение из «Мои товары»). */
    fun unfilled(limit: Int = 100): List<MissItem> =
        gateway.query(
            "SELECT code, gtin_norm, scanned_at FROM scan_miss_queue WHERE filled=0 " +
                "ORDER BY scanned_at DESC LIMIT ?",
            listOf(limit),
        ).map { row -> MissItem(row[0] as String, row[1] as String?, (row[2] as Number).toLong()) }

    /** Код разобран (заполнен вручную) — уходит из очереди. */
    fun markFilled(code: String) {
        gateway.exec("UPDATE scan_miss_queue SET filled=1 WHERE code=?", listOf(code))
    }
}
