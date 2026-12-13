package ru.myfit.health

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.InputStream
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.zip.ZipInputStream

/**
 * Tier 1 (ТЗ §6.2, M4-fix/BLOCKER): импорт РЕАЛЬНОГО GDPR-ZIP выгрузки Huawei
 * Health (`Me → Конфиденциальность → Запросить данные`). Схема сверена по
 * docs/DATA-SOURCES.md §2 (4 независимых парсера) и golden-фикстуре
 * tests/golden/huawei/ (структура — по MIT-фикстурам JordyThien/Huawei-Health-Importer):
 *
 *  - `Health detail data & description/` — JSON-МАССИВ записей
 *    `{type, appType, deviceCode, recordId, startTime, endTime, timeZone,
 *    samplePoints: [{key, value, startTime, endTime, unit}]}`; startTime —
 *    **epoch-ms число**, `timeZone` — смещение вида `+0300` (день считается
 *    в зоне записи через [DayKeys], порог 04:00); `value` — ЧИСЛО-СТРОКА или
 *    **embedded JSON** (вес `{bodyWeight, bodyFatRate}`, SpO2 `{avgSaturation}`,
 *    вода `{drinkWater}`, стресс `{score}`/`{stressScore}`). Ключ ЛЕЖИТ В
 *    samplePoint, не в record. Дублирующиеся samplePoints (дамп триплицирует)
 *    схлопываются ключом key+startTime+endTime.
 *  - `Sport per minute merged data & description/` — ГЛАВНЫЙ источник шагов:
 *    массив `[{recordDay, sportDataUserData: [{startTime, endTime, timeZone,
 *    sportBasicInfos: [{steps, distance, calorie}]}]}]`; записи триплицированы
 *    — дедуп (startTime,endTime,steps,distance,calorie) ОБЯЗАТЕЛЕН; `calorie`
 *    — условные единицы, конвертируем ÷100 с provenance-пометкой (см.
 *    [CALORIE_SCALE], отклонение по делителю ÷100–1000 зафиксировано).
 *  - `Motion path detail data & description/` — тренировки: totalSteps/
 *    totalDistance/totalCalories + GPS/HR в `;`-блобе `attribute` (атрибут не
 *    парсим — вне контракта M4); дедуп по pathId+startTime.
 *  - `.xls`-сводка (`SportsHealth data & description`) игнорируется ОСОЗНАННО
 *    (легаси-бинарь, данные дублируют JSON) — пометка в warnings отчёта.
 *  - Дамп может быть ZIP с паролем (AES) → [import] принимает пароль
 *    (net.lingala.zip4j); без пароля — обычный java.util.zip fallback.
 *
 * Запись: шаги → steps_daily(source='zip') через [StepStateStore] (priority
 * hc > manual > zip > sensor не ломаем); вес → weight_log UPSERT(day,source)
 * 'zip' (существующая day-collision-политика: последняя валидная запись дня
 * выигрывает, 'manual' — отдельная строка, не трогается). Сон/HR/RHR/SpO2/
 * вода/стресс/тренировки пишутся НЕ в таблицы (sleep_daily/vitals_daily
 * добавляет параллельная работа): они собираются в типизированный
 * [HuaweiImportMetrics] (суточные агрегаты), а запись — хук-параметр
 * [metricsWriter], который подключает родитель.
 *
 * Пустые/битые JSON и нечитаемый архив — graceful: файл в
 * [ImportReport.unrecognized] / русская строка в [ImportReport.warnings],
 * наружу исключение не выпускается.
 */
