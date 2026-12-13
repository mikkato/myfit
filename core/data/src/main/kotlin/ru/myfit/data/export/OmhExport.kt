package ru.myfit.data.export

import ru.myfit.data.SqlGateway
import java.io.File
import java.io.FileOutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * OMH/IEEE 1752.1-совместимый слой экспорта (docs/DATA-SOURCES.md §3.1,
 * exit-стратегия пользователя) ПОВЕРХ myfit-backup v1 — не вместо него.
 *
 * Выход — ZIP (java.util.zip, без внешних зависимостей) с фиксированными
 * именами и порядком записей:
 *   - `manifest.json`          формат `myfit-omh-export` v1, дата, счётчики;
 *   - `omh/measurements.csv`   профиль `timestamp_iso,value,unit,source_app,provenance,loinc`;
 *   - `omh/measurements.jsonl` машинно-читаемый дуал (OMH Measurement-style
 *     объект со строкой `schema_id`, те же данные, что в CSV).
 *
 * Таблицы — белый список [SOURCES]: `steps_daily` (шаги), `weight_log` (вес),
 * `food_entries` (КБЖУ на ЗАПИСЬ, без дневной агрегации; мягко удалённые
 * строки deleted_at IS NOT NULL НЕ выгружаются — это удалённые пользователем
 * записи). dedup нет: это сырой дамп (две записи веса за день с разными
 * source → две строки).
 *
 * LOINC (зафиксировано источниками, LOINC 2.80, loinc.org):
 *   - шаги  → `55423-8` «Number of steps in Day» (задан контрактом);
 *   - вес   → `29463-7` «Body weight» (задан контрактом);
 *   - kcal потребления из food_entries → ПУСТО. Кандидаты проверены:
 *     `9052-2` «Calorie intake total» (loinc.org/9052-2, example unit kcal) —
 *     суточный/итоговый total, `75302-0` «Calorie intake 24 hour»
 *     (loinc.org/75302-0, kcal/(24.h)) — строго 24-часовой интервал. Ни то ни
 *     другое не описывает разовую запись приёма пищи, а неверный LOINC хуже
 *     пустого: профиль DATA-SOURCES.md допускает пустую колонку loinc.
 *   - Б/Ж/У (граммы) → ПУСТО по той же причине (per-entry макронутриенты не
 *     покрыты стандартными intake-терминами, угадывать нечем).
 *
 * Единицы UCUM по контракту профиля: `step`, `kg`, `kcal`, `g`.
 * provenance — колонка `source` таблиц steps_daily/weight_log; для
 * food_entries — префикс `product_ref` до «:» ('off','usr','vv','dump';
 * без префикса → пусто). source_app — константа `myfit`.
 *
 * timestamp_iso — ISO-8601 С ЗОНЕЙ ([zone]): у `weight_log`/`food_entries`
 * это `created_at` (epoch мс; NULL → начало суток `day`), у `steps_daily`
 * реального момента нет — начало суток `day`.
 *
 * Детерминированность: строки сортируются по (timestamp_iso, таблица, PK);
 * имена файлов ZIP фиксированы; времени записей ZIP нет (epoch); повторный
 * вызов с тем же `now` байт-идентичен.
 *
 * Экспорт полностью офлайн: только чтение БД через [SqlGateway] (паттерн
 * репозиториев модуля), сетевых вызовов нет.
 */
