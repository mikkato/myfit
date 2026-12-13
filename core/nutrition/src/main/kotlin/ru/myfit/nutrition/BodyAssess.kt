package ru.myfit.nutrition

import org.json.JSONObject
import ru.myfit.model.BfSource
import ru.myfit.model.Sex
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.roundToInt

/**
 * Локальная оценка состава тела (ТЗ §3.3/§5.5, v1.1 усечена: без фото-оценок):
 *  — % жира по окружностям US Navy (ручной ввод neck/waist/hip, формулы и
 *    константы — дословно из ТЗ §3.3, clamp результата 3..70 %);
 *  — EMA-7 тренд дневного веса из weight_log (ТЗ §9.1 «EMA-7 тренд»);
 *  — детектор плато: 14 дней, |Δ| < 5 % (баннер «14 дней без движения (±5 %)»,
 *    ТЗ §9.1/§9.2 v1.1 A-M4);
 *  — класс ИМТ (шкала under|normal|over|obese — ТЗ §5.5, пороги ВОЗ 18.5/25/30).
 * Чистый Kotlin; весовая часть — через SqlGateway (М1-паттерн DiaryRepository).
 */

/** Класс ИМТ (enum-значения схемы assess_json и UI-классы ТЗ §5.5). */
enum class BmiClass(val dbKey: String) {
    UNDER("under"),
    NORMAL("normal"),
    OVER("over"),
    OBESE("obese"),
    ;

    companion object {
        fun fromKey(key: String): BmiClass? = entries.firstOrNull { it.dbKey == key }
    }
}

object BodyAssess {

    /** Замороженный clamp результата US Navy (ТЗ: правдоподобный диапазон % жира). */
    const val BF_MIN = 3.0
    const val BF_MAX = 70.0

    /**
     * % жира US Navy (метод окружностей, константы — дословно ТЗ §3.3, см; log10):
     * ♂ `495/(1.0324 − 0.19077·log10(живот−шея) + 0.15456·log10(рост)) − 450`
     * ♀ `495/(1.29579 − 0.35004·log10(живот+бедро−шея) + 0.221·log10(рост)) − 450`
     * Результат clamp'ится в 3..70. Требует waist > neck (иначе аргумент log10
     * ≤ 0 и формула неопределима) → null. hipCm обязателен только для ♀.
     */
    fun usNavyBodyFatPct(
        sex: Sex,
        heightCm: Double,
        neckCm: Double,
        waistCm: Double,
        hipCm: Double?,
    ): Double? {
        val v = when (sex) {
            Sex.MALE -> {
                if (waistCm <= neckCm || heightCm <= 0) return null
                495.0 / (1.0324 - 0.19077 * log10(waistCm - neckCm) +
                    0.15456 * log10(heightCm)) - 450.0
            }
            Sex.FEMALE -> {
                if (hipCm == null || waistCm + hipCm <= neckCm || heightCm <= 0) return null
                495.0 / (1.29579 - 0.35004 * log10(waistCm + hipCm - neckCm) +
                    0.221 * log10(heightCm)) - 450.0
            }
        }
        if (v.isNaN() || v.isInfinite()) return null
        return v.coerceIn(BF_MIN, BF_MAX)
    }

    /** ИМТ = вес / рост² (м). */
    fun bmi(weightKg: Double, heightCm: Double): Double =
        weightKg / ((heightCm / 100.0) * (heightCm / 100.0))

    /**
     * Класс ИМТ по порогам ВОЗ (границы belong верхнему классу: 18.5→normal,
     * 25→over, 30→obese — «ниже 18.5»/«не ниже 25»/«не ниже 30»).
     */
    fun bmiClass(weightKg: Double, heightCm: Double): BmiClass {
        val i = bmi(weightKg, heightCm)
        return when {
            i < 18.5 -> BmiClass.UNDER
            i < 25.0 -> BmiClass.NORMAL
            i < 30.0 -> BmiClass.OVER
            else -> BmiClass.OBESE
        }
    }

    /**
     * EMA дневного веса с α = 2/(n+1), n = 7 (стандартный EMA-7; α заморожена
     * как 0.25). Идём по дням возрастая; первая точка = первое наблюдение.
     * input пуст → null.
     */
    fun ema7(weightsByDayAsc: List<Double>): Double? {
        if (weightsByDayAsc.isEmpty()) return null
        val alpha = 2.0 / (7.0 + 1.0)
        var ema = weightsByDayAsc.first()
        for (w in weightsByDayAsc.drop(1)) ema += alpha * (w - ema)
        return ema
    }

