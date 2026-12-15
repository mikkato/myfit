package ru.myfit.catalog

import org.json.JSONArray
import org.json.JSONObject

/**
 * «Состав по названию» (функция владельца 15.12): оценка КБЖУ продукта по
 * текстовому названию языковой моделью. Чистый Kotlin (org.json — compileOnly
 * на Android, testImplementation в хост-тестах), без сети и Android —
 * отправку делает [CompositionGuessClient].
 *
 * Каскад целиком собирает вызывающий (:app): ИИ (этот модуль) → подключённые
 * ресурсы (CatalogRepository.searchLocal, VvCatalog.search) → просьба ввести
 * КБЖУ вручную (ManualProductForm).
 *
 * Парсинг — тот же подход, что [LabelVision]: salvage первого `{...}`
 * ([LabelVision.extractJsonObject]), гейты правдоподобия те же (ккал 10..950,
 * макросы 0..100), согласованность Б×4+Ж×9+У×4 с ккал в пределах ±20 % —
 * предупреждение, не блокировка (форма остаётся редактируемой).
 */
object CompositionGuess {

    /** Версия шаблона промпта (аудит-колонка, прецедент LabelVision.PROMPT_VER). */
    const val PROMPT_VER = "cg-1"

    /** Температура extraction-промпта — замороженный ноль (прецедент §5.4). */
    const val TEMPERATURE = 0.0

    /** Отлично от «фото этикетки»: здесь модель ДОГАДЫВАЕТСЯ, а не считывает. */
    val SYSTEM_PROMPT_RU: String = buildString {
        appendLine("Ты — оценщик состава пищевых продуктов приложения MyFit.")
        appendLine("Задача: по названию продукта вернуть приблизительную пищевую ценность на 100 г. Верни ТОЛЬКО JSON без пояснений и без markdown.")
        appendLine("Правила:")
        appendLine("1. Значения — типичные для этого продукта (средние для приготовленного в обычном виде продукта, если название не уточняет иначе).")
        appendLine("2. Все числовые значения — на 100 г.")
        appendLine("3. Не выдумывай бренд и размер порции — их нет в схеме.")
        appendLine("4. confidence — твоя уверенность 0..1; warnings — короткий список на русском, если продукт неоднозначен.")
        appendLine("Схема ответа (пример, поля строго эти):")
        appendLine(SCHEMA_EXAMPLE_RU)
    }

    /** Пример схемы в промпте (прецедент LabelVision.SCHEMA_EXAMPLE_RU). */
    const val SCHEMA_EXAMPLE_RU =
        "{\"name\":\"Гречка варёная на воде\",\"energy_kcal\":110,\"protein_g\":4.2," +
            "\"fat_g\":1.1,\"carbs_g\":21.3,\"confidence\":0.8,\"warnings\":[]}"

    /** Пользовательская часть промпта: голое название (заводится из поля ввода). */
    fun userPrompt(name: String): String = "Продукт: ${name.trim()}"

    /** Ужесточающее напоминание для ОДНОГО повтора при полном провале парсинга. */
    const val REFINE_REMINDER_RU =
        "Твой предыдущий ответ не удалось разобрать. Верни только один валидный " +
            "JSON-объект по схеме системного сообщения, без какого-либо текста вокруг него."

    /** Полный провал парсинга (retryable — клиент делает один повтор). */
    const val NO_JSON_RU = "Не удалось разобрать ответ модели"

    /** Калорийность вне гейтов или отсутствует — оценка не годится. */
    const val NO_KCAL_RU = "Модель не смогла оценить калорийность этого продукта"

    /** Строка «проверьте цифры» — показывается ВСЕГДА (оценка, не факт). */
    const val CHECK_DIGITS_RU = "Это оценка модели, а не этикетка — проверьте цифры"

    /** Плашка C-3: макросы не сходятся с ккал (предупреждение, не блокировка). */
    const val INCONSISTENT_RU = "Белки, жиры и углеводы не сходятся с калорийностью"

    /** Результат разбора: типизированный итог, наружу — никогда не исключение. */
    sealed interface Outcome {
        data class Ok(
            val name: String,
            val kcal100g: Double,
            val protein100g: Double,
            val fat100g: Double,
            val carb100g: Double,
            val confidence: Double?,
            val warningsRu: List<String>,
        ) : Outcome

        data class Reject(val reasonRu: String, val retryable: Boolean) : Outcome
    }

    /**
     * Толерантный разбор ответа: salvage JSON → гейты ккал (10..950) → макросы
     * вне 0..100 обнуляются с предупреждением → C-3 согласованность ±20 % —
     * предупреждение.
     */
    fun parse(raw: String): Outcome {
        val json = LabelVision.extractJsonObject(raw)
            ?: return Outcome.Reject(NO_JSON_RU, retryable = true)
        val kcal = json.optDoubleOrNull("energy_kcal")
            ?.takeIf { it in LabelVision.KCAL_PER_100G_MIN..LabelVision.KCAL_PER_100G_MAX }
            ?: return Outcome.Reject(NO_KCAL_RU, retryable = false)
        val warnings = mutableListOf(CHECK_DIGITS_RU)
        fun macro(key: String): Double {
            val v = json.optDoubleOrNull(key) ?: return 0.0
            if (v in LabelVision.MACRO_MIN..LabelVision.MACRO_MAX) return v
            warnings += "Поле «$key» вне разумных значений — обнулено"
            return 0.0
        }
        val protein = macro("protein_g")
        val fat = macro("fat_g")
        val carbs = macro("carbs_g")
        val energyFromMacros = protein * 4 + fat * 9 + carbs * 4
        val deviation = kotlin.math.abs(energyFromMacros - kcal) / kcal
        if (deviation > LabelVision.CONSISTENCY_TOLERANCE) warnings += INCONSISTENT_RU
        val modelWarnings = stringListOrNull(json.optJSONArray("warnings")) ?: emptyList()
        return Outcome.Ok(
            name = json.optString("name").takeIf { it.isNotBlank() } ?: "",
            kcal100g = kcal,
            protein100g = protein,
            fat100g = fat,
            carb100g = carbs,
            confidence = json.optDoubleOrNull("confidence")?.takeIf { it in 0.0..1.0 },
            warningsRu = warnings + modelWarnings,
        )
    }

    /** Строковый массив или null (толерантно, прецедент LabelVision). */
    private fun stringListOrNull(arr: JSONArray?): List<String>? {
        if (arr == null) return null
        return (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }
    }

    private fun JSONObject.optDoubleOrNull(key: String): Double? {
        if (!has(key) || isNull(key)) return null
        return when (val v = opt(key)) {
            is Number -> v.toDouble().takeIf { !it.isNaN() && !it.isInfinite() }
            is String -> v.replace(',', '.').toDoubleOrNull()
            else -> null
        }
    }
}
