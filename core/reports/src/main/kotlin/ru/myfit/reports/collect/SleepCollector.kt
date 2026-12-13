package ru.myfit.reports.collect

import ru.myfit.reports.BriefSection
import ru.myfit.reports.Fmt
import ru.myfit.reports.ReportRange
import ru.myfit.reports.SqlGateway

/**
 * Сборщик сна (§1.4/§2.2): read-only ranged-SELECT по sleep_daily (колонки —
 * контракт MyFitSchemaV01:346-366; SleepRepository не дёргаем). Мягкая
 * деградация заморожена: пусто или SELECT упал (БД без таблицы/занята) →
 * brief = ровно строка «Данных о сне за период нет.», проза не генерируется.
 */
class SleepCollector(private val gateway: SqlGateway) {

    /** Замороженная строка деградации (§1.4). */
    val noDataLine = "Данных о сне за период нет."

    fun collect(range: ReportRange): BriefSection {
        // runCatching здесь, а не только в фасаде: таблица может отсутствовать
        // (её создаёт параллельный ребёнок) — это деградация, не ошибка (§1.4).
        val rows = runCatching {
            gateway.query(
                """
                SELECT day, duration_min, deep_min, bed_time, wake_time
                FROM sleep_daily WHERE day BETWEEN ? AND ? ORDER BY day ASC
                """.trimIndent(),
                listOf(range.fromDay, range.toDay),
            )
        }.getOrDefault(emptyList())
        if (rows.isEmpty()) return BriefSection("sleep", "Сон за период", noDataLine, prose = false, noData = true)

        val durations = rows.map { (it[1] as Number).toDouble() }
        val avgMin = durations.average()
        val deepest = rows.maxByOrNull { (it[2] as? Number)?.toDouble() ?: -1.0 }
        val beds = rows.mapNotNull { it[3] as? String }.sorted()
        val wakes = rows.mapNotNull { it[4] as? String }.sorted()
        val lines = buildString {
            appendLine("- Дней с данными сна: ${Fmt.int(rows.size.toLong())}")
            appendLine("- Средняя длительность сна: ${Fmt.num(hoursOf(avgMin), 1)} ч")
            if (deepest != null && (deepest[2] as? Number) != null) {
                appendLine(
                    "- Самый глубокий сон: ${deepest[0] as String} " +
                        "(${Fmt.num(hoursOf((deepest[2] as Number).toDouble()), 1)} ч глубокой фазы)",
                )
            }
            if (beds.isNotEmpty()) appendLine("- Медиана отбоя: ${medianTime(beds)}")
            if (wakes.isNotEmpty()) append("- Медиана подъёма: ${medianTime(wakes)}")
        }
        return BriefSection("sleep", "Сон за период", lines.trimEnd(), prose = true)
    }

    /** Секция «Что влияет» / «Рекомендации» без сна невозможна — фасад их сушит. */
    fun hasData(range: ReportRange): Boolean = runCatching {
        gateway.query(
            "SELECT COUNT(*) FROM sleep_daily WHERE day BETWEEN ? AND ?",
            listOf(range.fromDay, range.toDay),
        ).firstOrNull()?.let { (it.first() as Number).toLong() > 0L } == true
    }.getOrDefault(false)

    private fun hoursOf(minutes: Double): Double = minutes / 60.0

    /** Медиана строк 'HH:mm' как строка; при чётном числе — нижняя средняя. */
    private fun medianTime(sorted: List<String>): String = sorted[(sorted.size - 1) / 2]
}