class HuaweiHealthZipImporter(
    private val gateway: SqlGateway,
    private val profile: () -> ImportProfile? = { null },
    /** Зона по умолчанию, если у записи нет поля timeZone. */
    private val zone: ZoneId = ZoneId.systemDefault(),
    /** Хук записи суточных метрик (sleep_daily/vitals_daily подключает родитель). */
    private val metricsWriter: HuaweiMetricsWriter? = null,
) {
    /** Рост/вес для оценок distance/kcal шагов; null — оценки не пишутся. */
    data class ImportProfile(val heightCm: Double, val weightKg: Double?)

    data class ImportReport(
        val stepDays: Int,
        val weightDays: Int,
        val recognizedFiles: List<String>,
        val unrecognized: List<String>,
        /** Суточные агрегаты метрик дампа (сон/HR/RHR/SpO2/вода/стресс/тренировки). */
        val metrics: HuaweiImportMetrics = HuaweiImportMetrics(),
        /** Русские пометки (калории ÷100, пропущенный .xls, битые файлы/архив). */
        val warnings: List<String> = emptyList(),
    )

    private val store = StepStateStore(gateway)

    /**
     * Импорт [zip] (поток SAF читает вызывающий на IO). [password] — пароль
     * AES-защиты дампа (Huawei присылает его письмом); null/пусто — чтение
     * обычным java.util.zip. Никогда не бросает: сбои — в [ImportReport.warnings]
     * и [ImportReport.unrecognized].
     */
    fun import(
        zip: InputStream,
        nowMs: Long = System.currentTimeMillis(),
        password: String? = null,
    ): ImportReport {
        val acc = Accumulator()
        runCatching { forEachEntry(zip, password) { name, bytes -> acc.entries += 1; ingest(name, bytes, nowMs, acc) } }
            .onFailure {
                acc.warnings += "Не удалось прочитать архив: возможно, это архив с паролем " +
                    "или повреждённый ZIP-файл полной выгрузки Huawei Health."
            }
        // JDK ZipInputStream на «мусоре» возвращает null вместо исключения →
        // молча ноль записей: считаем это нечитаемым архивом (graceful Fail).
        if (acc.entries == 0 && acc.warnings.none { "Не удалось прочитать архив" in it }) {
            acc.warnings += "Не удалось прочитать архив: возможно, это архив с паролем " +
                "или повреждённый ZIP-файл полной выгрузки Huawei Health."
        }
        val metrics = acc.toMetrics()
        val writer = metricsWriter
        if (writer != null && !metrics.isEmpty) {
            runCatching { writer.write(metrics) }
                .onFailure { acc.warnings += "Метрики импортированы, но их запись в базу не удалась." }
        }
        return ImportReport(
            stepDays = acc.stepDays,
            weightDays = acc.weightDays,
            recognizedFiles = acc.recognized,
            unrecognized = acc.unrecognized,
            metrics = metrics,
            warnings = acc.warnings,
        )
    }

    // ── чтение архива ────────────────────────────────────────────────────────

    private inline fun forEachEntry(
        zip: InputStream,
        password: String?,
        body: (name: String, data: ByteArray) -> Unit,
    ) {
        if (password.isNullOrEmpty()) {
            ZipInputStream(BufferedInputStream(zip)).use { zin ->
                while (true) {
                    val entry = zin.nextEntry ?: break
                    if (!entry.isDirectory) body(entry.name, zin.readBytes())
                    zin.closeEntry()
                }
            }
        } else {
            // zip4j требует random-access → поток во временный файл (дамп — сотни МБ,
            // на стеке не держим); AES-записи иначе чем через zip4j не открываются.
            val tmp = java.io.File.createTempFile("huawei_dump_", ".zip")
            try {
                zip.use { input -> tmp.outputStream().use { input.copyTo(it) } }
                net.lingala.zip4j.ZipFile(tmp, password.toCharArray()).use { zf ->
                    zf.fileHeaders.filterNot { it.isDirectory }.forEach { h ->
                        // Внутренний zip4j-поток не закрывает сам ZipFile, а .use на
                        // ZipFile уже гарантирует его закрытие.
                        zf.getInputStream(h).use { body(h.fileName, it.readBytes()) }
                    }
                }
            } finally {
                tmp.delete()
            }
        }
    }

    // ── разбор одного файла ──────────────────────────────────────────────────

    private fun ingest(name: String, bytes: ByteArray, nowMs: Long, acc: Accumulator) {
        val lower = name.lowercase()
        if (lower.endsWith(".xls") || lower.endsWith(".xlsx")) {
            // Осознанно игнорируем: легаси-сводка дублирует JSON-наборы (DATA-SOURCES §2).
            if (acc.warnings.none { ".xls" in it }) {
                acc.warnings += "Сводка .xls из архива пропущена (дублирует JSON-данные)."
            }
            return
        }
        if (!lower.endsWith(".json")) return
        val root = runCatching {
            val trimmed = bytes.toString(Charsets.UTF_8).trim()
            if (trimmed.isEmpty()) null
            else if (trimmed.startsWith("[")) JSONArray(trimmed) else JSONObject(trimmed)
        }.getOrNull()
        if (root == null) {
            acc.unrecognized += name
            acc.warnings += "Файл «$name» не разобран: пустой или повреждённый JSON."
            return
        }
        val records = flattenObjects(root)
        when {
            records.any { it.has("samplePoints") } -> ingestHealthDetail(name, records, nowMs, acc)
            records.any { it.has("sportDataUserData") } -> ingestSportMerged(name, records, nowMs, acc)
            records.any { it.has("totalSteps") || it.has("pathId") } -> ingestMotionPath(name, records, acc)
            else -> acc.unrecognized += name
        }
    }

    /** Массив/объект-обёртка → плоский список JSON-объектов-записей. */
    private fun flattenObjects(node: Any): List<JSONObject> = when (node) {
        is JSONArray -> buildList {
            for (i in 0 until node.length()) {
                when (val v = node.get(i)) {
                    is JSONObject -> add(v)
                    is JSONArray -> addAll(flattenObjects(v))
                    else -> Unit
                }
            }
        }
        is JSONObject -> {
            val wrapped = buildList {
                node.keys().forEach { k ->
                    val v = node.opt(k)
                    if (v is JSONArray) addAll(flattenObjects(v))
                }
            }
            if (wrapped.isNotEmpty()) wrapped else listOf(node)
        }
        else -> emptyList()
    }

    /** Зона записи: поле timeZone дампа («+0300»), иначе зона импортера. */
    private fun recordZone(o: JSONObject): ZoneId {
        val raw = o.optString("timeZone", "")
        val m = ZONE_OFFSET.matchEntire(raw.trim())
        return runCatching {
            m?.let { ZoneOffset.of("${it.groupValues[1]}${it.groupValues[2]}:${it.groupValues[3]}") } ?: zone
        }.getOrDefault(zone)
    }

    // ── Health detail data & description ─────────────────────────────────────

    private fun ingestHealthDetail(name: String, records: List<JSONObject>, nowMs: Long, acc: Accumulator) {
        var useful = false
        var weightKgByDay: Map<String, Pair<Double, Double?>> = emptyMap()
        for (record in records) {
            val points = record.opt("samplePoints") as? JSONArray ?: continue
            for (i in 0 until points.length()) {
                val sp = points.optJSONObject(i) ?: continue
                val key = sp.optString("key", "")
                if (key.isEmpty() || key !in KNOWN_HEALTH_KEYS) continue
                val startMs = sp.optLong("startTime", -1L).takeIf { it > 0 } ?: continue
                val endMs = sp.optLong("endTime", startMs).takeIf { it >= startMs } ?: startMs
                if (!acc.sampleSeen.add(Triple(key, startMs, endMs))) continue // дедуп триплов
                val day = DayKeys.dayKey(startMs, recordZone(if (sp.has("timeZone")) sp else record))
                useful = true
                when {
                    key in WEIGHT_KEYS -> {
                        val kg = embeddedNumber(sp.opt("value"), "bodyWeight", "weight")
                        if (kg != null && kg in WEIGHT_MIN_KG..WEIGHT_MAX_KG) {
                            val bf = embeddedNumber(sp.opt("value"), "bodyFatRate")
                            weightKgByDay = weightKgByDay + (day to (kg to bf)) // последняя дня выигрывает
                            if (bf != null) acc.bodyFatByDay[day] = bf
                        }
                    }
                    key in HR_KEYS -> embeddedNumber(sp.opt("value"))?.let { acc.hrByDay.add(day to it) }
                    key in REST_HR_KEYS -> embeddedNumber(sp.opt("value"))?.let { acc.restHrByDay[day] = it }
                    key in SPO2_KEYS ->
                        embeddedNumber(sp.opt("value"), "avgSaturation")?.let { acc.spo2ByDay.add(day to it) }
                    key in WATER_KEYS ->
                        embeddedNumber(sp.opt("value"), "drinkWater")?.let { acc.waterMlByDay.add(day to it) }
                    key in STRESS_KEYS ->
                        embeddedNumber(sp.opt("value"), "score", "stressScore")?.let { acc.stressByDay.add(day to it) }
                    key.startsWith("PROFESSIONAL_SLEEP_") -> {
                        val stage = key.removePrefix("PROFESSIONAL_SLEEP_")
                        if (stage !in SLEEP_STAGES) continue
                        val minutes = ((endMs - startMs) / 60_000L).toInt().coerceIn(0, MAX_SLEEP_SPAN_MIN)
                        acc.sleepBuilder.add(day, stage, minutes)
                    }
                    key == "SLEEP_RECORD" ->
                        acc.sleepBuilder.setMain(day, ((endMs - startMs) / 60_000L).toInt().coerceIn(0, MAX_SLEEP_SPAN_MIN))
                }
            }
        }
        if (!useful) {
            acc.unrecognized += name
            return
        }
        acc.recognized += name
        if (weightKgByDay.isNotEmpty()) {
            flushWeights(weightKgByDay, nowMs, acc)
        }
    }

    private fun flushWeights(byDay: Map<String, Pair<Double, Double?>>, nowMs: Long, acc: Accumulator) {
        for ((day, value) in byDay) {
            gateway.exec(
                """
                INSERT INTO weight_log (day, weight_kg, source, created_at)
                VALUES (?, ?, 'zip', ?)
                ON CONFLICT(day, source) DO UPDATE SET weight_kg = excluded.weight_kg,
                                                       created_at = excluded.created_at
                """.trimIndent(),
                listOf(day, value.first, nowMs),
            )
        }
        acc.weightDays += byDay.size
    }

    // ── Sport per minute merged data & description (главный источник шагов) ──

    private fun ingestSportMerged(name: String, records: List<JSONObject>, nowMs: Long, acc: Accumulator) {
        var useful = false
        val steps = LinkedHashMap<String, Long>()
        val distance = LinkedHashMap<String, Double>()
        val calories = LinkedHashMap<String, Double>()
        for (record in records) {
            val userData = record.opt("sportDataUserData") as? JSONArray ?: continue
            for (i in 0 until userData.length()) {
                val ud = userData.optJSONObject(i) ?: continue
                val infos = ud.opt("sportBasicInfos") as? JSONArray ?: continue
                for (j in 0 until infos.length()) {
                    val info = infos.optJSONObject(j) ?: continue
                    val startMs = ud.optLong("startTime", -1L).takeIf { it > 0 } ?: continue
                    val endMs = ud.optLong("endTime", startMs)
                    val st = (info.opt("steps") as? Number)?.toLong() ?: continue
                    val dist = (info.opt("distance") as? Number)?.toDouble() ?: 0.0
                    val cal = (info.opt("calorie") as? Number)?.toDouble() ?: 0.0
                    // Дедуп триплов дампа: ключ startTime+endTime+содержимое.
                    if (!acc.sportSeen.add("$startMs|$endMs|$st|$dist|$cal")) continue
                    val day = DayKeys.dayKey(startMs, recordZone(ud))
                    steps[day] = (steps[day] ?: 0L) + st
                    distance[day] = (distance[day] ?: 0.0) + dist
                    calories[day] = (calories[day] ?: 0.0) + cal
                    useful = true
                }
            }
        }
        if (!useful) {
            acc.unrecognized += name
            return
        }
        acc.recognized += name
        if (calories.values.any { it > 0.0 } &&
            acc.warnings.none { "условн" in it }
        ) {
            acc.warnings += "Калории из архива пересчитаны из условных единиц Huawei " +
                "делением на 100 (provenance: huawei_zip/100)."
        }
        val p = runCatching { profile() }.getOrNull()
        for ((day, totalSteps) in steps) {
            val stepsInt = totalSteps.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            val dumpDistance = distance[day]?.takeIf { it > 0.0 }
            val distanceM = dumpDistance ?: p?.let {
                runCatching { NeatEstimator.distanceMeters(stepsInt, it.heightCm) }.getOrNull()
            }
            // Калории дампа — условные единицы ÷100 (DATA-SOURCES §2); нет данных — NEAT-оценка.
            val dumpKcal = (calories[day] ?: 0.0) / CALORIE_SCALE
            val kcal = dumpKcal.takeIf { it > 0.0 } ?: p?.weightKg?.let {
                runCatching { NeatEstimator.activeKcal(stepsInt, p.heightCm, it) }.getOrNull()
            }
            if (store.upsertDaily(day, "zip", stepsInt, distanceM, kcal, nowMs)) {
                acc.stepDays += 1
            } else {
                acc.warnings += "День $day: шаги из архива не перезаписали более сильный источник."
            }
        }
    }

    // ── Motion path detail data & description (тренировки) ───────────────────

    private fun ingestMotionPath(name: String, records: List<JSONObject>, acc: Accumulator) {
        var useful = false
        for (path in records) {
            val startMs = path.optLong("startTime", -1L).takeIf { it > 0 } ?: continue
            val id = path.optString("pathId", "").ifEmpty {
                "${startMs}|${path.optLong("endTime", 0)}|${path.opt("totalSteps")}"
            }
            if (!acc.pathSeen.add(id)) continue // дамп триплицирует и тренировки
            acc.recognized += name
            useful = true
            acc.workouts += HuaweiWorkout(
                startTimeMs = startMs,
                sportType = (path.opt("sportType") as? Number)?.toInt(),
                steps = (path.opt("totalSteps") as? Number)?.toInt(),
                distanceM = (path.opt("totalDistance") as? Number)?.toDouble(),
                // totalCalories — те же условные единицы (÷100, provenance в notes).
                kcal = (path.opt("totalCalories") as? Number)?.toDouble()?.let { it / CALORIE_SCALE },
            )
        }
        if (!useful) acc.unrecognized += name
    }

    // ── значения samplePoint ─────────────────────────────────────────────────

    /**
     * Число из value: plain number / числовая строка / embedded JSON по одному
     * из [fields]. Битый embedded JSON возвращает null (graceful skip).
     */
    private fun embeddedNumber(raw: Any?, vararg fields: String): Double? = when (raw) {
        is Number -> raw.toDouble()
        is String -> {
            val t = raw.trim()
            if (t.startsWith("{")) {
                runCatching {
                    val o = JSONObject(t)
                    fields.firstNotNullOfOrNull { f -> (o.opt(f) as? Number)?.toDouble() }
                }.getOrNull()
            } else {
                t.toDoubleOrNull()
            }
        }
        else -> null
    }

    /** Промежуточное состояние одного вызова [import]. */
    private class Accumulator {
        var entries = 0
        var stepDays = 0
        var weightDays = 0
        val recognized = mutableListOf<String>()
        val unrecognized = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        val sampleSeen = mutableSetOf<Triple<String, Long, Long>>()
        val sportSeen = mutableSetOf<String>()
        val pathSeen = mutableSetOf<String>()
        val hrByDay = mutableListOf<Pair<String, Double>>()
        val restHrByDay = LinkedHashMap<String, Double>()
        val bodyFatByDay = LinkedHashMap<String, Double>()
        val spo2ByDay = mutableListOf<Pair<String, Double>>()
        val waterMlByDay = mutableListOf<Pair<String, Double>>()
        val stressByDay = mutableListOf<Pair<String, Double>>()
        val sleepBuilder = SleepBuilder()
        val workouts = mutableListOf<HuaweiWorkout>()

        fun toMetrics(): HuaweiImportMetrics = HuaweiImportMetrics(
            heartRateByDay = hrByDay.groupBy({ it.first }, { it.second }).mapValues { (_, v) ->
                HrAggregate(
                    avgBpm = v.average(),
                    minBpm = v.min().toInt(),
                    maxBpm = v.max().toInt(),
                )
            },
            restingHeartRateByDay = restHrByDay.toMap(),
            bodyFatPctByDay = bodyFatByDay.toMap(),
            spo2ByDay = spo2ByDay.groupBy({ it.first }, { it.second })
                .mapValues { (_, v) -> v.average() },
            waterMlByDay = waterMlByDay.groupBy({ it.first }, { it.second })
                .mapValues { (_, v) -> v.sum() },
            stressByDay = stressByDay.groupBy({ it.first }, { it.second })
                .mapValues { (_, v) -> v.average() },
            sleepByDay = sleepBuilder.toMap(),
            workouts = workouts.toList(),
            provenanceNotes = listOf(
                "kcal: условные единицы Huawei ÷${HuaweiHealthZipImporter.CALORIE_SCALE_INT} (provenance huawei_zip/100)",
                "weight: weight_log(source='zip'), последняя запись суток",
            ),
        )
    }

    /** Накопитель суточных агрегатов сна (минуты стадий + основной сон). */
    private class SleepBuilder {
        private val stages = LinkedHashMap<String, MutableMap<String, Int>>()
        private val main = LinkedHashMap<String, Int>()

        fun add(day: String, stage: String, minutes: Int) {
            val perDay = stages.getOrPut(day) { LinkedHashMap() }
            perDay[stage] = (perDay[stage] ?: 0) + minutes
        }

        fun setMain(day: String, minutes: Int) {
            main[day] = minutes
        }

        fun toMap(): Map<String, HuaweiSleepAggregate> {
            val days = (stages.keys + main.keys).sorted()
            return days.associateWith { day ->
                val s = stages[day].orEmpty()
                HuaweiSleepAggregate(
                    deepMin = s["DEEP"] ?: 0,
                    shallowMin = s["SHALLOW"] ?: 0,
                    remMin = s["DREAM"] ?: 0,
                    awakeMin = s["WAKE"] ?: 0,
                    napMin = s["NOON"] ?: 0,
                    mainSleepMin = main[day] ?: 0,
                )
            }
        }
    }

    companion object {
        /** Делитель условных единиц calorie дампа (DATA-SOURCES §2: ÷100–1000, заморожено 100). */
        const val CALORIE_SCALE = 100.0
        const val CALORIE_SCALE_INT = 100

        const val WEIGHT_MIN_KG = 20.0
        const val WEIGHT_MAX_KG = 400.0

        /** Защита от мусорных спанов сна (>48 ч — явный мусор дампа). */
        const val MAX_SLEEP_SPAN_MIN = 48 * 60

        private val ZONE_OFFSET = Regex("""^([+-])(\d{2})(\d{2})$""")

        val WEIGHT_KEYS = setOf("WEIGHT_BODYFAT_BROAD")
        val HR_KEYS = setOf("DATA_POINT_DYNAMIC_HEARTRATE", "DYNAMIC_HEART_RATE")
        val REST_HR_KEYS = setOf("DATA_POINT_NEW_REST_HEARTRATE", "DATA_POINT_REST_HEARTRATE", "RESTING_HEART_RATE")
        val SPO2_KEYS = setOf("BLOOD_OXYGEN_SATURATION")
        val WATER_KEYS = setOf("DRINK_WATER")
        val STRESS_KEYS = setOf("STRESS_DATA", "STRESS")
        val SLEEP_STAGES = setOf("SHALLOW", "DEEP", "DREAM", "WAKE", "NOON")

        /**
         * Ключи samplePoint, по которым файл считается распознанным. Шум
         * (USER_HEIGHT, будильники ЧСС, EXERCISE_INTENSITY и т.п.) участвует
         * только как признак «наш формат» — значения не пишутся.
         */
        val KNOWN_HEALTH_KEYS: Set<String> = WEIGHT_KEYS + HR_KEYS + REST_HR_KEYS +
            SPO2_KEYS + WATER_KEYS + STRESS_KEYS +
            SLEEP_STAGES.map { "PROFESSIONAL_SLEEP_$it" }.toSet() +
            setOf("SLEEP_RECORD") +
            setOf(
                "USER_HEIGHT", "SLEEP_GOAL", "SPORT_GOAL_ACHIEVEMENT_DATA", "ACTIVE_HOUR",
                "EXERCISE_INTENSITY", "HEART_RATE_RISE_ALARM", "HIGH_HEART_RATE",
                "LOW_HEART_RATE", "BRADYCARDIA_ALARM",
            )
    }
}

