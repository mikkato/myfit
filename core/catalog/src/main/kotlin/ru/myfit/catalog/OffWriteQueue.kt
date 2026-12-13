package ru.myfit.catalog

import ru.myfit.nutrition.SqlGateway

/**
 * Очередь WRITE-запросов в OFF (таблица write_queue, ТЗ §4.11/§6.4).
 * M2 — интерфейс + backoff + статусы; реальный POST v3 подключается в M5
 * (стенд world.openfoodfacts.net). Экспоненциальный backoff 60с × 2^n по
 * официальной рекомендации OFF.
 */
class OffWriteQueue(private val gateway: SqlGateway) {

    enum class Status(val key: String) { PENDING("pending"), DONE("done"), FAILED("failed") }

    /** Постановка задачи. write_queue.id — AUTOINCREMENT, дубли одного кода
     *  допустимы: каждая правка — отдельная задача очереди (ТЗ §4.11). */
    fun enqueue(kind: String, code: String, payloadJson: String, imagesDir: String? = null,
                nowMs: Long = System.currentTimeMillis()): Long {
        gateway.exec(
            """
            INSERT INTO write_queue(kind, code, payload_json, images_dir, attempts,
                next_try_at, status, created_at)
            VALUES (?,?,?,?,0,0,'pending',?)
            """.trimIndent(),
            listOf(kind, code, payloadJson, imagesDir, nowMs),
        )
        return gateway.lastInsertRowId()
    }

    /** Задачи, у которых наступил next_try_at (в порядке очереди). */
    fun due(nowMs: Long = System.currentTimeMillis(), limit: Int = 10): List<QueuedWrite> =
        gateway.query(
            """
            SELECT id, kind, code, payload_json, attempts, next_try_at
            FROM write_queue WHERE status='pending' AND next_try_at<=?
            ORDER BY next_try_at LIMIT ?
            """.trimIndent(),
            listOf(nowMs, limit),
        ).map { row ->
            QueuedWrite(
                id = (row[0] as Number).toLong(),
                kind = row[1] as String,
                code = row[2] as String,
                payloadJson = row[3] as String,
                attempts = (row[4] as Number).toInt(),
                nextTryAt = (row[5] as Number).toLong(),
            )
        }

    /** Успех: задача закрыта. */
    fun markDone(id: Long) {
        gateway.exec("UPDATE write_queue SET status='done' WHERE id=?", listOf(id))
    }

    /**
     * Неудача: attempts+1, next_try_at = now + 60с × 2^attempts (после
     * инкремента), после MAX_ATTEMPTS — failed (ручная триггер-повтор в M5).
     * power() вместо сдвига: в UPDATE `attempts` ещё старое значение, степень =
     * attempts+1 (целая, точность REAL на этих диапазонах абсолютна).
     */
    fun markFailed(id: Long, error: String, nowMs: Long = System.currentTimeMillis()) {
        gateway.exec(
            """
            UPDATE write_queue SET
                attempts = attempts + 1,
                next_try_at = CAST(? + 60000 * power(2, MIN(attempts + 1, 10)) AS INTEGER),
                last_error = ?,
                status = CASE WHEN attempts + 1 >= ? THEN 'failed' ELSE 'pending' END
            WHERE id=?
            """.trimIndent(),
            listOf(nowMs, error.take(400), MAX_ATTEMPTS, id),
        )
    }

    fun pendingCount(): Int =
        gateway.query("SELECT COUNT(*) FROM write_queue WHERE status='pending'")
            .first()[0].let { (it as Number).toInt() }

    data class QueuedWrite(
        val id: Long,
        val kind: String,
        val code: String,
        val payloadJson: String,
        val attempts: Int,
        val nextTryAt: Long,
    )

    companion object {
        const val BACKOFF_BASE_MS = 60_000L
        const val MAX_ATTEMPTS = 8
    }
}
