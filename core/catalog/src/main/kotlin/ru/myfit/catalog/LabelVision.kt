package ru.myfit.catalog

import org.json.JSONArray
import org.json.JSONObject

/**
 * «Фото этикетки» (ТЗ §5.4): шаблон json_mode-промпта + толерантный парсер
 * ответа LLM-vision + гейты правдоподобия C-2/C-3/C-4. Чистый Kotlin
 * (org.json — compileOnly на Android, testImplementation в хост-тестах):
 * без сети и Android — отправку и пиксели делает [LabelVisionClient].
 *
 * Конвейер парсинга (тот же подход, что `MealPlanParser`/`RecipeResolver`):
 *  1. salvage — вырезка первого сбалансированного `{...}` из markdown/текста;
 *  2. field-level salvage (C-2): битое/внегейтовое поле → null + метка
 *     suspect («проверьте цифру»), валидные поля идут в форму;
 *  3. нормализация `per: "serving"` → «на 100 г» при известной порции (§5.4);
 *  4. C-3: согласованность Б×4+Ж×9+У×4 с ккал в пределах ±20 %, иначе Poor;
 *  5. C-4: отказ модели / мусор / «всё пусто» → типизированный Reject с
 *     русской причиной; повтор запроса — только при полном провале парсинга
 *     (retryable=true, решение о повторе принимает [LabelVisionClient]).
 *
 * Температура extraction — замороженный ноль (§5.4, C-MINOR); версия
 * шаблона [PROMPT_VER] пишется вызывающим кодом в аудит-запись
 * (`product_sources.raw_json`, §4.12).
 */
object LabelVision {

    /** Версия шаблона промпта (ТЗ §4.12 prompt_ver, аудит-колонка). */
    const val PROMPT_VER = "lv-1"

    /** Температура extraction-промпта — замороженный ноль (§5.4, C-MINOR). */
    const val TEMPERATURE = 0.0

    // ── Гейты правдоподобия (ТЗ §5.4 п.3, v1.1 C-4; границы включительно) ────
    const val KCAL_PER_100G_MIN = 10.0
    const val KCAL_PER_100G_MAX = 950.0
    const val MACRO_MIN = 0.0
    const val MACRO_MAX = 100.0

    /** Верхняя граница суммы Б+Ж+У, г. */
    const val MACRO_SUM_MAX = 105.0
    const val SERVING_G_MIN = 1.0
    const val SERVING_G_MAX = 5000.0

    /**
     * Допуск согласованности Б×4+Ж×9+У×4 с ккал (C-3). Замороженные ±20 %:
     * предупреждает, но НЕ блокирует (форма всегда остаётся редактируемой).
     */
    const val CONSISTENCY_TOLERANCE = 0.20

    /**
     * Порог чипа «уверенность» — только UI-подсказка (§5.4 п.4: confidence
     * LLM некалиброван, на разбор решений НЕ влияет).
     */
    const val CONFIDENCE_HINT_THRESHOLD = 0.7

    // ── Канонические русские тексты (тесты сверяют буквально) ────────────────

    /** Подпись задизейбленного входа «Фото этикетки» (§5.4 п.2). */
    const val NEEDS_VISION_RU = "Нужна vision-модель в Настройках"

    /** Строка «проверьте цифры» — показывается ВСЕГДА (§5.4 п.4, C-3). */
    const val CHECK_DIGITS_RU = "Проверьте цифры: распознавание может ошибаться"

    /** Отказ модели (прочитываемый текст без JSON с маркерами отказа). */
    const val REFUSAL_RU = "Модель не смогла прочитать этикетку — переснимите фото"

    /** Полный провал парсинга (повтор с напоминанием делает клиент). */
    const val NO_JSON_RU = "Не удалось разобрать ответ модели"

    /** JSON разобран, но полезных значений нет. */
    const val NOTHING_RU = "На этикетке не удалось распознать ни одного значения — переснимите фото"