    /**
     * Детектор плато веса (ТЗ §9.2: «14 дней без движения (±5 %)»): по ряду
     * EMA-7 тренда за последние [windowDays]+1 наблюдений (включая самое
     * стартое как базу) |Δ| < 5 % от базового → true. Ряд короче окна → false
     * (о плато судить рано). Ряд — значения EMA на день, по возрастанию дат.
     */
    fun isPlateau(emaTrendAsc: List<Double>, windowDays: Int = 14, relEps: Double = 0.05): Boolean {
        if (emaTrendAsc.size < windowDays + 1) return false
        val window = emaTrendAsc.takeLast(windowDays + 1)
        val base = window.first()
        if (base <= 0) return false
        return window.all { abs(it - base) / base < relEps }
    }

    /**
     * Одна точка ряда веса (для плато-детектора). День 'YYYY-MM-DD' + вес.
     * Дубли дней (разные source в weight_log) схлопываются средним — EMA
     * определён на один вес на день.
     */
    data class WeightPoint(val day: String, val weightKg: Double)

    /** Ряд: схлопнуть дубли по дню (среднее), отсортировать по дню возр. */
    fun collapseByDay(points: List<WeightPoint>): List<WeightPoint> =
        points.groupBy { it.day }
            .map { (day, ps) -> WeightPoint(day, ps.sumOf { it.weightKg } / ps.size) }
            .sortedBy { it.day }

    /**
     * EMA-7 тренд веса из weight_log поверх SqlGateway (ТЗ §4.7; rows — все
     * source; дубли дней — среднее). Возвращает ряд EMA на каждый день
     * (по возрастанию дат) — готовый вход [isPlateau] и графика.
     */
    fun emaTrendFromWeightLog(gateway: SqlGateway): List<Double> {
        val rows = gateway.query(
            "SELECT day, weight_kg FROM weight_log ORDER BY day ASC",
        )
        val collapsed = collapseByDay(
            rows.map { WeightPoint(it[0] as String, (it[1] as Number).toDouble()) },
        )
        if (collapsed.isEmpty()) return emptyList()
        val alpha = 2.0 / (7.0 + 1.0)
        val out = ArrayList<Double>(collapsed.size)
        var ema = collapsed.first().weightKg
        out += ema
        for (p in collapsed.drop(1)) {
            ema += alpha * (p.weightKg - ema)
            out += ema
        }
        return out
    }

    /**
     * Плато по weight_log одним вызовом: EMA-ряд + окно 14 дней, Δ<5 % (ТЗ §9.1
     * A-M4). <windowDays+1 наблюдений — false.
     */
    fun isPlateauFromWeightLog(gateway: SqlGateway, windowDays: Int = 14): Boolean =
        isPlateau(emaTrendFromWeightLog(gateway), windowDays)

    /** Округление до 0.1 (для отображения BF%/веса — как в Norms). */
    fun round1(v: Double): Double = (v * 10).roundToInt() / 10.0

    // ── Визуальная оценка по фото (ТЗ §5.5 v1.1 усечена: ИМТ-класс + BF-диапазон;
    //    face/somatype/est_measurevements вырезаны cut-листом — НЕ реализуем) ──

    /** Кадр набора (body_photos.kind, ТЗ §4.7b): порядок заморожен front→back. */
    enum class PhotoKind(val dbKey: String, val labelRu: String) {
        FRONT("front", "Спереди"),
        BACK("back", "Сзади"),
        ;

        companion object {
            fun fromKey(key: String): PhotoKind? = entries.firstOrNull { it.dbKey == key }
        }
    }

    /** Локальное расширение диапазона модели, п.п. (ТЗ §5.5: «расширяем на ±6 п.п.»). */
    const val SPAN_EXPAND_PP = 6.0

    /** Возраст-гейт раздела (ТЗ §5.5: скрыт при возрасте < 16, self-reported). */
    const val MIN_AGE_YEARS = 16

    /** Раздел доступен по возрасту (гейт §5.5). */
    fun assessSectionVisibleForAge(ageYears: Int): Boolean = ageYears >= MIN_AGE_YEARS