class OmhExporter(
    private val gateway: SqlGateway,
    /** Каталог результата (cacheDir/filesDir — решает родитель). */
    private val dbDir: File,
    /** Зона для ISO-8601 (инжектируется в хост-тестах ради стабильных строк). */
    private val zone: ZoneId = ZoneId.systemDefault(),
) {

    companion object {
        const val FORMAT = "myfit-omh-export"
        const val VERSION = 1
        const val SOURCE_APP = "myfit"

        const val ENTRY_MANIFEST = "manifest.json"
        const val ENTRY_CSV = "omh/measurements.csv"
        const val ENTRY_JSONL = "omh/measurements.jsonl"

        const val CSV_HEADER = "timestamp_iso,value,unit,source_app,provenance,loinc"

        /** schema_id OMH Measurement-style объекта в measurements.jsonl. */
        const val SCHEMA_ID_JSON =
            "{\"namespace\":\"omh\",\"name\":\"myfit-measurement\"," +
                "\"schema_major_version\":1,\"schema_minor_version\":0}"

        // Фиксированный порядок источников (= порядок счётов в manifest).
        const val T_STEPS = 0
        const val T_WEIGHT = 1
        const val T_FOOD = 2

        /** table → счётчик имени для manifest/тестов. */
        val SOURCE_TABLES = listOf("steps_daily", "weight_log", "food_entries")
    }

    /** Одна OMH-запись измерения (значение уже нормализовано в строку числа). */
    private data class Row(
        val timestampIso: String,
        val valueNum: String,
        val unit: String,
        val provenance: String,
        val loinc: String,
        val tableIdx: Int,
        val pk: String,
    )

    /**
     * Собрать ZIP в [dbDir]; имя `myfit-omh-export-ГГГГ-ММ-ДД.zip` (дата из
     * [now]), повтор перезаписывает. [since] — выгружать только строки с
     * `day >= since`; null — всё.
     */
    fun exportZip(since: LocalDate?, now: ZonedDateTime = ZonedDateTime.now(zone)): File {
        val rows = collectRows(since)
        val file = File(dbDir, "myfit-omh-export-" + now.toLocalDate().format(DateTimeFormatter.ISO_LOCAL_DATE) + ".zip")
        dbDir.mkdirs()
        ZipOutputStream(FileOutputStream(file).buffered()).use { zip ->
            putEntry(zip, ENTRY_MANIFEST, manifestJson(now, since, rows))
            putEntry(zip, ENTRY_CSV, csv(rows))
            putEntry(zip, ENTRY_JSONL, jsonl(rows))
        }
        return file
    }

    // ── сбор строк (только SELECT) ──────────────────────────────────────────

    private fun collectRows(since: LocalDate?): List<Row> {
        val dayFrom = since?.format(DateTimeFormatter.ISO_LOCAL_DATE)
        val rows = ArrayList<Row>()
        rows += stepsRows(dayFrom)
        rows += weightRows(dayFrom)
        rows += foodRows(dayFrom)
        // Стабильная сортировка: ISO-дата с одной зоной лексикографически ==
        // хронологически; затем порядок таблиц и PK как финальный тай-брейк.
        rows.sortWith(compareBy({ it.timestampIso }, { it.tableIdx }, { it.pk }))
        return rows
    }

    private fun stepsRows(dayFrom: String?): List<Row> {
        val (where, args) = dayFilter(dayFrom)
        return gateway.query(
            "SELECT day, source, steps FROM steps_daily$where ORDER BY day", args,
        ).mapNotNull { r ->
            // r: 0 day, 1 source, 2 steps. Битые NULL (day/steps) → строку пропускаем.
            val day = r[0] as? String ?: return@mapNotNull null
            val steps = (r[2] as? Number)?.toLong() ?: return@mapNotNull null
            Row(
                timestampIso = dayStartIso(day),
                valueNum = steps.toString(),
                unit = "step",
                provenance = r[1] as? String ?: "",
                loinc = "55423-8",
                tableIdx = T_STEPS,
                pk = day,
            )
        }
    }

    private fun weightRows(dayFrom: String?): List<Row> {
        val (where, args) = dayFilter(dayFrom)
        return gateway.query(
            "SELECT id, day, weight_kg, source, created_at FROM weight_log$where ORDER BY day, id", args,
        ).mapNotNull { r ->
            // r: 0 id, 1 day, 2 weight_kg, 3 source, 4 created_at.
            val day = r[1] as? String ?: return@mapNotNull null
            val kg = (r[2] as? Number)?.toDouble() ?: return@mapNotNull null
            Row(
                timestampIso = instantOrDayStart(r[4], day),
                valueNum = num(kg),
                unit = "kg",
                provenance = r[3] as? String ?: "",
                loinc = "29463-7",
                tableIdx = T_WEIGHT,
                pk = (r[0] as? Number)?.toLong()?.toString() ?: day,
            )
        }
    }

    private fun foodRows(dayFrom: String?): List<Row> {
        val (where, args) = dayFilter(dayFrom, " AND deleted_at IS NULL")
        return gateway.query(
            "SELECT id, day, created_at, product_ref, kcal, protein_g, fat_g, carb_g " +
                "FROM food_entries$where ORDER BY created_at, id", args,
        ).flatMap { r ->
            // r: 0 id, 1 day, 2 created_at, 3 product_ref, 4 kcal, 5..7 КБЖУ.
            val day = r[1] as? String ?: return@flatMap emptyList()
            val id = (r[0] as? Number)?.toLong()?.toString() ?: return@flatMap emptyList()
            val ts = instantOrDayStart(r[2], day)
            val provenance = (r[3] as? String)?.substringBefore(':', "") ?: ""
            buildList {
                // КБЖУ — на запись; NULL-компонент пропускаем, остальные пишем.
                (r[4] as? Number)?.let { add(Row(ts, num(it.toDouble()), "kcal", provenance, "", T_FOOD, "$id-k")) }
                addAll(macros(r, ts, provenance, id))
            }
        }
    }

    private fun macros(r: List<Any?>, ts: String, provenance: String, id: String): List<Row> {
        // 5 protein_g, 6 fat_g, 7 carb_g — unit g, loinc пуст (см. KDoc).
        val cols = listOf(5 to "p", 6 to "f", 7 to "c")
        return cols.mapNotNull { (idx, tag) ->
            val g = (r[idx] as? Number)?.toDouble() ?: return@mapNotNull null
            Row(ts, num(g), "g", provenance, "", T_FOOD, "$id-$tag")
        }
    }

    private fun dayFilter(dayFrom: String?, extra: String = ""): Pair<String, List<Any?>> =
        if (dayFrom != null) " WHERE day >= ?$extra" to listOf(dayFrom)
        else if (extra.isNotEmpty()) " WHERE ${extra.trim().removePrefix("AND ").trim()}" to emptyList()
        else "" to emptyList()

    // ── форматирование ──────────────────────────────────────────────────────

    private fun dayStartIso(day: String): String =
        LocalDate.parse(day).atStartOfDay(zone).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)

    private fun instantOrDayStart(epochMs: Any?, day: String): String {
        val ms = (epochMs as? Number)?.toLong() ?: return dayStartIso(day)
        return Instant.ofEpochMilli(ms).atZone(zone).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
    }

    /** Число без хвостового «.0» у целых (150.0 → "150"), иначе как есть. */
    private fun num(v: Double): String =
        if (v == Math.floor(v) && !v.isInfinite() && Math.abs(v) < 1e15) v.toLong().toString()
        else v.toString()

    private fun csv(rows: List<Row>): String = buildString {
        append(CSV_HEADER).append('\n')
        for (row in rows) {
            append(csvField(row.timestampIso)).append(',')
            append(row.valueNum).append(',')
            append(csvField(row.unit)).append(',')
            append(csvField(SOURCE_APP)).append(',')
            append(csvField(row.provenance)).append(',')
            append(csvField(row.loinc))
            append('\n')
        }
    }

    /** RFC 4180: кавычки только при `,`/`"`/переводе строки; переводы — CRLF-нейтральны. */
    private fun csvField(s: String): String =
        if (s.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
            "\"" + s.replace("\"", "\"\"") + "\""
        } else s

    private fun jsonl(rows: List<Row>): String = buildString {
        for (row in rows) {
            append('{')
            append("\"schema_id\":").append(SCHEMA_ID_JSON).append(',')
            append("\"schema\":\"omh/measurement/myfit/v1\",")
            append("\"source_app\":").append(jsonStr(SOURCE_APP)).append(',')
            append("\"effective_time_frame\":{\"date_time\":").append(jsonStr(row.timestampIso)).append("},")
            append("\"body\":{\"value\":").append(row.valueNum)
                .append(",\"unit\":").append(jsonStr(row.unit)).append("},")
            append("\"provenance\":").append(jsonStr(row.provenance)).append(',')
            append("\"loinc\":").append(jsonStr(row.loinc))
            append("}\n")
        }
    }

    private fun manifestJson(now: ZonedDateTime, since: LocalDate?, rows: List<Row>): String {
        val counts = SOURCE_TABLES.mapIndexed { idx, t ->
            jsonStr(t) + ":" + rows.count { it.tableIdx == idx }
        }
        return "{" +
            "\"format\":" + jsonStr(FORMAT) + "," +
            "\"version\":" + VERSION + "," +
            "\"exported_at\":" + jsonStr(now.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)) + "," +
            "\"source_app\":" + jsonStr(SOURCE_APP) + "," +
            "\"since\":" + (since?.let { jsonStr(it.toString()) } ?: "null") + "," +
            "\"files\":[" + jsonStr(ENTRY_CSV) + "," + jsonStr(ENTRY_JSONL) + "]," +
            "\"counts\":{" + counts.joinToString(",") + ",\"measurements_total\":" + rows.size + "}" +
            "}"
    }

    private fun jsonStr(s: String): String {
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
                else -> if (ch.code < 0x20) {
                    sb.append("\\u").append(ch.code.toString(16).padStart(4, '0'))
                } else {
                    sb.append(ch)
                }
            }
        }
        sb.append('"')
        return sb.toString()
    }

    private fun putEntry(zip: ZipOutputStream, name: String, content: String) {
        val entry = ZipEntry(name)
        // Детерминизм байтов архива: никакого «сейчас» в метаданных записи.
        entry.time = 0L
        zip.putNextEntry(entry)
        zip.write(content.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }
}