    /** Ужесточающее напоминание для ОДНОГО повтора (§5.4 п.3). */
    const val REFINE_REMINDER_RU =
        "Твой предыдущий ответ не удалось разобрать. Верни только один валидный " +
            "JSON-объект по схеме системного сообщения, без какого-либо текста вокруг него."

    /** Пример схемы в промпте (явные null — по ТЗ C-3 п.3). */
    const val SCHEMA_EXAMPLE_RU =
        "{\"name\":\"Творог 5%\",\"brand\":\"Пример\",\"serving_size_g\":null," +
            "\"per\":\"100g\",\"energy_kcal\":121,\"protein_g\":17.2,\"fat_g\":5," +
            "\"carbs_g\":1.8,\"sugars_g\":null,\"saturated_fat_g\":null," +
            "\"confidence\":0.9,\"warnings\":[]}"

    /**
     * Системная часть промпта (русский текст, жёсткий json_mode): только
     * значения с этикетки, отсутствующее поле — null, значения на 100 г.
     */
    val SYSTEM_PROMPT_RU: String = buildString {
        appendLine("Ты — считыватель пищевых этикеток приложения MyFit.")
        appendLine("Задача: по фотографии этикетки товара извлечь пищевую ценность и вернуть ТОЛЬКО JSON без пояснений и без markdown.")
        appendLine("Правила:")
        appendLine("1. Сообщай только значения, буквально напечатанные на этикетке. Не додумывай, не усредняй, не бери «средние» значения.")
        appendLine("2. Каждое отсутствующее или нечитаемое поле верни как null.")
        appendLine("3. Все числовые значения — на 100 г продукта. Если на этикетке ценность на порцию, а масса порции известна, пересчитай на 100 г и укажи serving_size_g.")
        appendLine("4. confidence — твоя уверенность 0..1; warnings — короткий список на русском, если что-то на этикетке неоднозначно.")
        appendLine("Схема ответа (пример, поля строго эти):")
        appendLine(SCHEMA_EXAMPLE_RU)
        append("energy_kcal — килокалории на 100 г; protein_g, fat_g, carbs_g, sugars_g, saturated_fat_g — граммы на 100 г; serving_size_g — масса порции в граммах; per — строка \"100g\".")
    }

    /** Пользовательская часть (без напоминания). */
    const val USER_PROMPT_RU = "Распознай пищевую ценность по фотографии этикетки. Ответь только JSON."

    /** Сборка пользовательской части с опциональным ужесточающим напоминанием. */
    fun userPrompt(extraReminder: String? = null): String =
        if (extraReminder.isNullOrBlank()) USER_PROMPT_RU else "$USER_PROMPT_RU\n\n$extraReminder"

    // ── Типы результата ───────────────────────────────────────────────────────

    /** Поля формы, которые гейты сочли подозрительными (подсветка в sheet). */
    enum class LabelField {
        NAME,
        BRAND,
        SERVING_G,
        KCAL_100G,
        PROTEIN_G,
        FAT_G,
        CARBS_G,
        SUGARS_G,
        SATURATED_G,
    }

    /**
     * Распознанные значения на 100 г (после salvage и нормализации per).
     * [suspectFields] — поля, обнулённые гейтами (в форму не подставляются
     * как доверенные, §5.4 п.3); [rawJson] — сырой текст ответа модели для
     * аудит-записи `product_sources.raw_json`.
     */
    data class LabelNutrition(
        val name: String? = null,
        val brand: String? = null,
        val servingSizeG: Double? = null,
        val kcalPer100g: Double? = null,
        val proteinG: Double? = null,
        val fatG: Double? = null,
        val carbsG: Double? = null,
        val sugarsG: Double? = null,
        val saturatedFatG: Double? = null,
        val confidence: Double? = null,
        val modelWarnings: List<String> = emptyList(),
        val suspectFields: Set<LabelField> = emptySet(),
        val gateWarnings: List<String> = emptyList(),
        val rawJson: String = "",
    )

