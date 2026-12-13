package ru.myfit.health

import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * Tier 1 (ТЗ §6.2): импорт GDPR-ZIP выгрузки Huawei Health (Я → Настройки
 * конфиденциальности → «Запрос данных»; внутри JSON-файлы по папкам наборов,
 * НЕ CSV; точная схема зависит от версии/региона **[MED]** — парсим устойчиво).
 *
 * Strategy (чистый Kotlin, java.util.zip, без Android):
 *  - имя файла/пути содержит «step» → кандидат шагов: JSON-массив или объект с
 *    массивом записей вида {date|startTime|startDateTime, steps|value|totalSteps}
 *    (схемы {date, steps} и {startDateTime, value[]} по ТЗ §6.2);
 *  - имя содержит «weight» → кандидат веса: записи с числовым значением в кг
 *    ([WEIGHT_MIN_KG..WEIGHT_MAX_KG] — фильтр от пульса/шагов в value[]);
 *  - неизвестные поля терпим; непарсящиеся файлы — в [ImportReport.unrecognized]
 *    (UI показывает список с ручным выбором, ТЗ §6.2 Tier 1).
 *
 * Запись: steps_daily(source='zip') и weight_log(source='zip') (CHECK-схема V01;
 * 'huawei_zip' в CHECK нет — ключ 'zip', отклонение зафиксировано в отчёте).
 * Приоритет канонической строки дня — [StepPriority] (manual/hc не перетираем).
 */
