package ru.myfit.data

/**
 * Витальные за сутки (vitals_daily, M4.5 / DATA-SOURCES §4.2). Любая NULL =
 * метрика недоступна провайдеру (контракт колонок — комментарий MyFitSchemaV01).
 */
data class VitalsDay(
    val day: String,
    val restingHr: Int?,
    val hrvMs: Double?,
    val spo2Avg: Double?,
    val bodyFatPct: Double?,
    val vo2Max: Double?,
    val heightCm: Double?,
    val source: String,
)

/**
 * Репозиторий vitals_daily (паттерн WeightRepository): upsert по day PK,
 * чтение дня/диапазона/последнего. Источник — HC-рефрешер ('hc'); пустые
 * строки (все метрики null) рефрешер сюда не пишет.
 */
class VitalsRepository(private val gateway: SqlGateway) {

    /** Upsert суточных витальных (PK day): повторный рефреш заменяет значения. */
    fun upsert(e: VitalsDay) {
        gateway.exec(
            """
            INSERT INTO vitals_daily (day, resting_hr, hrv_ms, spo2_avg, body_fat_pct,
                                      vo2max, height_cm, source)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(day) DO UPDATE SET
                resting_hr   = excluded.resting_hr,
                hrv_ms       = excluded.hrv_ms,
                spo2_avg     = excluded.spo2_avg,
                body_fat_pct = excluded.body_fat_pct,
                vo2max       = excluded.vo2max,
                height_cm    = excluded.height_cm,
                source       = excluded.source
            """.trimIndent(),
            listOf(e.day, e.restingHr, e.hrvMs, e.spo2Avg, e.bodyFatPct,
                e.vo2Max, e.heightCm, e.source),
        )
    }

    /** Витальные за день 'YYYY-MM-DD'; null — данных нет. */
    fun forDay(day: String): VitalsDay? =
        rowToDay(
            gateway.query(
                "SELECT $COLUMNS FROM vitals_daily WHERE day = ?", listOf(day),
            ).firstOrNull(),
        )

    /** Дни с fromDay по toDay включительно по возрастанию. */
    fun range(fromDay: String, toDay: String): List<VitalsDay> =
        gateway.query(
            "SELECT $COLUMNS FROM vitals_daily WHERE day >= ? AND day <= ? ORDER BY day ASC",
            listOf(fromDay, toDay),
        ).mapNotNull(::rowToDay)

    /** Последний день (тренд-виджеты восстановления). */
    fun latest(): VitalsDay? =
        rowToDay(
            gateway.query("SELECT $COLUMNS FROM vitals_daily ORDER BY day DESC LIMIT 1")
                .firstOrNull(),
        )

    private fun rowToDay(row: List<Any?>?): VitalsDay? = row?.let {
        VitalsDay(
            day = it[0] as String,
            restingHr = (it[1] as Number?)?.toInt(),
            hrvMs = (it[2] as Number?)?.toDouble(),
            spo2Avg = (it[3] as Number?)?.toDouble(),
            bodyFatPct = (it[4] as Number?)?.toDouble(),
            vo2Max = (it[5] as Number?)?.toDouble(),
            heightCm = (it[6] as Number?)?.toDouble(),
            source = it[7] as String,
        )
    }

    companion object {
        /** Порядок колонок SELECT = порядок полей [VitalsDay] (контракт схемы). */
        const val COLUMNS =
            "day, resting_hr, hrv_ms, spo2_avg, body_fat_pct, vo2max, height_cm, source"
    }
}