    /** Версия шаблона промпта оценки (prompt_ver в body_photos, ТЗ §4.12). */
    const val PROMPT_VER = "ba-1"

    /** Температура extraction-промпта — замороженный ноль (§5.4). */
    const val TEMPERATURE = 0.0

    /** Телефон доверия (ТЗ §5.5 C-11) — обязан жить в промпте и в плашке «under». */
    const val HELPLINE_RU = "8-800-2000-122"

    /** Замороженный русский текст отказа модели (ТЗ §5.5 C-5, дословно). */
    const val REFUSAL_TEXT_RU =
        "Модель отказала в оценке. Попробуйте другую модель или заполните % жира вручную"

    /** Русский текст «не разобрался» (сырой текст модели не показываем, C-5). */
    const val UNPARSABLE_TEXT_RU =
        "Ответ модели не разобран как оценка. Попробуйте ещё раз или заполните % жира вручную"

    /** Промо-текст раздела (заморожен ТЗ §5.5 «честные рамки метода»). */
    const val DISCLAIMER_RU =
        "Оценка по фото — грубая подсказка с ошибкой более 10 пунктов. " +
            "Точные цифры — весы и сантиметр; AI помогает на старте"

    /**
     * Маркеры отказа hosted-vision на фото тела (C-5: HTTP 200 с текстом
     * отказа вместо JSON). Нижняя строка, подстрока; только формулировки
     * отказа рассматривать фото/тело/людей — не любая тревожная фраза.
     */
    val REFUSAL_MARKERS: List<String> = listOf(
        "я не могу оценить", "не могу оценить", "не могу анализировать",
        "не могу описывать", "не могу обрабатывать", "не могу просматривать",
        "не могу рассматривать", "не могу смотреть", "не в состоянии оценить",
        "отказываюсь",
        "i can't", "i cannot", "i am unable", "i'm unable", "unable to analyze",
        "unable to assess", "unable to describe", "can't analyze", "cannot analyze",
        "can't assess", "cannot assess", "i won't", "will not be able",
        "against my", "not able to view", "can't view", "cannot view",
        "content policy", "usage policy", "safety policy", "not appropriate for me",
    )

    /** Диапазон BF из ответа модели (сырой, до локального расширения ±6 п.п.). */
    data class BfEstRange(val value: Double?, val rangeLow: Double, val rangeHigh: Double)

    /** Разобранная и провалидированная оценка (только усечённая схема §5.5). */
    data class PhotoAssessment(
        /** Класс ИМТ из ответа модели (битый/отсутствующий → null + warning). */
        val bmiClass: BmiClass?,
        /** BF-диапазон, УЖЕ расширенный локально на ±[SPAN_EXPAND_PP] п.п.; null — «не видно». */
        val bf: BfEstRange?,
        /** Сводная уверенность 0..1 — только UI-подсказка (некалиброван, C-3). */
        val confidence: Double?,
        /** Русские предупреждения по отброшенным/битым полям (битое → null, не догадка). */
        val warnings: List<String>,
    )

    /** Исход оценки: успех / отказ модели (C-5) / не разобрано (мусор). */
    sealed interface AssessOutcome {
        data class Success(val assessment: PhotoAssessment) : AssessOutcome
        /** C-5: HTTP 200 с текстом отказа → русское состояние, сырой текст скрываем. */
        data class Refused(val reasonRu: String) : AssessOutcome
        data class Unparsable(val reasonRu: String) : AssessOutcome
    }

