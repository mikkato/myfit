package ru.myfit.catalog.vv

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Хост-тесты ВкусВилл-слоя (ТЗ §6.3/§13): фикстуры — реальные поля живой выдачи
 * mcp.vkusvill.ru от 2026-12-13 (tests/golden/vv_*.json, сниманы tools/call
 * текстом), сеть — только fake-транспорт (паттерн McpClientProtocolTest).
 */
class VvCatalogTest {

    /** Fake tools/call: по имени тула отдаёт заготовку, пишет вызовы. */
    private class FakeToolCall(private val responses: Map<String, String>) : VvToolCall {
        data class Call(val tool: String, val args: JSONObject)
        val calls = mutableListOf<Call>()

        override suspend fun call(tool: String, args: JSONObject): String {
            calls += Call(tool, args)
            return responses[tool] ?: error("нет заготовки для $tool")
        }
    }

    private fun fixture(name: String): String =
        javaClass.classLoader!!.getResourceAsStream("golden/$name")!!.reader().readText()

    private fun catalogWith(vararg pairs: Pair<String, String>) =
        VvCatalog(FakeToolCall(pairs.toMap()))

    // ── search: парсер реальной выдачи ────────────────────────────────────────

    @Test
    fun `search parses live fixture with macros price brand image`() = runBlocking {
        val catalog = catalogWith("vkusvill_products_search" to fixture("vv_search.json"))
        val result = catalog.search("творог")
        val products = (result as VvResult.Ok).value
        assertEquals(2, products.size)

        val first = products.first()
        assertEquals(27695, first.id)
        // &nbsp; вычищен из имени (реальная выдача «180&nbsp;г»).
        assertEquals("Творог 5%, 180 г", first.name)
        assertEquals(114, first.priceRub)
        // КБЖУ первого производителя из properties (детерминизм без рандома).
        assertEquals(15.0, first.protein100g!!, 1e-9)
        assertEquals(5.0, first.fat100g!!, 1e-9)
        assertEquals(3.1, first.carb100g!!, 1e-9)
        assertEquals(117.4, first.kcal100g!!, 1e-9)
        // Бренд — префикс производителя («ООО "ЛЕБЕДЯНЬМОЛОКО": белки …»).
        assertEquals("ООО ЛЕБЕДЯНЬМОЛОКО", first.brand)
        assertTrue(first.imageUrl!!.startsWith("https://img.vkusvill.ru/"))
        assertTrue(first.pageUrl!!.startsWith("https://vkusvill.ru/goods/"))

        // Аргументы: mode=full обязательна (КБЖУ только в full, ТЗ §6.3).
        val fake = FakeToolCall(mapOf("vkusvill_products_search" to fixture("vv_search.json")))
        VvCatalog(fake).search("творог")
        val args = fake.calls.single().args
        assertEquals("творог", args.getString("q"))
        assertEquals("full", args.getString("mode"))
        assertEquals(10, args.getInt("limit"))
    }

    @Test
    fun `search limit зажимается в серверный потолок`() = runBlocking {
        val fake = FakeToolCall(mapOf("vkusvill_products_search" to fixture("vv_search.json")))
        VvCatalog(fake).search("хлеб", limit = 500)
        assertEquals(10, fake.calls.single().args.getInt("limit"))
    }

    @Test
    fun `битый json становится русским VvError`() = runBlocking {
        val catalog = catalogWith("vkusvill_products_search" to "это не json {{{")
        val failure = catalog.search("творог") as VvResult.Fail
        assertTrue(failure.error.message, failure.error.message.contains("не разобран"))
    }

    @Test
    fun `ok false отдаёт русский отказ с причиной`() = runBlocking {
        val catalog = catalogWith("vkusvill_products_search" to fixture("vv_error.json"))
        val failure = catalog.search("творог") as VvResult.Fail
        assertTrue(failure.error.message, failure.error.message.contains("Поиск ВкусВилл не получился"))
        assertTrue(failure.error.message, failure.error.message.contains("внутренняя ошибка"))
    }

    @Test
    fun `сетевой сбой транспорта — русский Fail без текста исключения`() = runBlocking {
        val catalog = VvCatalog { _, _ -> throw IllegalStateException("SSLHandshakeException secret-host.example.com") }
        val failure = catalog.search("творог") as VvResult.Fail
        assertTrue(failure.error.message.contains("нет связи с ВкусВиллом"))
        assertTrue("текст транспорта не пересказываем", !failure.error.message.contains("secret-host"))
    }

    @Test
    fun `неизвестные поля игнорируются`() = runBlocking {
        val weird = """
            {"ok":true,"data":{"items":[
              {"id":1,"name":"Тест","novoe_polya":{"a":[1,2]},"price":{"current":99,"bonus_x":1},
               "images":[{"small":"https://x/y.webp","novoe":"z"}]}
            ]}}
        """.trimIndent()
        val catalog = catalogWith("vkusvill_products_search" to weird)
        val products = (catalog.search("тест") as VvResult.Ok).value
        assertEquals(1, products.size)
        assertEquals(99, products.single().priceRub)
        // КБЖУ нет — null, не выдумка.
        assertNull(products.single().kcal100g)
        // medium нет → small.
        assertEquals("https://x/y.webp", products.single().imageUrl)
    }

    // ── analogs ───────────────────────────────────────────────────────────────