class HuaweiHealthZipImporter(
    private val gateway: SqlGateway,
    private val profile: () -> ImportProfile? = { null },
) {
    /** Рост/вес для оценок distance/kcal шагов; null — оценки не пишутся. */
    data class ImportProfile(val heightCm: Double, val weightKg: Double?)

    data class ImportReport(
        val stepDays: Int,
        val weightDays: Int,
        val recognizedFiles: List<String>,
        val unrecognized: List<String>,
    )

    private val store = StepStateStore(gateway)

    fun import(zip: InputStream, nowMs: Long = System.currentTimeMillis()): ImportReport {
        var stepDays = 0
        var weightDays = 0
        val recognized = mutableListOf<String>()
        val unknown = mutableListOf<String>()

        ZipInputStream(zip.buffered()).use { zin ->
            while (true) {
                val entry = zin.nextEntry ?: break
                if (entry.isDirectory) continue
                val name = entry.name.lowercase()
                if (!name.endsWith(".json")) {
                    zin.closeEntry()
                    continue
                }
                val text = zin.readBytes().toString(Charsets.UTF_8)
                val root = runCatching { parseJsonRoot(text) }.getOrNull()
                val records = root?.let { flattenRecords(it) }?.takeIf { it.isNotEmpty() }
                val looksLikeSteps = records != null &&
                    (STEP_HINT in name || records.any { it.has("steps") || it.has("totalSteps") })
                val written = when {
                    records == null -> -1
                    looksLikeSteps -> importSteps(records, nowMs)
                    WEIGHT_HINT in name -> importWeights(records, nowMs)
                    else -> -1
                }
                // written == 0 = «JSON распарсился, но ни одной валидной записи» — unrecognized
                // (ТЗ §6.2 Tier 1: непарсящееся показываем списком с ручным выбором).
                if (written <= 0) {
                    unknown += entry.name
                } else if (looksLikeSteps) {
                    stepDays += written
                    recognized += entry.name
                } else {
                    weightDays += written
                    recognized += entry.name
                }
                zin.closeEntry()
            }
        }
        return ImportReport(stepDays, weightDays, recognized, unknown)
    }

    // ── парсинг ───────────────────────────────────────────────────────────────

    private fun parseJsonRoot(text: String): Any {
        val trimmed = text.trim()
        return if (trimmed.startsWith("[")) JSONArray(trimmed) else JSONObject(trimmed)
    }

    /**
     * Any JSON-поддерево → список записей-объектов: массивы разворачиваем
     * рекурсивно, объекты с полями даты — считаем записями, прочие объекты —
     * только если содержат массив записей (обёртка вроде {"data": [...]}).
     */
    private fun flattenRecords(node: Any): List<JSONObject> = when (node) {
        is JSONArray -> buildList {
            for (i in 0 until node.length()) {
                when (val v = node.get(i)) {
                    is JSONObject -> addAll(flattenRecords(v))
                    is JSONArray -> addAll(flattenRecords(v))
                    else -> Unit
                }
            }
        }
        is JSONObject -> {
            val direct = RECORD_DATE_KEYS.any { node.has(it) } &&
                (RECORD_VALUE_KEYS.any { node.has(it) })
            if (direct) listOf(node)
            else buildList {
                // Обёртка: проваливаемся в массив-значение.
                node.keys().forEach { key ->
                    val v = node.opt(key)
                    if (v is JSONArray) addAll(flattenRecords(v))
                }
            }
        }
        else -> emptyList()
    }

    /** Дата записи: 'YYYY-MM-DD' префикс у date/startTime/startDateTime. */
    private fun recordDay(o: JSONObject): String? {
        for (key in RECORD_DATE_KEYS) {
            val raw = o.optString(key, "")
            if (raw.length >= 10) {
                val day = raw.substring(0, 10)
                if (ISO_DAY.matches(day)) return day
            }
        }
        return null
    }

    /** Первое числовое поле записи по ключам значения (value может быть массивом — сумма). */
    private fun recordNumber(o: JSONObject): Double? {
        for (key in RECORD_VALUE_KEYS) {
            if (!o.has(key)) continue
            when (val v = o.opt(key)) {
                is Number -> return v.toDouble()
                is JSONArray -> if (v.length() > 0) {
                    val sum = (0 until v.length()).sumOf { (v.opt(it) as? Number)?.toDouble() ?: 0.0 }
                    if (sum > 0.0) return sum
                }
                is String -> v.trim().toDoubleOrNull()?.let { return it }
                else -> Unit
            }
        }
        return null
    }

    private fun stepOf(o: JSONObject): Int? {
        // Явные steps/totalSteps приоритетнее generic value (в weight-файлах value — кг).
        for (key in listOf("steps", "totalSteps")) {
            (o.opt(key) as? Number)?.let { return it.toInt() }
        }
        val v = recordNumber(o) ?: return null
        return if (v >= 0 && v <= MAX_PLAUSIBLE_STEPS && v == v.toLong().toDouble()) v.toInt() else null
    }

    private fun importSteps(records: List<JSONObject>, nowMs: Long): Int {
        // Суммируем повторные записи одного дня (в Huawei-экспортах день может
        // приходить кусками), distinctBy не подходит — коалесцируем в map.
        val byDay = LinkedHashMap<String, Long>()
        for (rec in records) {
            val day = recordDay(rec) ?: continue
            val steps = stepOf(rec) ?: continue
            if (steps < 0) continue
            byDay[day] = (byDay[day] ?: 0L) + steps
        }
        if (byDay.isEmpty()) return 0
        val p = runCatching { profile() }.getOrNull()
        for ((day, total) in byDay) {
            val steps = total.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            val distanceM = p?.let { runCatching { NeatEstimator.distanceMeters(steps, it.heightCm) }.getOrNull() }
            val kcal = p?.weightKg?.let { runCatching { NeatEstimator.activeKcal(steps, p.heightCm, it) }.getOrNull() }
            store.upsertDaily(day, "zip", steps, distanceM, kcal, nowMs)
        }
        return byDay.size
    }

    private fun importWeights(records: List<JSONObject>, nowMs: Long): Int {
        val byDay = LinkedHashMap<String, Double>()
        for (rec in records) {
            val day = recordDay(rec) ?: continue
            val kg = recordNumber(rec) ?: continue
            if (kg !in WEIGHT_MIN_KG..WEIGHT_MAX_KG) continue
            byDay[day] = kg // последняя запись дня выигрывает
        }
        if (byDay.isEmpty()) return 0
        for ((day, kg) in byDay) {
            gateway.exec(
                """
                INSERT INTO weight_log (day, weight_kg, source, created_at)
                VALUES (?, ?, 'zip', ?)
                ON CONFLICT(day, source) DO UPDATE SET weight_kg = excluded.weight_kg,
                                                       created_at = excluded.created_at
                """.trimIndent(),
                listOf(day, kg, nowMs),
            )
        }
        return byDay.size
    }

    companion object {
        private const val STEP_HINT = "step"
        private const val WEIGHT_HINT = "weight"
        private const val MAX_PLAUSIBLE_STEPS = 200_000
        const val WEIGHT_MIN_KG = 20.0
        const val WEIGHT_MAX_KG = 400.0

        private val ISO_DAY = Regex("""\d{4}-\d{2}-\d{2}""")

        // Кандидаты ключей даты (схемы варьируются версией/регионом — [MED], ТЗ §6.2).
        val RECORD_DATE_KEYS = listOf("date", "day", "startTime", "startDateTime", "endTime")
        val RECORD_VALUE_KEYS = listOf("steps", "totalSteps", "value", "weight", "weightKg")
    }
}
