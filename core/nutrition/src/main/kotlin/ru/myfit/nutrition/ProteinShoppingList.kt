package ru.myfit.nutrition

import org.json.JSONArray
import org.json.JSONObject

/**
 * Шопинг-лист «добор белка» (ТЗ §6.3 VK-3, §12 M5): недельный дефицит белка
 * из дневника → пакет порций «добрать по N г» → запросы к поиску ВкусВилла
 * (`vkusvill_products_search`, анонимно) → разбор топ-N позиций.
 *
 * Чистый Kotlin + org.json (тот же compileOnly-паттерн, что MealPlanParser):
 * сеть и MCP здесь НЕ вызываются — [searchRequests] отдаёт аргументы тула,
 * родитель исполняет через VvToolCall/McpClient и возвращает текст ответа в
 * [parseItems]. Graceful degradation (R1): битый ответ → пустой список,
 * никогда не исключение.
 */
object ProteinShoppingList {

    /** Недельное окно дефицита (ТЗ VK-3: «из недельного остатка»). */
    const val WEEK_DAYS = 7

    /** Сколько позиций показываем в карточке (умещается на экран, как MAX_PICKS у MealGapShopper). */
    const val MAX_ITEMS = 5

    /** Порог «белкового» товара для карточки, г/100 г (тот же канон, что MealGapShopper). */
    const val MIN_PROTEIN_PER_100G = 10.0

    /** Округление граммовок порции вверх до шага, г (porционно, без «137,3 г»). */
    const val GRAMS_STEP = 10.0

    // ── 1. Недельный дефицит ──────────────────────────────────────────────────

    /** Факт белка за день (DiaryRepository/TrendRepository.nutritionRange → сюда). */
    data class DayProtein(val day: String, val proteinG: Double)

    /** Итог недели: сколько белка не добрал и почем порция. */
    data class WeekDeficit(
        /** Дефицит за неделю, г (≤0 → закрыт). */
        val deficitG: Double,
        /** Средний белок за день по дням с данными (дыристые дни не размазываем). */
        val avgProteinG: Double?,
        /** Дней с записями из окна (0 → данных нет, вывод не делаем). */
        val daysWithData: Int,
        /** true — дефицита нет (норма набрана или данных нет). */
        val closed: Boolean,
    )

    /**
     * Недельный дефицит: Σ по [days] (окно [WEEK_DAYS] дней задаёт вызывающий)
     * против `норма × дней с данными`. Считаем только по дням, где дневник
     * есть: день без записей — дыра (C-паттерн Дневника), а не «ел 0», в
     * дефицит не идёт. Дефицит округляется вверх до 5 г (не обещаем «3 г»).
     */
    fun weeklyDeficit(
        dailyProteinNormG: Double,
        days: List<DayProtein>,
    ): WeekDeficit {
        if (dailyProteinNormG <= 0.0 || days.isEmpty()) {
            return WeekDeficit(0.0, null, days.size, closed = true)
        }
        val total = days.sumOf { it.proteinG }
        val planned = dailyProteinNormG * days.size
        val raw = planned - total
        if (raw <= 0.0) {
            return WeekDeficit(
                deficitG = 0.0,
                avgProteinG = BodyAssess.round1(total / days.size),
                daysWithData = days.size,
                closed = true,
            )
        }
        val deficit = kotlin.math.ceil(raw / 5.0) * 5.0
        return WeekDeficit(
            deficitG = deficit,
            avgProteinG = BodyAssess.round1(total / days.size),
            daysWithData = days.size,
            closed = false,
        )
    }

    // ── 2. Пакет порций «добрать по N г» ─────────────────────────────────────

    /** Одна позиция пакета: товар + сколько его съесть, чтобы закрыть свою долю. */
    data class Portion(
        val productRef: String,
        val name: String,
        /** Доля дефицита на позицию, г белка. */
        val proteinShareG: Double,
        /** Граммовка товара (шаг [GRAMS_STEP], вверх). */
        val grams: Int,
        /** Белок в этой граммовке, г (пересчёт, не слово модели). */
        val proteinG: Double,
        /** Ориентировочные ккал в граммовке (null — ккал товара неизвестны). */
        val kcal: Double?,
        val priceRub: Int?,
    )

    /**
     * Пакет «добрать по N г»: дефицит делится поровну на ≤[MAX_ITEMS] лучших
     * белковых позиций (ранжирование — белок/ккал, как MealGapShopper.plan),
     * граммовка = share / белок на 100 г, округление вверх до [GRAMS_STEP].
     * Порог [MIN_PROTEIN_PER_100G] отсеивает «небелковое»; ккал ≤0 — товар
     * неранжируем, отбрасывается. Пустой вход/закрытый дефицит → пустой пакет.
     */
    fun portionPlan(deficitG: Double, items: List<VvProteinItem>): List<Portion> {
        if (deficitG <= 0.0 || items.isEmpty()) return emptyList()
        val ranked = items
            .filter { it.protein100g >= MIN_PROTEIN_PER_100G }
            .filter { it.kcal100g == null || it.kcal100g > 0.0 }
            .sortedWith(
                compareByDescending<VvProteinItem> { p ->
                    p.protein100g / (p.kcal100g ?: 1.0)
                }
                    .thenByDescending { it.protein100g }
                    .thenBy { it.name.lowercase() },
            )
            .take(MAX_ITEMS)
        if (ranked.isEmpty()) return emptyList()
        val share = deficitG / ranked.size
        return ranked.map { item ->
            val grams = kotlin.math.ceil(share / item.protein100g * 100.0 / GRAMS_STEP)
                .toInt() * GRAMS_STEP.toInt()
            Portion(
                productRef = item.productRef,
                name = item.name,
                proteinShareG = BodyAssess.round1(share),
                grams = grams,
                proteinG = BodyAssess.round1(item.protein100g * grams / 100.0),
                kcal = item.kcal100g?.let { BodyAssess.round1(it * grams / 100.0) },
                priceRub = item.priceRub,
            )
        }
    }

