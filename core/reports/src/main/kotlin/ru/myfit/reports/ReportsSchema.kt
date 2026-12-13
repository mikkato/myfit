package ru.myfit.reports

/**
 * DDL таблицы reports (§6.1, R-5): НЕ правит MyFitSchemaV01/MyFitDb, тот же
 * формат идемпотентного CREATE ... IF NOT EXISTS; исполняет лениво
 * [ReportsRepository.ensureSchema] при первом обращении.
 */
object ReportsSchema {
    val statements: List<String> = listOf(
        """
        CREATE TABLE IF NOT EXISTS reports (
            id           INTEGER PRIMARY KEY AUTOINCREMENT,
            type         TEXT NOT NULL CHECK (type IN ('weekly_progress',
                'monthly_nutrition','weight_composition','sleep_recovery',
                'activity_steps','goal_progress','custom_range')),
            period_start TEXT NOT NULL,               -- 'YYYY-MM-DD' (сутки 04:00)
            period_end   TEXT NOT NULL,
            created_at   INTEGER NOT NULL,            -- epoch ms
            title        TEXT NOT NULL,
            dry          INTEGER NOT NULL DEFAULT 0,  -- 1 = без ИИ-прозы (§7)
            md           TEXT NOT NULL
        )
        """.trimIndent(),
        "CREATE INDEX IF NOT EXISTS idx_reports_created ON reports(created_at DESC)",
    )
}