/**
 * Хук записи суточных метрик дампа в таблицы (sleep_daily/vitals_daily
 * подключает родитель — таблиц в схеме V01 нет). null — метрики только в отчёте.
 */
fun interface HuaweiMetricsWriter {
    fun write(metrics: HuaweiImportMetrics)
}

/**
 * Типизированный результат импорта метрик (M4-fix): сутки 'YYYY-MM-DD' →
 * агрегат. Ключи дней — по зоне записи дампа, порог 04:00 ([DayKeys]).
 */
data class HuaweiImportMetrics(
    val heartRateByDay: Map<String, HrAggregate> = emptyMap(),
    val restingHeartRateByDay: Map<String, Double> = emptyMap(),
    /** % жира из WEIGHT_BODYFAT_BROAD (bodyFatRate), последнее значение суток. */
    val bodyFatPctByDay: Map<String, Double> = emptyMap(),
    /** SpO2 %, среднее по суткам. */
    val spo2ByDay: Map<String, Double> = emptyMap(),
    /** Вода, мл, сумма по суткам. */
    val waterMlByDay: Map<String, Double> = emptyMap(),
    /** Стресс, средний балл по суткам. */
    val stressByDay: Map<String, Double> = emptyMap(),
    val sleepByDay: Map<String, HuaweiSleepAggregate> = emptyMap(),
    val workouts: List<HuaweiWorkout> = emptyList(),
    /** Как нормализованы значения (калории ÷100 и т.п.). */
    val provenanceNotes: List<String> = emptyList(),
) {
    val isEmpty: Boolean
        get() = heartRateByDay.isEmpty() && restingHeartRateByDay.isEmpty() &&
            bodyFatPctByDay.isEmpty() && spo2ByDay.isEmpty() && waterMlByDay.isEmpty() &&
            stressByDay.isEmpty() && sleepByDay.isEmpty() && workouts.isEmpty()
}

data class HrAggregate(val avgBpm: Double, val minBpm: Int, val maxBpm: Int)

/** Стадии сна в минутах (ночь принадлежит суткам по началу спана, порог 04:00).
 * M4.6 стык: имя HuaweiSleepAggregate (не SleepAggregate) — в пакете уже есть
 * суточный агрегат M4.5 (HcSleepReader.SleepAggregate), коллизия в одном пакете. */
data class HuaweiSleepAggregate(
    val deepMin: Int = 0,
    val shallowMin: Int = 0,
    val remMin: Int = 0,
    val awakeMin: Int = 0,
    /** Дневной сон. */
    val napMin: Int = 0,
    /** Основной сон из SLEEP_RECORD (полный спан), 0 — записи нет. */
    val mainSleepMin: Int = 0,
)

/** Тренировка из Motion path (запись в таблицы — вне M4, только метрики). */
data class HuaweiWorkout(
    val startTimeMs: Long,
    val sportType: Int?,
    val steps: Int?,
    val distanceM: Double?,
    /** Ккал после ÷100 (см. provenance). */
    val kcal: Double?,
)