    @Test
    fun `analogs reads products array from live fixture`() = runBlocking {
        val catalog = catalogWith("vkusvill_product_analogs" to fixture("vv_analogs.json"))
        val products = (catalog.analogs(27695) as VvResult.Ok).value
        assertEquals(2, products.size)
        assertEquals(51256, products.first().id)
        assertEquals(142, products.first().priceRub)
        assertTrue(products.first().kcal100g!! > 0.0)
    }

    @Test
    fun `analogs с нулевым id — отказ до сети`() = runBlocking {
        var called = false
        val catalog = VvCatalog { _, _ -> called = true; "{}" }
        val failure = catalog.analogs(0) as VvResult.Fail
        assertTrue(failure.error.message.contains("неизвестен id"))
        assertTrue("сеть не дёргается", !called)
    }

    // ── recipes ───────────────────────────────────────────────────────────────

    @Test
    fun `recipes parses live fixture ingredients and nutrition`() = runBlocking {
        val catalog = catalogWith("vkusvill_recipes" to fixture("vv_recipes.json"))
        val recipes = (catalog.recipes("салат") as VvResult.Ok).value
        assertTrue(recipes.isNotEmpty())
        val first = recipes.first()
        assertEquals(5761616L, first.id)
        assertEquals("Салат с печенью трески", first.name)
        assertEquals(4, first.portions)
        assertEquals(263.0, first.kcal100g!!, 1e-9)
        // Граммовки: «230 г» → 230; «4 шт.» → null (не граммы).
        val trout = first.ingredients.first { it.name == "Печень трески" }
        assertEquals(230.0, trout.grams!!, 1e-9)
        assertEquals(listOf("1710"), trout.productIds)
        val eggs = first.ingredients.first { it.name == "Яйцо куриное" }
        assertNull(eggs.grams)
    }

    // ── cartLink ──────────────────────────────────────────────────────────────

    @Test
    fun `cart link из живой фикстуры`() = runBlocking {
        val fake = FakeToolCall(mapOf("vkusvill_cart_link_create" to fixture("vv_cart.json")))
        val link = VvCatalog(fake).cartLink(listOf(VvCartItem(27695, 1.0))) as VvResult.Ok
        assertEquals("https://vkusvill.ru/mobile?basket&share=215027", link.value)
        val products = fake.calls.single().args.getJSONArray("products")
        assertEquals(27695, products.getJSONObject(0).getInt("id"))
        assertEquals(1.0, products.getJSONObject(0).getDouble("q"), 1e-9)
    }

    @Test
    fun `корзина сверх 100 позиций — русский отказ без сети`() = runBlocking {
        var called = false
        val catalog = VvCatalog { _, _ -> called = true; "{}" }
        val items = (1..101).map { VvCartItem(it, 1.0) }
        val failure = catalog.cartLink(items) as VvResult.Fail
        assertEquals("Корзина: максимум 100 позиций", failure.error.message)
        assertTrue("сеть не дёргается", !called)
    }

    @Test
    fun `пустая корзина — отказ до сети`() = runBlocking {
        val catalog = VvCatalog { _, _ -> "{}" }
        val failure = catalog.cartLink(emptyList()) as VvResult.Fail
        assertTrue(failure.error.message.contains("Корзина пуста"))
    }

    @Test
    fun `кол-во зажимается в серверный диапазон q`() = runBlocking {
        val fake = FakeToolCall(mapOf("vkusvill_cart_link_create" to fixture("vv_cart.json")))
        VvCatalog(fake).cartLink(listOf(VvCartItem(1, 999.0), VvCartItem(2, 0.001)))
        val products = fake.calls.single().args.getJSONArray("products")
        assertEquals(40.0, products.getJSONObject(0).getDouble("q"), 1e-9)
        assertEquals(0.01, products.getJSONObject(1).getDouble("q"), 1e-9)
    }

    // ── парсер properties: варианты (через публичный search) ─────────────────

    @Test
    fun `макро с запятой и первым производителем`() = runBlocking {
        val json = """
            {"ok":true,"data":{"items":[
              {"id":1,"name":"Творог 180г","properties":[
                {"name":"Пищевая и энергетическая ценность в 100 г","value":
                 "Бренд А: белки 16,5 г, жиры 5,2 г, углеводы 3,1 г; 121 ккал<br>Бренд Б: белки 1 г, жиры 1 г, углеводы 1 г; 1 ккал"}]}
            ]}}
        """.trimIndent()
        val catalog = catalogWith("vkusvill_products_search" to json)
        val product = (catalog.search("творог") as VvResult.Ok).value.single()
        // Первый производитель (детерминизм), запятая как десятичный разделитель.
        assertEquals(16.5, product.protein100g!!, 1e-9)
        assertEquals(5.2, product.fat100g!!, 1e-9)
        assertEquals(3.1, product.carb100g!!, 1e-9)
        assertEquals(121.0, product.kcal100g!!, 1e-9)
        assertEquals("Бренд А", product.brand)
    }

    @Test
    fun `properties без КБЖУ-блока — null`() = runBlocking {
        val json = """
            {"ok":true,"data":{"items":[
              {"id":2,"name":"Лимонад","properties":[{"name":"Состав","value":"молоко; сахар"}]}
            ]}}
        """.trimIndent()
        val catalog = catalogWith("vkusvill_products_search" to json)
        val product = (catalog.search("лимонад") as VvResult.Ok).value.single()
        assertNull(product.kcal100g)
        assertNull(product.brand)
    }
}
