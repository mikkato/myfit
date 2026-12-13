package ru.myfit.reports

/**
 * Репозиторий отчётов (§6.2) через собственный [SqlGateway]. Схема — ленивая:
 * первое обращение дёргает [ensureSchema] (идемпотентный CREATE, R-5 — чужие
 * MyFitSchemaV01/MyFitDb не трогаем). Повторный просмотр истории — рендер
 * сохранённого md, ChatEngine не дёргается (A-8).
 */
class ReportsRepository(private val gateway: SqlGateway) {

    private var schemaReady = false

    /** Прогон ReportsSchema.statements (идемпотентно, пото-safe-режим как onCreate). */
    fun ensureSchema() {
        if (schemaReady) return
        ReportsSchema.statements.forEach { gateway.exec(it) }
        schemaReady = true
    }

    /** INSERT строки отчёта; возвращает id (или 0, если gateway не отдаёт rowid). */
    fun save(report: SavedReport): Long {
        ensureSchema()
        gateway.exec(
            """
            INSERT INTO reports(type, period_start, period_end, created_at, title, dry, md)
            VALUES (?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            listOf(
                report.type, report.periodStart, report.periodEnd, report.createdAt,
                report.title, if (report.dry) 1 else 0, report.md,
            ),
        )
        return runCatching { gateway.lastInsertRowId() }.getOrDefault(0L)
    }

    /** Обновление markdown после rewrite-секции (§2). */
    fun updateMd(id: Long, md: String) {
        ensureSchema()
        gateway.exec("UPDATE reports SET md = ? WHERE id = ?", listOf(md, id))
    }

    /** Строка целиком (для предпросмотра). */
    fun get(id: Long): StoredReport? {
        ensureSchema()
        return rowToStored(
            gateway.query(
                "SELECT id, type, period_start, period_end, created_at, title, dry, md " +
                    "FROM reports WHERE id = ?",
                listOf(id),
            ).firstOrNull(),
        )
    }

    /** История без md: последние [limit] по дате создания (убыв.). */
    fun history(limit: Int = 50): List<ReportSummary> {
        ensureSchema()
        return gateway.query(
            "SELECT id, type, period_start, period_end, created_at, title, dry " +
                "FROM reports ORDER BY created_at DESC, id DESC LIMIT ?",
            listOf(limit),
        ).mapNotNull { row ->
            row[0]?.let {
                ReportSummary(
                    id = (it as Number).toLong(),
                    type = row[1] as String,
                    periodStart = row[2] as String,
                    periodEnd = row[3] as String,
                    createdAt = (row[4] as Number).toLong(),
                    title = row[5] as String,
                    dry = (row[6] as Number).toInt() != 0,
                )
            }
        }
    }

    /** Удаление строки (крестик в истории, открытый вопрос Q-2: без ретенции). */
    fun delete(id: Long) {
        ensureSchema()
        gateway.exec("DELETE FROM reports WHERE id = ?", listOf(id))
    }

    private fun rowToStored(row: List<Any?>?): StoredReport? = row?.let {
        StoredReport(
            id = (it[0] as Number).toLong(),
            type = it[1] as String,
            periodStart = it[2] as String,
            periodEnd = it[3] as String,
            createdAt = (it[4] as Number).toLong(),
            title = it[5] as String,
            dry = (it[6] as Number).toInt() != 0,
            md = it[7] as String,
        )
    }
}
