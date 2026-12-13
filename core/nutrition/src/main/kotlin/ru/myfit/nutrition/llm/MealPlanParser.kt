package ru.myfit.nutrition.llm

import org.json.JSONArray
import org.json.JSONObject

/**
 * Толерантный парсер ответа LLM «3 варианта приёма пищи под остаток дня»
 * (паттерн гейтов §5.4 C-2/C-4 + подход гейта RecipeResolver «остаток ккал
 * дня» — своя проверка, приватное RecipeResolver не импортируется).
 *
 * Конвейер (детерминированный, тот же вход → тот же выход):
 *  1. salvage — вырезка JSON-объекта из markdown/текста (первый сбалансированный
 *     `{...}` с ключом `items`, фенс-блоки ``` снимаются);
 *  2. по item'ам: product_ids обязаны существовать во входе [records] (иначе
 *     item отбрасывается с русским warning); grams по id ⊆ product_ids,
 *     положительны;
 *  3. гейт kcal_est: калорийность порции на 100 г вне [10, 950] → item
 *     отбрасывается (С-4); сумма граммов вне (0, 2000] → «неразумные граммовки»,
 *     отбрасывается;
 *  4. итоговая калорийность варианта пересчитывается ИЗ ДАННЫХ записей
 *     (kcal100g × grams), kcal_est модели не используется в итогах; вариант
 *     с итогом больше остатка ккал дня отбрасывается (гейт остатка);
 *  5. пол ≤3 items (рамка промпта mp-1); пустой итог → Reject.
 */
object MealPlanParser {

    /** Гейт ккал на 100 г порции (§5.4 C-4, нижняя/верхняя границы включительно). */
    const val KCAL_PER_100G_MIN = 10.0
    const val KCAL_PER_100G_MAX = 950.0

    /** Разумная верхняя граница суммы граммов одного варианта. */
    const val MAX_TOTAL_GRAMS = 2000.0

    /** Рамка числа вариантов (зеркало MealPromptBuilder.MAX_VARIANTS). */
    const val MAX_ITEMS = 3

    // ── типы результата ───────────────────────────────────────────────────────

    /** Один продукт варианта: id из входа + граммы + ккал из данных записей. */
    data class ItemProduct(
        val id: Int,
        val name: String,
        val grams: Double,
        val kcal: Double,
        val proteinG: Double,
        val fatG: Double,
        val carbG: Double,
    )

    /** Валидный вариант приёма пищи (итоги — пересчёт из записей, не из ответа). */
    data class MealItem(
        val title: String,
        val products: List<ItemProduct>,
        val totalKcal: Double,
        val totalProteinG: Double,
        val totalFatG: Double,
        val totalCarbG: Double,
        val totalGrams: Double,
    )

    /** Успех: ≥1 валидный вариант + русские warnings по отброшенным. */
    data class Success(val items: List<MealItem>, val warnings: List<String>) : MealPlanOutcome

    /** Отказ целиком (не разобрался JSON / нет ни одного валидного варианта). */
    data class Reject(val reasonRu: String) : MealPlanOutcome

    // ── разбор ────────────────────────────────────────────────────────────────