    /**
     * Итог разбора: Ok — чисто; Poor — разобрано, но гейты C-2/C-3 сработали
     * ([gateWarningsRu] — поднявшиеся формулировки, поля редактируемы);
     * Reject — русский отказ, [retryable]=true только при полном провале
     * парсинга (один повтор с напоминанием, §5.4 п.3).
     */
    sealed interface LabelVisionOutcome {
        data class Ok(val nutrition: LabelNutrition) : LabelVisionOutcome
        data class Poor(val nutrition: LabelNutrition, val gateWarningsRu: List<String>) : LabelVisionOutcome
        data class Reject(val reasonRu: String, val retryable: Boolean = false) : LabelVisionOutcome
    }

    // ── Разбор ────────────────────────────────────────────────────────────────

    /** Полная цепочка: salvage → поля → per-нормализация → гейты → вердикт. */
    fun analyze(rawAnswer: String): LabelVisionOutcome {
        val text = rawAnswer.trim()
        if (text.isEmpty()) return LabelVisionOutcome.Reject(NO_JSON_RU, retryable = true)

        val json = extractJsonObject(text)
        if (json == null) {
            return if (looksLikeRefusal(text)) LabelVisionOutcome.Reject(REFUSAL_RU) else LabelVisionOutcome.Reject(NO_JSON_RU, retryable = true)
        }

        val suspect = linkedSetOf<LabelField>()
        val gateWarnings = mutableListOf<String>()

        val name = textOrNull(json, "name")
        if (name != null && name.length < 2) {
            suspect += LabelField.NAME
            gateWarnings += "Название выглядит обрезанным — проверьте его"
        }
        val brand = textOrNull(json, "brand")
        val perServing = textOrNull(json, "per")?.lowercase()?.contains("serving") == true

        var serving = gatedNumber(json, "serving_size_g", "serving_g", "weight_g", "portion_g",
            min = SERVING_G_MIN, max = SERVING_G_MAX, field = LabelField.SERVING_G,
            labelRu = "Масса порции", suspect = suspect, warnings = gateWarnings)

        // Значения на 100 г (пересчёт per:"serving" → 100 г при известной порции).
        var kcal = gatedNumber(json, "energy_kcal", "kcal", "kcal_per100", "energy",
            min = KCAL_PER_100G_MIN, max = KCAL_PER_100G_MAX, field = LabelField.KCAL_100G,
            labelRu = "Калорийность на 100 г", suspect = suspect, warnings = gateWarnings)
        var protein = gatedNumber(json, "protein_g", "protein",
            min = MACRO_MIN, max = MACRO_MAX, field = LabelField.PROTEIN_G,
            labelRu = "Белки", suspect = suspect, warnings = gateWarnings)
        var fat = gatedNumber(json, "fat_g", "fat",
            min = MACRO_MIN, max = MACRO_MAX, field = LabelField.FAT_G,
            labelRu = "Жиры", suspect = suspect, warnings = gateWarnings)
        var carbs = gatedNumber(json, "carbs_g", "carbs", "carbohydrates_g", "carbohydrates",
            min = MACRO_MIN, max = MACRO_MAX, field = LabelField.CARBS_G,
            labelRu = "Углеводы", suspect = suspect, warnings = gateWarnings)
        var sugars = gatedNumber(json, "sugars_g", "sugars",
            min = MACRO_MIN, max = MACRO_MAX, field = LabelField.SUGARS_G,
            labelRu = "Сахара", suspect = suspect, warnings = gateWarnings)
        var saturated = gatedNumber(json, "saturated_fat_g", "saturated_fat", "saturated",
            min = MACRO_MIN, max = MACRO_MAX, field = LabelField.SATURATED_G,
            labelRu = "Насыщенные жиры", suspect = suspect, warnings = gateWarnings)

        if (perServing && serving != null && serving >= SERVING_G_MIN) {
            val factor = 100.0 / serving
            kcal = kcal?.let { scale(it * factor, LabelField.KCAL_100G, KCAL_PER_100G_MIN, KCAL_PER_100G_MAX, "Калорийность на 100 г", suspect, gateWarnings) }
            protein = scale(protein?.let { it * factor }, LabelField.PROTEIN_G, MACRO_MIN, MACRO_MAX, "Белки", suspect, gateWarnings)
            fat = scale(fat?.let { it * factor }, LabelField.FAT_G, MACRO_MIN, MACRO_MAX, "Жиры", suspect, gateWarnings)
            carbs = scale(carbs?.let { it * factor }, LabelField.CARBS_G, MACRO_MIN, MACRO_MAX, "Углеводы", suspect, gateWarnings)
            sugars = scale(sugars?.let { it * factor }, LabelField.SUGARS_G, MACRO_MIN, MACRO_MAX, "Сахара", suspect, gateWarnings)
            saturated = scale(saturated?.let { it * factor }, LabelField.SATURATED_G, MACRO_MIN, MACRO_MAX, "Насыщенные жиры", suspect, gateWarnings)
            serving = null
        }

        // C-4: сумма Б+Ж+У (только когда все три прошли salvage).
        if (protein != null && fat != null && carbs != null) {
            val sum = protein + fat + carbs
            if (sum > MACRO_SUM_MAX) {
                gateWarnings += "Сумма белков, жиров и углеводов ${sum.toInt()} г превышает ${MACRO_SUM_MAX.toInt()} г — проверьте цифры"
                suspect += LabelField.PROTEIN_G
                suspect += LabelField.FAT_G
                suspect += LabelField.CARBS_G
            }
        }

        // C-3: согласованность макросов и калорийности (±20 %, предупреждение).
        val consistencyWarning = consistencyWarningRu(kcal, protein, fat, carbs)
        if (consistencyWarning != null) gateWarnings += consistencyWarning

        val confidenceRaw = numberOrNull(json, "confidence")
        val confidence = confidenceRaw?.takeIf { it in 0.0..1.0 }
        if (confidenceRaw != null && confidence == null) {
            gateWarnings += "Уверенность модели вне диапазона 0…1 — проигнорирована"
        }
        val modelWarnings = stringListOrNull(json.optJSONArray("warnings")) ?: emptyList()

        if (name == null && kcal == null && protein == null && fat == null && carbs == null) {
            return LabelVisionOutcome.Reject(NOTHING_RU)
        }

        val nutrition = LabelNutrition(
            name = name,
            brand = brand,
            servingSizeG = serving,
            kcalPer100g = kcal,
            proteinG = protein,
            fatG = fat,
            carbsG = carbs,
            sugarsG = sugars,
            saturatedFatG = saturated,
            confidence = confidence,
            modelWarnings = modelWarnings,
            suspectFields = suspect.toSet(),
            gateWarnings = gateWarnings.toList(),
            rawJson = rawAnswer,
        )
        return if (gateWarnings.isEmpty()) LabelVisionOutcome.Ok(nutrition)
        else LabelVisionOutcome.Poor(nutrition, gateWarnings.toList())
    }

