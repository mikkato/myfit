package ru.myfit.nutrition

import org.json.JSONArray
import org.json.JSONObject
import ru.myfit.model.MealType
import ru.myfit.model.Sex

/**
 * Валидация и salvage JSON-плана питания (ТЗ §7.3 `myfit_meal_plan_create`,
 * рамки C-9 и РПП-пол C-11):
 *  — жёсткие рамки: ≤4 приёма × ≤4 позиции — нарушение → отказ;
 *  — kcal_budget ниже пола (1200 Ж / 1500 М) → отказ с замороженной русской
 *    строкой (KcalFloor.BELOW_FLOOR_MESSAGE_RU); суточный итог плана ниже
 *    пола — тоже отказ (запрет записи);
 *  — salvage при обрезке по max_tokens: из битого JSON извлекаются все
 *    полные item'ы до места обрыва, план помечается truncated (плашка UI
 *    «план обрезан, часть приёмов не вошла»).
 *
 * Форматы входа (детализация ТЗ; компактный формат в §7.3 назван «compact JSON
 * без пояснений», но побайтовая схема в ТЗ не задана — замороженная here
 * спецификация, перечислена в отчёте как уточнение формата):
 *  1. полный формат ТЗ: `[{meal_type, items:[{name, grams, kcal, protein,
 *     fat, carb, product_ref?}]}]` (распознаётся по ведущему '[');
 *  2. компактный формат: `{"m":[[item,…],…]}` — «m» — массив приёмов, приём —
 *     массив item'ов; порядок приёмов = завтрак, обед, ужин, перекус
 *     (MealType-порядок); item — объект с ключами name/grams/kcal/protein/
 *     fat/carb и опц. product_ref; принимаются и короткие синонимы n/g/k/p/f/
 *     c/r; лишние ключи игнорируются.
 *
 * Salvage-скан: посимвольный обход вне строк; item — сбалансированный объект
 * на глубине «значения внутри массива приёмов»; неполный хвост отбрасывается.
 * Всё детерминированно: тот же вход → тот же результат.
 */

/** Позиция плана (КБЖУ — из плана/резолва, не выдумываются здесь). */
data class PlanItem(
    val name: String,
    val grams: Double,
    val kcal: Double,
    val proteinG: Double,
    val fatG: Double,
    val carbG: Double,
    val productRef: String?,
)

/** Приём плана. */
data class PlanMeal(val mealType: MealType, val items: List<PlanItem>) {
    val kcal: Double get() = items.sumOf { it.kcal }
}

/** Разбор сырого JSON плана (до валидации рамок). */
data class ParsedPlan(val meals: List<PlanMeal>, val salvaged: Boolean)

/** Решение по плану: принят (с флагом обрезки) или отказ с русской причиной. */
sealed interface BudgetDecision {
    data class Accepted(val meals: List<PlanMeal>, val totalKcal: Double, val truncated: Boolean) : BudgetDecision
    data class Rejected(val reasonRu: String) : BudgetDecision
}

object MealPlanBudget {

    const val MAX_MEALS = 4
    const val MAX_ITEMS_PER_MEAL = 4

    /** Замороженный текст отказа по полу (ТЗ §7.3, C-11). */
    val BELOW_FLOOR_MESSAGE_RU: String get() = KcalFloor.BELOW_FLOOR_MESSAGE_RU

    /** Превышение рамок C-9 (строка не в ТЗ — своя константа модуля). */
    const val FRAME_MESSAGE_RU = "План не в рамках: не более 4 приёмов по 4 позиции"

    /** План не разобрался вообще (строка не в ТЗ — своя константа модуля). */
    const val PARSE_MESSAGE_RU = "План не распознан, запросите план заново"

    /** Плашка UI при salvage (текст плашки — ТЗ §7.3). */
    const val TRUNCATED_PLATE_RU = "план обрезан, часть приёмов не вошла"

    /** Порядок приёмов для компактного формата (индекс приёма → MealType). */
    val MEAL_ORDER: List<MealType> = listOf(
        MealType.BREAKFAST, MealType.LUNCH, MealType.DINNER, MealType.SNACK,
    )

    // ── разбор ────────────────────────────────────────────────────────────────

    /** Разбор полного или компактного формата; при битом JSON — salvage. */
    fun parse(raw: String): ParsedPlan {
        val trimmed = raw.trim()
        val strict: ParsedPlan? = runCatching {
            if (trimmed.startsWith("[")) {
                ParsedPlan(meals = parseFull(JSONArray(trimmed)), salvaged = false)
            } else {
                ParsedPlan(meals = parseCompactObject(JSONObject(trimmed)), salvaged = false)
            }
        }.getOrNull()
        if (strict != null && strict.meals.isNotEmpty()) return strict
        return salvageScan(trimmed)
    }

