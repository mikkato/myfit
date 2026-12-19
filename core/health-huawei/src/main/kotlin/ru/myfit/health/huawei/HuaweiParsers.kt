package ru.myfit.health.huawei

/**
 * Разбор ответов облака в понятные сутки. Ключ дня — 'YYYY-MM-DD' из recordDay
 * облака (YYYYMMDD/миллисекунды — оба формата бывают, как normalize_day в
 * эталоне). 0 и -1 в health-метриках — «часы не измеряли», не значение.
 */

/** Суточный итог активности из getSportsStat (строка sportType 0 — агрегат). */
data class HuaweiActivityDay(
    val day: String,
    val steps: Int?,
    val distanceM: Double?,
    val kcal: Double?,
    val activeHours: Int?,
)

/** Суточные витальные/сон из getHealthStat (все поля nullable — чего нет, того нет). */
data class HuaweiHealthDay(
    val day: String,
    val restingHr: Int?,
    val sleepDurationMin: Long?,
    val sleepDeepMin: Long?,
    val sleepLightMin: Long?,
    val sleepRemMin: Long?,
    val sleepAwakeMin: Long?,
)

/** Одно взвешивание с умных весов (getHealthData type 8, WEIGHT_BODYFAT_BROAD). */
data class HuaweiWeighIn(
    val day: String,
    val timeMs: Long,
    val weightKg: Double,
    val bodyFatPct: Double?,
) {
    companion object {
        /**
         * Разбор записей getHealthData(type 8): samplePoints с ключом
         * WEIGHT_BODYFAT_BROAD, value — JSON-строка измерения. Дедуп по 5-минутному
         * окну (весы шлют одно взвешивание дважды); conflictFlag 3 (весы не
         * узнали человека) и записи без роста — пропуск, как в эталоне.
         */
        fun parse(records: List<org.json.JSONObject>): List<HuaweiWeighIn> {
            data class Row(val ts: Long, val row: HuaweiWeighIn)
            val rows = mutableListOf<Row>()
            for (record in records) {
                val points = record.optJSONArray("samplePoints") ?: continue
                for (i in 0 until points.length()) {
                    val sp = points.optJSONObject(i) ?: continue
                    if (sp.optString("key") != "WEIGHT_BODYFAT_BROAD") continue
                    val value = runCatching {
                        org.json.JSONObject(sp.optString("value").ifBlank { "{}" })
                    }.getOrNull() ?: continue
                    val weight = value.optPositiveDouble("bodyWeight") ?: continue
                    if (value.optInt("conflictFlag", 0) == 3 ||
                        value.optPositiveDouble("height") == null
                    ) continue
                    val ts = sp.optLongOr("startTime", record.optLongOr("startTime", 0L))
                    if (ts <= 0) continue
                    val day = dayKeyFromMillis(ts) ?: continue
                    rows += Row(
                        ts,
                        HuaweiWeighIn(
                            day = day,
                            timeMs = ts,
                            weightKg = kotlin.math.round(weight * 100) / 100,
                            bodyFatPct = value.optPositiveDouble("bodyFatRate")
                                ?.let { kotlin.math.round(it * 10) / 10 },
                        ),
                    )
                }
            }
            rows.sortBy { it.ts }
            val out = mutableListOf<HuaweiWeighIn>()
            for (row in rows) {
                val prev = out.lastOrNull()
                if (prev != null && row.ts - prev.timeMs <= 5 * 60_000 &&
                    prev.weightKg == row.row.weightKg
                ) continue
                out += row.row
            }
            return out
        }
    }
}

/** Разбор getSportsStat: по одной строке-агрегату (sportType 0) на день. */
fun parseSportsStat(answer: org.json.JSONObject): Map<String, HuaweiActivityDay> {
    val out = LinkedHashMap<String, HuaweiActivityDay>()
    val rows = answer.optJSONArray("sportStat") ?: return out
    for (i in 0 until rows.length()) {
        val record = rows.optJSONObject(i) ?: continue
        val day = dayKey(record.opt("recordDay")) ?: continue
        val sportType = record.optLongOr("sportType", 0L).toInt()
        if (sportType != 0) continue // агрегат дня — единственная нужная строка
        val basic = record.optJSONObject("sportBasicInfo")
        val active = record.optJSONObject("activeHourBasic")
        out[day] = HuaweiActivityDay(
            day = day,
            steps = basic?.optLongOr("steps", -1L)?.takeIf { it >= 0 }?.toInt(),
            distanceM = basic?.optPositiveDouble("distance"),
            // calorie на проводе — милликилокалории (эталон: /1000).
            kcal = basic?.optPositiveDouble("calorie")?.let { it / 1000.0 },
            activeHours = active?.optLongOr("countActiveHour", -1L)?.takeIf { it >= 0 }?.toInt(),
        )
    }
    return out
}