    /**
     * Предупреждение C-3 (null — согласовано или данных мало): расчётное
     * Б×4+Ж×9+У×4 расходится с ккал больше чем на ±20 %.
     */
    fun consistencyWarningRu(kcal: Double?, protein: Double?, fat: Double?, carbs: Double?): String? {
        if (kcal == null || protein == null || fat == null || carbs == null) return null
        if (kcal <= 0.0) return null
        val estimated = protein * 4.0 + fat * 9.0 + carbs * 4.0
        val deviation = kotlin.math.abs(estimated - kcal)
        if (deviation <= kcal * CONSISTENCY_TOLERANCE) return null
        return "Возможна ошибка распознавания: белки×4 + жиры×9 + углеводы×4 " +
            "= ${estimated.toInt()} ккал расходится с ${kcal.toInt()} ккал более чем на ±20 %"
    }

    // ── Внутренние примитивы (host-тестируются напрямую) ─────────────────────

    /** Маркеры русского/английского отказа (текст без JSON → REFUSAL). */
    internal val REFUSAL_MARKERS = listOf(
        "не могу", "не удаётся", "не удалось", "не получается",
        "не видно", "неразборчив", "не читается", "невозможно прочитать",
        "не распознал", "i cannot", "i can't", "unable to",
    )

    internal fun looksLikeRefusal(text: String): Boolean {
        val lower = text.lowercase()
        return REFUSAL_MARKERS.any { lower.contains(it) }
    }