    /** Полный формат ТЗ: массив {meal_type, items:[…]}. */
    private fun parseFull(arr: JSONArray): List<PlanMeal> =
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val mt = MealType.fromKey(o.optString("meal_type", "")) ?: return@mapNotNull null
            val itemsArr = o.optJSONArray("items") ?: return@mapNotNull null
            val items = (0 until itemsArr.length()).mapNotNull { j ->
                itemFromObject(itemsArr.optJSONObject(j))
            }
            if (items.isEmpty()) null else PlanMeal(mt, items)
        }

    /** Компактный формат: {"m":[[item,…],…]} — приём по индексу из MEAL_ORDER. */
    private fun parseCompactObject(root: JSONObject): List<PlanMeal> {
        val meals = root.optJSONArray("m") ?: return emptyList()
        return (0 until meals.length()).mapNotNull { i ->
            val arr = meals.optJSONArray(i) ?: return@mapNotNull null
            val items = (0 until arr.length()).mapNotNull { j ->
                itemFromObject(arr.optJSONObject(j))
            }
            if (items.isEmpty()) return@mapNotNull null
            PlanMeal(MEAL_ORDER.getOrElse(i) { MealType.SNACK }, items)
        }
    }

    /** Item-объект → PlanItem; пустое имя или отсутствие kcal → null (битый). */
    private fun itemFromObject(o: JSONObject?): PlanItem? {
        o ?: return null
        val name = o.optStringOrNull("name") ?: o.optStringOrNull("n") ?: return null
        if (name.isBlank()) return null
        val kcal = o.numberOrNull("kcal") ?: o.numberOrNull("k") ?: return null
        return PlanItem(
            name = name.trim(),
            grams = o.numberOrNull("grams") ?: o.numberOrNull("g") ?: 0.0,
            kcal = kcal,
            proteinG = o.numberOrNull("protein") ?: o.numberOrNull("p") ?: 0.0,
            fatG = o.numberOrNull("fat") ?: o.numberOrNull("f") ?: 0.0,
            carbG = o.numberOrNull("carb") ?: o.numberOrNull("c") ?: 0.0,
            productRef = o.optStringOrNull("product_ref") ?: o.optStringOrNull("r"),
        )
    }

    private fun JSONObject.optStringOrNull(key: String): String? =
        if (has(key) && !isNull(key)) optString(key).takeIf { it.isNotEmpty() } else null

    private fun JSONObject.numberOrNull(key: String): Double? =
        if (has(key) && !isNull(key)) optDouble(key, Double.NaN).takeIf { !it.isNaN() } else null

    /**
     * Salvage-скан битого/обрезанного JSON: вытаскиваем все ПОЛНЫЕ item-объекты
     * (сбалансированные по скобкам с учётом строк) на глубине «массив приёмов»,
     * в порядке появления; неполный хвост отбрасывается. Работает для обоих
     * форматов: meal-индекс = номер текущего открытого вложенного массива.
     */
    private fun salvageScan(raw: String): ParsedPlan {
        val perMeal = LinkedHashMap<Int, MutableList<PlanItem>>()
        var i = 0
        var inString = false
        var esc = false
        var arrayDepth = 0
        var mealIndex = -1
        while (i < raw.length) {
            val c = raw[i]
            when {
                esc -> esc = false
                inString && c == '\\' -> esc = true
                c == '"' -> inString = !inString
                inString -> Unit
                c == '[' -> {
                    arrayDepth++
                    if (arrayDepth == 2) mealIndex++
                }
                c == ']' -> arrayDepth--
                c == '{' && arrayDepth == 2 -> {
                    val end = matchBrace(raw, i)
                    if (end > 0) {
                        val obj = runCatching { JSONObject(raw.substring(i, end + 1)) }.getOrNull()
                        itemFromObject(obj)?.let { perMeal.getOrPut(mealIndex) { mutableListOf() } += it }
                        i = end
                    } else {
                        // Неполный объект — хвост после обрыва, стоим (salvage
                        // «до последнего полного item»).
                        i = raw.length
                    }
                }
            }
            i++
        }
        val meals = perMeal.entries
            .sortedBy { it.key }
            .map { (idx, items) -> PlanMeal(MEAL_ORDER.getOrElse(idx) { MealType.SNACK }, items) }
        return ParsedPlan(meals = meals, salvaged = meals.isNotEmpty())
    }

    /** Позиция закрывающей '}' парного '{' из [start] (с учётом строк) или -1. */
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

    // ── валидация ─────────────────────────────────────────────────────────────

    /**
     * Полный гейт плана: разбор → рамки C-9 (≤4×≤4) → бюджет ниже пола →
     * итог плана ниже пола. Порядок проверок заморожен: сначала структура,
     * потом бюджет (отказ budget'а дешевле — без разбора плана не нужен, но
     * проверка бюджета идёт строго после структуры, чтобы битый JSON не
     * «проходил» валидацию).
     */
    fun validate(raw: String, kcalBudget: Double, sex: Sex): BudgetDecision {
        if (KcalFloor.isBelowFloor(kcalBudget, sex)) {
            return BudgetDecision.Rejected(BELOW_FLOOR_MESSAGE_RU)
        }
        val parsed = parse(raw)
        if (parsed.meals.isEmpty()) return BudgetDecision.Rejected(PARSE_MESSAGE_RU)
        if (parsed.meals.size > MAX_MEALS) return BudgetDecision.Rejected(FRAME_MESSAGE_RU)
        if (parsed.meals.any { it.items.size > MAX_ITEMS_PER_MEAL }) {
            return BudgetDecision.Rejected(FRAME_MESSAGE_RU)
        }
        val total = parsed.meals.sumOf { it.kcal }
        if (KcalFloor.isBelowFloor(total, sex)) {
            return BudgetDecision.Rejected(BELOW_FLOOR_MESSAGE_RU)
        }
        return BudgetDecision.Accepted(parsed.meals, total, parsed.salvaged)
    }
}
