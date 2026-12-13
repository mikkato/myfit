package ru.myfit.data

/**
 * Агрегат сна за сутки (sleep_daily, M4.5 / DATA-SOURCES §4.2). Стадийные
 * минуты nullable: NULL = провайдер не отдал стадии, 0 = стадии отдали, но
 * такой не было (контракт колонок — комментарий MyFitSchemaV01).
 * bedTime/wakeTime — локальное 'HH:mm'.
 */
data class SleepDay(
    val day: String,
    val durationMin: Long,
    val deepMin: Long?,
    val lightMin: Long?,
    val remMin: Long?,
    val awakeMin: Long?,
    val bedTime: String?,
    val wakeTime: String?,
    val source: String,
)

/**
 * Репозиторий sleep_daily (паттерн WeightRepository): upsert по day PK,
 * чтение дня/диапазона/последнего. Пишет сюда только HC-рефрешер
 * (provenance 'hc'; M4.6 добавит 'zip') — ручного ввода нет.
 */
class SleepRepository(private val gateway: SqlGateway) {

    /** Upsert суточного агрегата (PK day): повторный рефреш заменяет значения. */
    fun upsert(e: SleepDay) {
        gateway.exec(
            """
            INSERT INTO sleep_daily (day, duration_min, deep_min, light_min, rem_min,
                                     awake_min, bed_time, wake_time, source)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(day) DO UPDATE SET
                duration_min = excluded.duration_min,
                deep_min     = excluded.deep_min,
                light_min    = excluded.light_min,
                rem_min      = excluded.rem_min,
                awake_min    = excluded.awake_min,
                bed_time     = excluded.bed_time,
                wake_time    = excluded.wake_time,
                source       = excluded.source
            """.trimIndent(),
            listOf(e.day, e.durationMin, e.deepMin, e.lightMin, e.remMin,
                e.awakeMin, e.bedTime, e.wakeTime, e.source),
        )
    }

    /** Агрегат за день 'YYYY-MM-DD'; null — данных нет. */
    fun forDay(day: String): SleepDay? =
        rowToDay(
            gateway.query(
                "SELECT $COLUMNS FROM sleep_daily WHERE day = ?", listOf(day),
            ).firstOrNull(),
        )

    /** Дни с fromDay по toDay включительно по возрастанию. */
    fun range(fromDay: String, toDay: String): List<SleepDay> =
        gateway.query(
            "SELECT $COLUMNS FROM sleep_daily WHERE day >= ? AND day <= ? ORDER BY day ASC",
            listOf(fromDay, toDay),
        ).mapNotNull(::rowToDay)

    /** Последний день (для виджета «прошлой ночью»). */
    fun latest(): SleepDay? =
        rowToDay(
            gateway.query("SELECT $COLUMNS FROM sleep_daily ORDER BY day DESC LIMIT 1")
                .firstOrNull(),
        )

    private fun rowToDay(row: List<Any?>?): SleepDay? = row?.let {
        SleepDay(
            day = it[0] as String,
            durationMin = (it[1] as Number).toLong(),
            deepMin = (it[2] as Number?)?.toLong(),
            lightMin = (it[3] as Number?)?.toLong(),
            remMin = (it[4] as Number?)?.toLong(),
            awakeMin = (it[5] as Number?)?.toLong(),
            bedTime = it[6] as String?,
            wakeTime = it[7] as String?,
            source = it[8] as String,
        )
    }

    companion object {
        /** Порядок колонок SELECT = порядок полей [SleepDay] (контракт схемы). */
        const val COLUMNS =
            "day, duration_min, deep_min, light_min, rem_min, awake_min, bed_time, wake_time, source"
    }
}