    /**
     * Salvage: первый сбалансированный `{...}` из markdown/текста
     * (фенс-блоки ``` снимаются, строки/escape учитываются — тот же скан,
     * что в MealPlanParser).
     */
    internal fun extractJsonObject(raw: String): JSONObject? {
        val text = raw.replace(Regex("```(?:json|JSON)?"), " ")
        var i = 0
        while (i < text.length) {
            if (text[i] == '{') {
                val end = matchBrace(text, i)
                if (end > 0) {
                    val candidate = text.substring(i, end + 1)
                    val parsed = runCatching { JSONObject(candidate) }.getOrNull()
                    if (parsed != null) return parsed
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

    /** Позиция закрывающей '}' парного '{' из [start] (строки/escape) или -1. */
    private fun matchBrace(s: String, start: Int): Int {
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

    /** Гейт + salvage одного поля: вне диапазона → null + suspect + warning. */
    private fun gatedNumber(
        json: JSONObject,
        vararg keys: String,
        min: Double,
        max: Double,
        field: LabelField,
        labelRu: String,
        suspect: MutableSet<LabelField>,
        warnings: MutableList<String>,
    ): Double? {
        val raw = numberOrNull(json, *keys) ?: return null
        if (raw in min..max) return raw
        suspect += field
        warnings += "$labelRu выглядит странно (${formatRu(raw)}) — проверьте цифру"
        return null
    }

    /** Повторный гейт после пересчёта per→100г. */
    private fun scale(
        value: Double?,
        field: LabelField,
        min: Double,
        max: Double,
        labelRu: String,
        suspect: MutableSet<LabelField>,
        warnings: MutableList<String>,
    ): Double? {
        if (value == null) return null
        if (value in min..max) return value
        if (field !in suspect) {
            suspect += field
            warnings += "$labelRu выглядит странно (${formatRu(value)}) — проверьте цифру"
        }
        return null
    }

    /** Первое присутствующее числовое поле: Number или строка со числом. */
    internal fun numberOrNull(json: JSONObject, vararg keys: String): Double? {
        for (key in keys) {
            if (!json.has(key) || json.isNull(key)) continue
            val parsed = when (val value = json.opt(key)) {
                is Number -> value.toDouble().takeIf { !it.isNaN() && !it.isInfinite() }
                is String -> parseLooseNumber(value)
                else -> null
            }
            if (parsed != null) return parsed
        }
        return null
    }

    /** Толерантное число из строки: запятая → точка, мусор («250 ккал») отсекается. */
    internal fun parseLooseNumber(text: String): Double? {
        val normalized = text.trim().replace(',', '.')
        normalized.toDoubleOrNull()?.let { return if (!it.isNaN() && !it.isInfinite()) it else null }
        val match = Regex("-?\\d+(?:\\.\\d+)?").find(normalized) ?: return null
        return match.value.toDoubleOrNull()?.takeIf { !it.isInfinite() }
    }

    private fun textOrNull(json: JSONObject, key: String): String? {
        if (!json.has(key) || json.isNull(key)) return null
        return json.optString(key).trim().takeIf { it.isNotEmpty() && it.lowercase() != "null" }
    }

    private fun stringListOrNull(array: JSONArray?): List<String>? {
        if (array == null) return null
        val result = mutableListOf<String>()
        for (i in 0 until array.length()) {
            val item = array.optString(i).trim()
            if (item.isNotEmpty()) result += item
        }
        return result
    }

    private fun formatRu(value: Double): String =
        if (value == value.toLong().toDouble()) value.toLong().toString()
        else value.toString()
}