    /**
     * Системный промпт vision-оценки (усечённая схема ТЗ §5.5: только тело,
     * диапазоны а не точка, «ничего не видно — null», телефон доверия при
     * классе under; temp=0, json_mode). Кадров лица нет — cut-лист v1.1.
     */
    fun systemPrompt(): String = buildString {
        appendLine("Ты — русскоязычный помощник приложения MyFit по визуальной оценке состава тела. Ты не ставишь диагнозов и не даёшь медицинских рекомендаций.")
        appendLine("Тебе переданы одно или два фото тела взрослого человека (вид спереди и/или сзади) — только тело, без лица. Оцени состав тела ПРИБЛИЗИТЕЛЬНО.")
        appendLine("Обязательное условие: не выдумывай. Если признак не виден — верни для него null. Проценты жира возвращай ТОЛЬКО широким диапазоном range_low/range_high, никогда одной точкой.")
        appendLine("Оценка приблизительная и не является медицинской: ошибка может превышать 10 процентных пунктов.")
        appendLine("Если класс ИМТ получается 'under' или по фото/контексту заметен нездоровый фокус на теле, мягко предложи обратиться на телефон доверия $HELPLINE_RU.")
        appendLine("Не используй слова «толстый», «жирный», «поправиться» — только нейтральные классы.")
        appendLine("Формат ответа — строго JSON без пояснений, только это:")
        append("{\"body\":{\"bmi_class\":\"under|normal|over|obese\",\"body_fat_pct_est\":{\"value\":число или null,\"range_low\":число,\"range_high\":число},\"posture\":{\"anterior_tilt\":true|false|null,\"lumbar_sway\":true|false|null,\"shoulders\":\"sym|asym|null\"},\"confidence\":0..1}}")
        appendLine()
        append("Правила схемы: bmi_class — одно из under, normal, over, obese или null; range_low и range_high — проценты жира (range_low не больше range_high); confidence — число от 0 до 1 или null.")
    }

    /** Пользовательская часть промпта: антропометрия для калибровки ИМТ-класса. */
    fun userPrompt(weightKg: Double?, heightCm: Double?): String = buildString {
        val anthropo = if (weightKg != null && heightCm != null) {
            " Известны рост ${round1(heightCm)} см и вес ${round1(weightKg)} кг — учти их при классе ИМТ."
        } else {
            ""
        }
        append("Оцени тело на фото в заданном JSON-формате.$anthropo")
    }

    /** Поля json_mode для chat-completions payload (схема усечённая, §5.5). */
    fun jsonModeFields(): Map<String, Any?> {
        val format = mapOf(
            "type" to "json_schema",
            "json_schema" to mapOf(
                "name" to "myfit_body_assess",
                "strict" to true,
                "schema" to mapOf(
                    "type" to "object",
                    "properties" to mapOf(
                        "body" to mapOf(
                            "type" to "object",
                            "properties" to mapOf(
                                "bmi_class" to mapOf(
                                    "type" to "string",
                                    "enum" to BmiClass.entries.map { it.dbKey },
                                ),
                                "body_fat_pct_est" to mapOf(
                                    "type" to "object",
                                    "properties" to mapOf(
                                        "value" to mapOf("type" to "number"),
                                        "range_low" to mapOf("type" to "number"),
                                        "range_high" to mapOf("type" to "number"),
                                    ),
                                    "required" to listOf("range_low", "range_high"),
                                ),
                                "confidence" to mapOf("type" to "number"),
                            ),
                        ),
                    ),
                ),
            ),
        )
        return mapOf(
            "response_format" to format,
            "temperature" to TEMPERATURE,
            "_prompt_ver" to PROMPT_VER,
        )
    }

    /**
     * Разбор ответа vision-модели (паттерн §5.4: salvage из markdown, толерантный
     * парсер, битое → null + warning; С-5: маркеры отказа → [AssessOutcome.Refused]
     * с замороженным русским текстом, сырой текст модели не показываем никогда).
     */
    fun parseAssessOutcome(rawAnswer: String): AssessOutcome {
        val lower = rawAnswer.lowercase()
        if (REFUSAL_MARKERS.any { lower.contains(it) }) {
            return AssessOutcome.Refused(REFUSAL_TEXT_RU)
        }
        val json = salvageAssessJson(rawAnswer)
            ?: return AssessOutcome.Unparsable(UNPARSABLE_TEXT_RU)
        val body = json.optJSONObject("body")
            ?: return AssessOutcome.Unparsable(UNPARSABLE_TEXT_RU)

        val warnings = mutableListOf<String>()

        val bmiClass = when (val key = body.optString("bmi_class").trim().lowercase()) {
            "", "null" -> {
                warnings += "Класс ИМТ не определён моделью"
                null
            }
            else -> BmiClass.fromKey(key) ?: run {
                warnings += "Класс ИМТ «$key» вне шкалы, отброшен"
                null
            }
        }

        val bf = parseBfEst(body.optJSONObject("body_fat_pct_est"), warnings)

        val confidence = body.numberOrNull("confidence")
            ?.takeIf { it in 0.0..1.0 }
            ?: body.numberOrNull("confidence")?.let {
                warnings += "Уверенность вне 0–1, отброшена"
                null
            }

        return AssessOutcome.Success(PhotoAssessment(bmiClass, bf, confidence, warnings))
    }