/** Разбор getHealthStat: пульс покоя из heartRateTotal + стадии из professionalSleepTotal. */
fun parseHealthStat(answer: org.json.JSONObject): Map<String, HuaweiHealthDay> {
    val out = LinkedHashMap<String, HuaweiHealthDay>()

    fun row(day: String) = out.getOrPut(day) {
        HuaweiHealthDay(day, null, null, null, null, null, null)
    }

    val hrRows = answer.optJSONArray("heartRateTotal")
    if (hrRows != null) {
        for (i in 0 until hrRows.length()) {
            val record = hrRows.optJSONObject(i) ?: continue
            val day = dayKey(record.opt("recordDay")) ?: continue
            val basic = record.optJSONObject("heartRateBasic") ?: continue
            val resting = basic.optPositiveDouble("lastRestHeartRate")?.toInt()
            if (resting != null) out[day] = row(day).copy(restingHr = resting)
        }
    }

    val sleepRows = answer.optJSONArray("professionalSleepTotal")
    if (sleepRows != null) {
        for (i in 0 until sleepRows.length()) {
            val record = sleepRows.optJSONObject(i) ?: continue
            val day = dayKey(record.opt("recordDay")) ?: continue
            val s = record.optJSONObject("professionalSleep") ?: continue
            // Все стадии облако отдаёт в минутах (проверено по эталонному HA-клиенту).
            out[day] = row(day).copy(
                sleepDurationMin = s.optPositiveDouble("allSleepTime")?.toLong(),
                sleepDeepMin = s.optPositiveDouble("deepSleepTime")?.toLong(),
                sleepLightMin = s.optPositiveDouble("lightSleepTime")?.toLong(),
                sleepRemMin = s.optPositiveDouble("dreamTime")?.toLong(),
                sleepAwakeMin = s.optPositiveDouble("awakeTime")?.toLong(),
            )
        }
    }
    return out
}

/** recordDay облака → 'YYYY-MM-DD': принимает YYYYMMDD(int) и epoch-миллисекунды. */
internal fun dayKey(raw: Any?): String? = when (raw) {
    is Number -> dayKeyFromIntOrMillis(raw.toLong())
    is String -> raw.trim().toLongOrNull()?.let { dayKeyFromIntOrMillis(it) }
    else -> null
}

private fun dayKeyFromIntOrMillis(value: Long): String? = when {
    value in 1_000_000..99_999_999 -> { // YYYYMMDD
        val s = value.toString().padStart(8, '0')
        val y = s.substring(0, 4).toIntOrNull() ?: return null
        val m = s.substring(4, 6).toIntOrNull() ?: return null
        val d = s.substring(6, 8).toIntOrNull() ?: return null
        if (m !in 1..12 || d !in 1..31) null
        else "%04d-%02d-%02d".format(y, m, d)
    }
    value > 1_000_000_000_000L -> dayKeyFromMillis(value)
    else -> null
}

/** Epoch ms → локальный 'YYYY-MM-DD' (календарный день локальной зоны). */
internal fun dayKeyFromMillis(ms: Long): String? =
    runCatching {
        java.time.LocalDate.ofInstant(java.time.Instant.ofEpochMilli(ms), java.time.ZoneId.systemDefault()).toString()
    }.getOrNull()

internal fun org.json.JSONObject.optPositiveDouble(key: String): Double? =
    when (val raw = opt(key)) {
        is Number -> raw.toDouble().takeIf { it > 0 }
        is String -> raw.trim().toDoubleOrNull()?.takeIf { it > 0 }
        else -> null
    }

internal fun org.json.JSONObject.optLongOr(key: String, default: Long): Long =
    when (val raw = opt(key)) {
        is Number -> raw.toLong()
        is String -> raw.trim().toLongOrNull() ?: default
        else -> default
    }