    // ── 3. Запросы к vkusvill_products_search (аргументы тула) ───────────────

    /** Один вызов тула: имя + аргументы (родитель зовёт VvToolCall/McpClient). */
    data class ToolRequest(val tool: String, val args: Map<String, Any>)

    /**
     * Фиксированный детерминированный список белковых запросов (RU) — у
     * серверного поиска нет фильтра по белку, «поиск по белку» = набор
     * белковых категорий. mode=full → КБЖУ в properties (ТЗ §6.3); limit —
     * потолок страницы серверной схемы (10).
     */
    val PROTEIN_QUERIES: List<String> = listOf(
        "творог",
        "куриная грудка",
        "греческий йогурт",
        "индейка филе",
        "тунец консервированный",
        "тофу",
        "яйцо куриное",
        "сыр легкий",
    )

    /** Аргументы поиска для [query] (один тул-вызов). */
    fun searchRequest(query: String, limit: Int = 10): ToolRequest = ToolRequest(
        tool = "vkusvill_products_search",
        args = mapOf(
            "q" to query,
            "mode" to "full",
            "limit" to limit.coerceIn(1, 10),
        ),
    )

    /** Пакет запросов по всем белковым категориям (детерминированный порядок). */
    fun searchRequests(limit: Int = 10): List<ToolRequest> =
        PROTEIN_QUERIES.map { searchRequest(it, limit) }

    // ── 4. Парсер позиций выдачи (product_ref/название/белок/цена) ───────────

    /**
     * Позиция ВкусВилла для карточки: `product_ref = "vv:<id>"` (канон
     * vv:-ссылок ТЗ §7.3), КБЖУ на 100 г из текстового properties, цена в
     * рублях (price.current).
     */
    data class VvProteinItem(
        val productRef: String,
        val name: String,
        val protein100g: Double,
        val kcal100g: Double?,
        val priceRub: Int?,
    )

    /** «белки 15 г» — тот же текстовый формат properties, что у VvParsing (§6.3). */
    private val PROTEIN_RE = Regex("белки\\s*([\\d.,]+)\\s*г", RegexOption.IGNORE_CASE)
    private val KCAL_RE = Regex("([\\d.,]+)\\s*ккал", RegexOption.IGNORE_CASE)

    /** Число с запятой/точкой из текста КБЖУ; мусор → null. */
    private fun parseRuNumber(raw: String): Double? =
        raw.trim().replace(',', '.').toDoubleOrNull()

    /**
     * Толерантный разбор строки JSON ответа `vkusvill_products_search`
     * (content[0].text — строка JSON внутри, ТЗ §6.3): форма
     * `{ok, data:{items:[{id,name,price:{current},properties:[{name,value}]}]}}`.
     * Битый JSON / ok:false / нет items → пустой список (R1 graceful).
     * Товар без id, имени или разбора белка — пропускается (не догадываемся).
     */
    fun parseItems(envelopeText: String): List<VvProteinItem> {
        val outer = runCatching { JSONObject(envelopeText) }.getOrNull() ?: return emptyList()
        if (outer.has("ok") && !outer.optBoolean("ok", false)) return emptyList()
        val data = outer.optJSONObject("data") ?: outer
        val array: JSONArray = data.optJSONArray("items") ?: data.optJSONArray("products")
            ?: return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                parseItem(item)?.let { add(it) }
            }
        }
    }

    private fun parseItem(item: JSONObject): VvProteinItem? {
        val id = item.optInt("id", -1).takeIf { it > 0 } ?: return null
        val name = item.optString("name")
            .replace("&nbsp;", " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .takeIf { it.isNotBlank() } ?: return null
        val protein = item.macrosFromProperties()?.first ?: return null
        if (protein <= 0.0) return null
        val kcal = item.macrosFromProperties()?.second?.takeIf { it > 0.0 }
        val price = item.optJSONObject("price")?.optInt("current", -1)?.takeIf { it >= 0 }
            ?: item.optInt("price", -1).takeIf { it >= 0 }
        return VvProteinItem(
            productRef = "vv:$id",
            name = name,
            protein100g = protein,
            kcal100g = kcal,
            priceRub = price,
        )
    }

    /** (белок, ккал) на 100 г из текстового properties (первый сегмент — детерминизм). */
    private fun JSONObject.macrosFromProperties(): Pair<Double?, Double?>? {
        val properties = optJSONArray("properties") ?: return null
        for (index in 0 until properties.length()) {
            val entry = properties.optJSONObject(index) ?: continue
            val entryName = entry.optString("name").lowercase()
            if (!entryName.contains("ценность") && !entryName.contains("калор")) continue
            val value = entry.optString("value").substringBefore("<br>")
            val protein = PROTEIN_RE.find(value)?.groupValues?.getOrNull(1)?.let(::parseRuNumber)
            val kcal = KCAL_RE.find(value)?.groupValues?.getOrNull(1)?.let(::parseRuNumber)
            if (protein != null || kcal != null) return protein to kcal
        }
        return null
    }
}