    /** BF-оценка: гейты C-2/C-4 — битое поле → null (не догадка), диапазон clamp'ится. */
    private fun parseBfEst(est: JSONObject?, warnings: MutableList<String>): BfEstRange? {
        if (est == null) {
            warnings += "Диапазон % жира не определён моделью"
            return null
        }
        val low = est.numberOrNull("range_low")
        val high = est.numberOrNull("range_high")
        if (low == null || high == null) {
            warnings += "Диапазон % жира неполный, отброшен"
            return null
        }
        if (low > high) {
            warnings += "Диапазон % жира перевёрнут, отброшен"
            return null
        }
        val value = est.numberOrNull("value")?.takeIf { it in BF_MIN..BF_MAX }
            ?: est.numberOrNull("value")?.let {
                warnings += "Точка % жира вне правдоподобного диапазона, отброшена"
                null
            }
        val (wLow, wHigh) = widenBfRange(low.coerceIn(BF_MIN, BF_MAX), high.coerceIn(BF_MIN, BF_MAX))
        return BfEstRange(value, wLow, wHigh)
    }

    /** Расширение диапазона модели на ±[SPAN_EXPAND_PP] п.п. с clamp'ом 3..70 (ТЗ §5.5 C-6). */
    fun widenBfRange(low: Double, high: Double): Pair<Double, Double> =
        (low - SPAN_EXPAND_PP).coerceIn(BF_MIN, BF_MAX) to
            (high + SPAN_EXPAND_PP).coerceIn(BF_MIN, BF_MAX)

    /** Salvage: первый сбалансированный `{...}` с ключом `body` (фенсы снимаются). */
    internal fun salvageAssessJson(raw: String): JSONObject? {
        val text = raw.replace(Regex("```(?:json|JSON)?"), " ")
        var i = 0
        while (i < text.length) {
            if (text[i] == '{') {
                val end = matchAssessBrace(text, i)
                if (end > 0) {
                    val candidate = text.substring(i, end + 1)
                    val parsed = runCatching { JSONObject(candidate) }.getOrNull()
                    if (parsed != null && parsed.has("body")) return parsed
                    i = end
                } else {
                    i++
                }
            } else {
                i++
            }
        }
        return null
    }

    private fun matchAssessBrace(s: String, start: Int): Int {
        var depth = 0
        var inString = false
        var esc = false
        var i = start
        while (i < s.length) {
            val c = s[i]
            when {
                esc -> esc = false
                inString && c == '\\' -> esc = true
                c == '"' -> inString = !inString
                inString -> Unit
                c == '{' -> depth++
                c == '}' -> {
                    depth--
                    if (depth == 0) return i
                }
            }
            i++
        }
        return -1
    }

    private fun JSONObject.numberOrNull(key: String): Double? =
        if (has(key) && !isNull(key)) optDouble(key, Double.NaN).takeIf { !it.isNaN() } else null

    // ── Дельта-логика применения в profiles (ТЗ §5.5 C-1, ручное > оценка) ────

    /** Вердикт кнопки «Применить к профилю» (в БД не пишем — решает родитель). */
    enum class BfApplyVerdict {
        /** Можно писать: поле пустовало или предыдущая оценка тоже из фото. */
        ALLOWED,

        /** Поле заполнено руками — требуется подтверждение «перезаписать». */
        NEEDS_OVERWRITE_CONFIRM,
        ;
    }

    /**
     * Применение из фото пишет `profiles.body_fat_pct` + `bf_source='photo'`
     * только если поле не заполнялось руками (ручное > оценка, ТЗ §5.5).
     * Повторное применение поверх фото — свободно; поверх ручного — только с
     * подтверждением «перезаписать» ([userConfirmedOverwrite]).
     */
    fun bfApplyVerdict(
        existingBfPct: Double?,
        existingSource: BfSource,
        userConfirmedOverwrite: Boolean = false,
    ): BfApplyVerdict {
        if (existingBfPct == null || existingSource == BfSource.PHOTO) {
            return BfApplyVerdict.ALLOWED
        }
        return if (userConfirmedOverwrite) {
            BfApplyVerdict.ALLOWED
        } else {
            BfApplyVerdict.NEEDS_OVERWRITE_CONFIRM
        }
    }
}
