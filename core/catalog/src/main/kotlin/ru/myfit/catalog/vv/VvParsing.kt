package ru.myfit.catalog.vv

import org.json.JSONArray
import org.json.JSONObject

/**
 * Толерантный разбор ответов ВкусВилл-тулов (ТЗ §6.3): ответ tools/call —
 * строка JSON внутри `result.content[0].text`, уже извлечённая транспортом.
 * Неизвестные поля игнорируются (org.json opt*), битый JSON или `ok:false`
 * → [VvResult.Fail] с русским сообщением; сеть/transport-исключения — тоже Fail.
 *
 * Форматы проверены живыми вызовами 2026-12-13 (docs/research/2026-12-13-mcp-rf-research.md):
 *  - search:  {ok, data:{meta, items:[{id,name,price:{current},properties:[{name,value}],images:[{small,medium,large}],url,...}]}}
 *  - analogs: {ok, data:{product_id,total,products:[...те же поля...]}}
 *  - recipes: {ok, data:{meta, items:[{id,name,ingredients:[{name,quantity,ids}],nutritional:{calories,proteins,fats,carbs},portions,image,url}]}}
 *  - cart:    {ok, data:{link}}
 */
internal object VvParsing {

    /**
     * КБЖУ из текстового `properties` (ТЗ §6.3): «белки 15 г, жиры 5 г,
     * углеводы 3.1 г; 117.4 ккал». При нескольких производителях (сегменты
     * через `<br>`) берём ПЕРВЫЙ — детерминизм без рандома; числа с запятой
     * («3,1 г») и мусорные единицы переносим.
     */
    private val MACRO_RE = Regex(
        "белки\\s*([\\d.,]+)\\s*г[^\\d]*жиры\\s*([\\d.,]+)\\s*г[^\\d]*углеводы\\s*([\\d.,]+)\\s*г[^\\d;]*;?\\s*([\\d.,]+)\\s*ккал",
        RegexOption.IGNORE_CASE,
    )

    /**Gram-количества ингредиентов рецептов: «230 г», «1,5 г»; «4 шт.» → null.
     * `\b` не используем — он ASCII-only, а «г» кириллическая (Java regex). */
    private val GRAMS_RE = Regex("^([\\d.,]+)\\s*г(?!радус)")

    /** Разбор обёртки {ok, data} → data-объект; Fail по-русски на любой помехе. */
    fun parseEnvelope(text: String, failMessage: String): VvResult<JSONObject> {
        val outer = runCatching { JSONObject(text) }
            .getOrElse { return VvResult.fail("$failMessage: ответ не разобран") }
        if (outer.has("ok") && !outer.optBoolean("ok", false)) {
            val reason = outer.optJSONObject("error")?.optString("message").orEmpty()
                .ifBlank { outer.optString("message") }
            return VvResult.fail(
                if (reason.isBlank()) failMessage else "$failMessage: $reason".take(160),
            )
        }
        // structuredContent-путь (McpClient.readToolCallResult) и content[].text
        // дают одинаковый {ok,data}; data может отсутствовать у пустых ответов.
        val data = outer.optJSONObject("data") ?: outer
        return VvResult.ok(data)
    }

    /** Очистка HTML-мусора из name («180&nbsp;г»), который просачивается в выдаче. */
    fun cleanName(raw: String): String = raw
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")
        .replace(Regex("\\s+"), " ")
        .trim()

    /** Один товар выдачи search/analogs; неизвестные поля игнор. */
    fun product(item: JSONObject): VvProduct? {
        val id = item.optInt("id", -1).takeIf { it > 0 } ?: return null
        val name = cleanName(item.optString("name"))
        if (name.isBlank()) return null
        val macros = parseMacros(item.optJSONArray("properties"))
        return VvProduct(
            id = id,
            name = name,
            brand = parseBrand(item),
            priceRub = item.optJSONObject("price")
                ?.optInt("current", -1)?.takeIf { it >= 0 }
                ?: item.optInt("price", -1).takeIf { it >= 0 },
            kcal100g = macros?.kcal,
            protein100g = macros?.protein,
            fat100g = macros?.fat,
            carb100g = macros?.carb,
            imageUrl = firstImage(item.optJSONArray("images")),
            pageUrl = item.optString("url").takeIf { it.isNotBlank() },
        )
    }

