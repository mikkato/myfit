package ru.myfit.data

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Версионный JSON бэкап «всего своего» (ТЗ §9.1.5/A-M1, §10 «секреты не
 * экспортируем»): ОДИН файл
 * `{"format":"myfit-backup","version":1,"exported_at":…,"profiles":[…],…}`.
 *
 * Экспортируются только пользовательские таблицы [TABLES]. Секретные
 * `llm_endpoints` / `mcp_servers` (шифры ключей/токенов) не читаются и в файл
 * не попадают НИКОГДА (тест на отсутствие).
 *
 * Каноничность (round-trip «снимок до == снимок после»): сериализатор пишет
 * строки строго по PK, ключи объекта — по алфавиту, верхнем уровне — фиксированный
 * порядок секций; [snapshotCanonical] — тот же вывод без экспортной обёртки.
 * Импорт идемпотентен: INSERT OR REPLACE по PK (повторный импорт того же
 * файла не дублирует), слияние по принципу «последний импорт — канон» (ТЗ §5.5-5).
 */
object BackupExportImport {

    const val FORMAT = "myfit-backup"
    const val VERSION = 1

    /** table → колонка PK для канонической сортировки (порядок = порядок секций файла). */
    val TABLES: List<Pair<String, String>> = listOf(
        "profiles" to "id",
        "products" to "id",
        "user_products" to "id",
        "food_entries" to "id",
        "weight_log" to "id",
        "steps_daily" to "day",
        "water_log" to "day", // V3 (13.12): вода должна ездить в копии вместе с дневником
        "sleep_daily" to "day",      // ROADMAP §7 (хвост): сон/витальные в бэкап
        "vitals_daily" to "day",
        "norms_daily" to "day",
        "mf_reminders" to "kind",
    )

    /** Ошибка формата/версии/данных резервной копии (сообщения — по-русски). */
    class BackupFormatException(message: String) : IllegalArgumentException(message)

    /** Счётчики импортированных строк по таблицам (UI «Импорт/экспорт»). */
    data class ImportCounts(val perTable: Map<String, Int>) {
        val total: Int get() = perTable.values.sum()
    }

    /** Колонки таблицы в порядке схемы (PRAGMA table_info). */
    fun columnsOf(gateway: SqlGateway, table: String): List<String> =
        gateway.query("PRAGMA table_info($table)").map { it[1] as String }

    /** Полный экспорт-файл (UTF-8 строка). Секретные таблицы не читаются. */
    fun exportJson(gateway: SqlGateway, nowMs: Long = System.currentTimeMillis()): String =
        buildString {
            append("{\"format\":")
            append(jsonString(FORMAT))
            append(",\"version\":")
            append(VERSION)
            append(",\"exported_at\":")
            append(valueToJson(nowMs))
            append(',')
            append(tablesBody(gateway))
            append('}')
        }

    /**
     * Канонический снимок только данных (без обёртки format/version/exported_at):
     * равенство снимков двух БД == тождество пользовательских данных.
     */
    fun snapshotCanonical(gateway: SqlGateway): String =
        "{" + tablesBody(gateway) + "}"

    /**
     * Импорт round-trip: валидация format/version → построчный
     * INSERT OR REPLACE по PK в транзакции. Возвращает счётчики строк по
     * таблицам. Лишние ключи в строках игнорируются, отсутствующие — NULL.
     */
    fun import(gateway: SqlGateway, json: String): ImportCounts {
        val root = try {
            JSONObject(json)
        } catch (e: JSONException) {
            throw BackupFormatException("Файл резервной копии повреждён — не удалось прочитать JSON")
        }
        if (root.optString("format", "") != FORMAT) {
            throw BackupFormatException("Это не резервная копия MyFit: ожидайте файл формата «$FORMAT»")
        }
        if (root.optInt("version", -1) != VERSION) {
            throw BackupFormatException(
                "Неподдерживаемая версия резервной копии: нужен файл версии $VERSION",
            )
        }
        val counts = LinkedHashMap<String, Int>()
        gateway.exec("BEGIN")
        try {
            for ((table, _) in TABLES) {
                val rows = root.optJSONArray(table) ?: JSONArray()
                val cols = columnsOf(gateway, table)
                val sql = "INSERT OR REPLACE INTO $table (" +
                    cols.joinToString(", ") + ") VALUES (" +
                    cols.joinToString(", ") { "?" } + ")"
                for (i in 0 until rows.length()) {
                    val row = rows.optJSONObject(i)
                        ?: throw BackupFormatException("В таблице «$table» встречается нестроковый элемент")
                    val args = cols.map { c ->
                        if (!row.has(c) || row.isNull(c)) null
                        else when (val v = row.get(c)) {
                            is Boolean -> if (v) 1L else 0L
                            else -> v
                        }
                    }
                    try {
                        gateway.exec(sql, args)
                    } catch (e: Exception) {
                        throw BackupFormatException(
                            "Не удалось импортировать таблицу «$table»: данные не соответствуют схеме",
                        )
                    }
                }
                counts[table] = rows.length()
            }
            gateway.exec("COMMIT")
        } catch (e: Exception) {
            runCatching { gateway.exec("ROLLBACK") }
            throw e
        }
        return ImportCounts(counts)
    }

    // ── каноническая сериализация ───────────────────────────────────────────

    /** Секции таблиц: "t1":[{…},…],"t2":[…] — строки по PK, ключи по алфавиту. */
    private fun tablesBody(gateway: SqlGateway): String = buildString {
        TABLES.forEachIndexed { i, (table, pk) ->
            if (i > 0) append(',')
            append(jsonString(table))
            append(":[")
            val cols = columnsOf(gateway, table).sorted()
            val rows = gateway.query(
                "SELECT " + cols.joinToString(", ") + " FROM $table ORDER BY $pk",
            )
            rows.forEachIndexed { j, rowValues ->
                if (j > 0) append(',')
                append('{')
                cols.forEachIndexed { k, c ->
                    if (k > 0) append(',')
                    append(jsonString(c))
                    append(':')
                    append(valueToJson(rowValues[k]))
                }
                append('}')
            }
            append(']')
        }
    }

    private fun valueToJson(v: Any?): String = when (v) {
        null -> "null"
        is Boolean -> if (v) "1" else "0"
        is Double -> {
            if (!v.isFinite()) error("Экспорт невозможен: в данных встретилось бесконечное число")
            v.toString()
        }
        is Float -> valueToJson(v.toDouble())
        is Number -> v.toString()
        is String -> jsonString(v)
        else -> jsonString(v.toString())
    }

    private fun jsonString(s: String): String {
        val sb = StringBuilder(s.length + 2)
        sb.append('"')
        for (ch in s) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                else -> if (ch.code < 0x20) sb.append("\\u").append(ch.code.toString(16).padStart(4, '0'))
                else sb.append(ch)
            }
        }
        sb.append('"')
        return sb.toString()
    }
}