    /**
     * Разбор + валидация. [records] — тот же список разрешённых продуктов,
     * что уходил в промпт; [kcalRemaining] — остаток ккал дня (гейт остатка).
     */
    fun parse(rawAnswer: String, records: List<MealPlanRecord>, kcalRemaining: Double): MealPlanOutcome {
        val byId = records.associateBy { it.id }
        val json = extractJsonObject(rawAnswer)
            ?: return Reject("Ответ модели не содержит разбираемого JSON-плана, запросите план заново")
        val itemsArray = json.optJSONArray("items")
            ?: return Reject("В ответе модели нет списка items, запросите план заново")
        if (itemsArray.length() == 0) {
            return Reject("Модель не предложила ни одного варианта приёма пищи")
        }

        val warnings = mutableListOf<String>()
        val accepted = mutableListOf<MealItem>()
        for (index in 0 until itemsArray.length()) {
            val raw = itemsArray.optJSONObject(index)
            val title = raw?.optString("title")?.trim().orEmpty()
            val label = if (title.isNotEmpty()) "«$title»" else "Вариант ${index + 1}"
            if (raw == null) {
                warnings += "$label: структура не разобрана, пропущен"
                continue
            }
            val productIds = parseIntIds(raw.optJSONArray("product_ids"))
            if (productIds.isEmpty()) {
                warnings += "$label: нет корректных product_ids, пропущен"
                continue
            }
            val hallucinated = productIds.filter { it !in byId }
            if (hallucinated.isNotEmpty()) {
                warnings += "$label: продукты ${hallucinated.joinToString(", ")} отсутствуют в списке разрешённых, пропущен"
                continue
            }
            val gramsMap = parseGrams(raw.optJSONObject("grams"))
            if (gramsMap.isEmpty()) {
                warnings += "$label: нет корректных граммовок, пропущен"
                continue
            }
            if (gramsMap.keys.any { it !in productIds.toSet() }) {
                warnings += "$label: граммовки ссылки на продукты вне product_ids, пропущен"
                continue
            }
            val totalGrams = gramsMap.values.sum()
            if (totalGrams <= 0.0 || totalGrams > MAX_TOTAL_GRAMS) {
                warnings += "$label: суммарная граммовка ${totalGrams.toInt()} г вне разумных пределов, пропущен"
                continue
            }
            val kcalEst = raw.numberOrNull("kcal_est")
            if (kcalEst == null || kcalEst < KCAL_PER_100G_MIN || kcalEst > KCAL_PER_100G_MAX) {
                warnings += "$label: ккал на 100 г вне диапазона 10–950, пропущен"
                continue
            }
            val products = gramsMap.entries.map { (id, grams) ->
                val record = byId.getValue(id)
                ItemProduct(
                    id = id,
                    name = record.name,
                    grams = grams,
                    kcal = record.kcalFor(grams),
                    proteinG = record.protein100g * grams / 100.0,
                    fatG = record.fat100g * grams / 100.0,
                    carbG = record.carb100g * grams / 100.0,
                )
            }
            val totalKcal = products.sumOf { it.kcal }
            if (totalKcal > kcalRemaining) {
                warnings += "$label: ${totalKcal.toInt()} ккал — больше остатка дня ${kcalRemaining.toInt()} ккал, пропущен"
                continue
            }
            accepted += MealItem(
                title = title.ifEmpty { "Вариант ${index + 1}" },
                products = products,
                totalKcal = totalKcal,
                totalProteinG = products.sumOf { it.proteinG },
                totalFatG = products.sumOf { it.fatG },
                totalCarbG = products.sumOf { it.carbG },
                totalGrams = totalGrams,
            )
        }

        if (accepted.isEmpty()) {
            val firstWarning = warnings.firstOrNull()
            return Reject(
                if (firstWarning != null) {
                    "Ни один вариант не прошёл проверку: $firstWarning"
                } else {
                    "Ни один вариант не прошёл проверку, запросите план заново"
                },
            )
        }
        val capped = accepted.take(MAX_ITEMS)
        if (accepted.size > MAX_ITEMS) {
            warnings += "Возвращено только первые $MAX_ITEMS варианта (рамка плана)"
        }
        return Success(items = capped, warnings = warnings)
    }

    // ── salvage/парсинг-примитивы ─────────────────────────────────────────────

    /**
     * Salvage: первый сбалансированный `{...}`, содержащий `"items"`, из
     * markdown/текста. Фенс-блоки ``` снимаются заранее; строки и escape
     * учитываются (тот же скан-подход, что salvage в MealPlanBudget).
     */
    internal fun extractJsonObject(raw: String): JSONObject? {
        val text = raw.replace(Regex("```(?:json|JSON)?"), " ")
        var i = 0
        while (i < text.length) {
            if (text[i] == '{') {
                val end = matchBrace(text, i)
                if (end > 0) {
                    val candidate = text.substring(i, end + 1)
                    if (candidate.contains("\"items\"")) {
                        val parsed = runCatching { JSONObject(candidate) }.getOrNull()
                        if (parsed != null && parsed.has("items")) return parsed
                    }
                    i = end
                } else {
                    // Непарная '{' — хвост обрыва; дальше '(' искать бессмысленно
                    // в обрезанном ответе, но продолжим с следующего символа.
                    i++
                }
            } else {
                i++
            }
        }
        return null
    }

    /** Позиция закрывающей '}' парного '{' из [start] (строки/escape учтены) или -1. */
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

    /** product_ids → int-список без дублей (нечисла/нули пропускаются). */
    private fun parseIntIds(array: JSONArray?): List<Int> {
        if (array == null) return emptyList()
        val seen = linkedSetOf<Int>()
        for (i in 0 until array.length()) {
            val value = array.opt(i)
            val asInt = when (value) {
                is Number -> value.toInt()
                is String -> value.trim().toIntOrNull()
                else -> null
            }
            if (asInt != null) seen += asInt
        }
        return seen.toList()
    }

    /** grams-объект: id →_positive граммы; битые ключи/значения отбрасываются. */
    private fun parseGrams(obj: JSONObject?): Map<Int, Double> {
        if (obj == null) return emptyMap()
        val result = linkedMapOf<Int, Double>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val id = key.trim().toIntOrNull() ?: continue
            val grams = obj.numberOrNull(key) ?: continue
            if (grams > 0.0) result[id] = grams
        }
        return result
    }

    private fun JSONObject.numberOrNull(key: String): Double? =
        if (has(key) && !isNull(key)) optDouble(key, Double.NaN).takeIf { !it.isNaN() } else null
}

/** Исход разбора плана: успех с warnings или русский отказ. */
sealed interface MealPlanOutcome {
    /** Все поля успешного/отклонённого исхода описаны в MealPlanParser. */
}