    /** Список товаров из items/products (обе формы — search и analogs). */
    fun products(data: JSONObject): List<VvProduct> {
        val array = data.optJSONArray("items") ?: data.optJSONArray("products")
            ?: JSONArray()
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                product(item)?.let { add(it) }
            }
        }
    }

    /**
     * Бренд/производитель: поле `brand` если сервер его отдал, иначе префикс
     * первого производителя из текстового КБЖУ-сегмента («ООО "ЛЕБЕДЯНЬМОЛОКО": …»).
     */
    fun parseBrand(item: JSONObject): String? {
        item.optString("brand").takeIf { it.isNotBlank() }?.let { return cleanName(it) }
        val properties = item.optJSONArray("properties") ?: return null
        for (index in 0 until properties.length()) {
            val entry = properties.optJSONObject(index) ?: continue
            if (!entry.optString("name").lowercase().contains("ценность")) continue
            val first = entry.optString("value")
                .substringBefore("<br>").substringBefore("<br/>")
            val match = Regex("^(.{2,60}?):\\s*белки", RegexOption.IGNORE_CASE)
                .find(first) ?: continue
            val brand = cleanName(match.groupValues[1].replace("\"", ""))
            if (brand.isNotBlank()) return brand
        }
        return null
    }

    /** КБЖУ на 100 г из блока properties; null — блока нет или он неразборим. */
    fun parseMacros(properties: JSONArray?): Macros? {
        if (properties == null) return null
        for (index in 0 until properties.length()) {
            val entry = properties.optJSONObject(index) ?: continue
            val name = entry.optString("name").lowercase()
            if (!name.contains("ценность") && !name.contains("калор")) continue
            val value = entry.optString("value")
            // Первый производитель — стабильный выбор без рандома.
            val first = value.substringBefore("<br>").substringBefore("<br/>")
            MACRO_RE.find(first)?.let { match ->
                return Macros(
                    protein = numOrNull(match.groupValues[1]),
                    fat = numOrNull(match.groupValues[2]),
                    carb = numOrNull(match.groupValues[3]),
                    kcal = numOrNull(match.groupValues[4]),
                )
            }
        }
        return null
    }

    /** Рецепт выдачи recipes; неизвестные поля (steps, sections…) игнор. */
    fun recipe(item: JSONObject): VvRecipe? {
        val id = item.optLong("id", -1L).takeIf { it > 0 } ?: return null
        val name = cleanName(item.optString("name"))
        if (name.isBlank()) return null
        val nutrition = item.optJSONObject("nutritional")
        val rawIngredients = item.optJSONArray("ingredients") ?: JSONArray()
        val ingredients = buildList {
            for (index in 0 until rawIngredients.length()) {
                val raw = rawIngredients.optJSONObject(index) ?: continue
                val ingName = cleanName(raw.optString("name"))
                if (ingName.isBlank()) continue
                val quantity = raw.optString("quantity").trim()
                val ids = raw.optJSONArray("ids")?.let { array ->
                    buildList {
                        for (i in 0 until array.length()) {
                            val idText = array.optString(i)
                            if (idText.isNotBlank()) add(idText)
                        }
                    }
                }.orEmpty()
                add(
                    VvRecipeIngredient(
                        name = ingName,
                        quantity = quantity,
                        grams = GRAMS_RE.find(quantity)
                            ?.groupValues?.get(1)?.let { numOrNull(it) },
                        productIds = ids,
                    ),
                )
            }
        }
        return VvRecipe(
            id = id,
            name = name,
            ingredients = ingredients,
            portions = item.optInt("portions", 1).coerceAtLeast(1),
            kcal100g = nutrition?.optDouble("calories")?.takeIf { it > 0 },
            protein100g = nutrition?.optDouble("proteins")?.takeIf { it > 0 },
            fat100g = nutrition?.optDouble("fats")?.takeIf { it > 0 },
            carb100g = nutrition?.optDouble("carbs")?.takeIf { it > 0 },
            imageUrl = item.optString("image").takeIf { it.isNotBlank() },
            pageUrl = item.optString("url").takeIf { it.isNotBlank() },
        )
    }

    fun recipes(data: JSONObject): List<VvRecipe> {
        val array = data.optJSONArray("items") ?: data.optJSONArray("recipes")
            ?: JSONArray()
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                recipe(item)?.let { add(it) }
            }
        }
    }

    /** Ссылка-корзина {data:{link}}; пустая/битая ссылка → null (вызывающий решит). */
    fun cartLink(data: JSONObject): String? =
        data.optString("link").takeIf { it.isNotBlank() && it.startsWith("http") }
            ?: data.optJSONObject("cart")?.optString("link")
                ?.takeIf { it.isNotBlank() && it.startsWith("http") }

    private fun firstImage(images: JSONArray?): String? {
        val first = images?.optJSONObject(0) ?: return null
        // medium — баланс качества/веса (кэш §5.3.x качает small/medium).
        return first.optString("medium").takeIf { it.isNotBlank() }
            ?: first.optString("small").takeIf { it.isNotBlank() }
            ?: first.optString("large").takeIf { it.isNotBlank() }
            ?: first.optString("url").takeIf { it.isNotBlank() }
    }

    /** «3,1»/«117.4» → Double; мусор → null. */
    fun numOrNull(raw: String?): Double? = raw
        ?.trim()?.replace(',', '.')
        ?.toDoubleOrNull()

    internal data class Macros(
        val protein: Double?,
        val fat: Double?,
        val carb: Double?,
        val kcal: Double?,
    )
}
