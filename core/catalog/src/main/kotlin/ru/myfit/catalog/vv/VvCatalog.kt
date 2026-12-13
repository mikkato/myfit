package ru.myfit.catalog.vv

import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

/**
 * Узкая инъекция tools/call поверх MCP-клиента (ТЗ §6.3). Прод-реализацию пишет
 * родитель поверх готового `McpClient` (:core:mcp) с TokenBucketRateLimiter
 * (0.9 rps) — TODO(родитель): прокинуть в DI AppContainer как VvToolCall.
 * Хост-тесты подставляют fake (паттерн McpClientProtocolTest — сеть только фейками).
 */
fun interface VvToolCall {
    /** @return текст результата tools/call (строка JSON внутри content[].text). */
    suspend fun call(tool: String, args: JSONObject): String
}

/**
 * Типизированные обёртки над ВкусВилл-тулами (ТЗ §6.3/§7.3, M3):
 *  - [search]     → vkusvill_products_search (mode=full → КБЖУ в properties)
 *  - [analogs]    → vkusvill_product_analogs
 *  - [recipes]    → vkusvill_recipes
 *  - [cartLink]   → vkusvill_cart_link_create (≤100 позиций, иначе русский отказ)
 *
 * Graceful degradation (R1): любой сбой — [VvResult.Fail] с русским текстом,
 * никогда не исключение наружу (кроме Co-operative cancellation).
 */
class VvCatalog(private val toolCall: VvToolCall) {

    /**
     * Поиск товаров (mode=full, сортировка по популярности — дефолт сервера).
     * [limit] ≤10 — потолок страницы серверной схемы.
     */
    suspend fun search(query: String, limit: Int = 10): VvResult<List<VvProduct>> =
        invoke("vkusvill_products_search", "Поиск ВкусВилл не получился", mapper = { data ->
            VvParsing.products(data)
        }) { args ->
            args.put("q", query)
                .put("mode", "full")
                .put("limit", limit.coerceIn(1, MAX_SEARCH_LIMIT))
        }

    /** Аналоги товара по id (КБЖУ в тех же `properties`, mode по умолчанию full). */
    suspend fun analogs(productId: Int): VvResult<List<VvProduct>> {
        if (productId <= 0) return VvResult.fail("Аналоги: неизвестен id товара")
        return invoke("vkusvill_product_analogs", "Аналоги не нашлись", mapper = { data ->
            VvParsing.products(data)
        }) { args -> args.put("id", productId) }
    }

    /**
     * Рецепты (ТЗ §7.3 «рецепт под остаток ккал дня»): [query] — текст,
     * [filters] — серверные filter-параметры как есть (id_category_filter и т.п.,
     * имена из tools/list). null-фильтры опускаются.
     */
    suspend fun recipes(
        query: String = "",
        filters: Map<String, Any> = emptyMap(),
    ): VvResult<List<VvRecipe>> =
        invoke("vkusvill_recipes", "Рецепты не загрузились", mapper = { data ->
            VvParsing.recipes(data)
        }) { args ->
            if (query.isNotBlank()) args.put("q", query)
            filters.forEach { (key, value) ->
                when (value) {
                    is Number, is String -> args.put(key, value)
                    is List<*> -> args.put(
                        key,
                        JSONArray().apply { value.forEach { if (it != null) put(it) } },
                    )
                }
            }
        }

    /**
     * Ссылка-корзина (ТЗ §6.3 VK-фича 1): ≤100 позиций — иначе отказ
     * «Корзина: максимум 100 позиций» (серверная maxItems=100, валидация до сети).
     * Кол-во сервер ждёт в 0.01…40 — позицию сверх диапазона зажимаем вверх
     * ([MAX_CART_QTY]), не отбрасываем молча.
     */
    suspend fun cartLink(items: List<VvCartItem>): VvResult<String> {
        if (items.isEmpty()) return VvResult.fail("Корзина пуста — нечего собирать")
        if (items.size > MAX_CART_ITEMS) {
            return VvResult.fail("Корзина: максимум $MAX_CART_ITEMS позиций")
        }
        return invoke("vkusvill_cart_link_create", "Корзина не собралась", mapper = { data ->
            VvParsing.cartLink(data)
                ?: throw IllegalStateException("ссылка не пришла")
        }) { args ->
            args.put(
                "products",
                JSONArray().apply {
                    items.forEach { item ->
                        put(
                            JSONObject()
                                .put("id", item.id)
                                .put("q", item.qty.coerceIn(MIN_CART_QTY, MAX_CART_QTY)),
                        )
                    }
                },
            )
        }
    }

    /** Общий каркас: аргументы → вызов → конверт {ok,data} → маппинг. */
    private suspend fun <T> invoke(
        tool: String,
        failMessage: String,
        mapper: (JSONObject) -> T,
        configure: (JSONObject) -> Unit,
    ): VvResult<T> {
        val text = try {
            val args = JSONObject()
            configure(args)
            toolCall.call(tool, args)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            // Текст транспорта не пересказываем целиком (эхо URL/токена) — только факт.
            return VvResult.fail("$failMessage: нет связи с ВкусВиллом")
        }
        return when (val envelope = VvParsing.parseEnvelope(text, failMessage)) {
            is VvResult.Fail -> envelope
            is VvResult.Ok -> runCatching { mapper(envelope.value) }
                .fold(
                    onSuccess = { VvResult.ok(it) },
                    onFailure = { VvResult.fail("$failMessage: ответ не разобран") },
                )
        }
    }

    companion object {
        /** Потолок страницы поиска (серверная схема limit ≤10). */
        const val MAX_SEARCH_LIMIT = 10

        /** Серверная maxItems корзины (ТЗ §6.3). */
        const val MAX_CART_ITEMS = 100

        /** Диапазон серверной схемы q. */
        const val MIN_CART_QTY = 0.01
        const val MAX_CART_QTY = 40.0
    }
}
