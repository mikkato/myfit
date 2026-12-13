package ru.myfit.nutrition

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ТЗ §6.3 VK-3 / §12 M5: недельный дефицит белка, пакет порций «добрать по
 * N г», аргументы vkusvill_products_search и толерантный парсер позиций на
 * фейковом JSON выдачи (форма проверена VvParsing: items[].price.current,
 * properties[].value — текстовое КБЖУ).
 */
class ProteinShoppingListTest {

    private fun day(d: String, p: Double) = ProteinShoppingList.DayProtein(d, p)
    private fun item(
        id: Int,
        name: String,
        protein: Double,
        kcal: Double? = 100.0,
        price: Int? = null,
    ) = ProteinShoppingList.VvProteinItem("vv:$id", name, protein, kcal, price)

    // ── Недельный дефицит ────────────────────────────────────────────────────

    @Test
    fun `weekly deficit sums days against norm and rounds up to five grams`() {
        // Норма 100 г × 3 дня = 300; факт 60+70+80=210 → дефицит 90 (кратно 5).
        val w = ProteinShoppingList.weeklyDeficit(
            100.0,
            listOf(day("2026-12-07", 60.0), day("2026-12-08", 70.0), day("2026-12-09", 80.0)),
        )
        assertEquals(90.0, w.deficitG, 1e-9)
        assertEquals(70.0, w.avgProteinG!!, 1e-9)
        assertEquals(3, w.daysWithData)
        assertTrue(!w.closed)
    }

    @Test
    fun `weekly deficit closed when norm met or data missing`() {
        val closed = ProteinShoppingList.weeklyDeficit(100.0, listOf(day("2026-12-07", 120.0)))
        assertTrue(closed.closed)
        assertEquals(0.0, closed.deficitG, 1e-9)
        // Нет нормы / нет дней — закрыт без avg (данных нет, вывод не выдумываем).
        val empty = ProteinShoppingList.weeklyDeficit(0.0, emptyList())
        assertTrue(empty.closed)
        assertNull(empty.avgProteinG)
    }

    @Test
    fun `fractional deficit rounds up to five gram step`() {
        // 100×2 − 137 = 63 → вверх до 65.
        val w = ProteinShoppingList.weeklyDeficit(100.0, listOf(day("a", 70.0), day("b", 67.0)))
        assertEquals(65.0, w.deficitG, 1e-9)
    }

    // ── Пакет порций ─────────────────────────────────────────────────────────

    @Test
    fun `portion plan splits deficit over top protein items with gram steps`() {
        val items = listOf(
            item(1, "Творог 5%", protein = 17.0, kcal = 120.0),
            item(2, "Печенье", protein = 6.0, kcal = 90.0), // ниже порога 10 г — отсев
            item(3, "Йогурт греческий", protein = 9.0, kcal = 60.0), // порог — отсев
            item(4, "Тунец", protein = 24.0, kcal = 110.0),
        )
        val plan = ProteinShoppingList.portionPlan(100.0, items)
        assertEquals(2, plan.size)
        // Ранжирование белок/ккал: тунец 24/110=0.218 > творог 17/120=0.142.
        assertEquals("vv:4", plan[0].productRef)
        assertEquals("vv:1", plan[1].productRef)
        // Доля 50 г на позицию; тунец: 50/24×100 = 208,3 г → вверх кратно 10 = 210.
        assertEquals(210, plan[0].grams)
        assertEquals(50.4, plan[0].proteinG, 1e-9)
        // Творог: 50/17×100 = 294,1 → 300 г.
        assertEquals(300, plan[1].grams)
        assertEquals(51.0, plan[1].proteinG, 1e-9)
    }

    @Test
    fun `portion plan empty on closed deficit or protein-less items`() {
        assertTrue(ProteinShoppingList.portionPlan(0.0, listOf(item(1, "Т", 30.0))).isEmpty())
        assertTrue(ProteinShoppingList.portionPlan(50.0, listOf(item(1, "Хлеб", 8.0))).isEmpty())
    }

    // ── Запросы к тулу ───────────────────────────────────────────────────────

    @Test
    fun `search requests target protein search tool with full mode`() {
        val req = ProteinShoppingList.searchRequest("творог", limit = 20)
        assertEquals("vkusvill_products_search", req.tool)
        assertEquals("творог", req.args["q"])
        assertEquals("full", req.args["mode"])
        // Потолок серверной схемы — 10.
        assertEquals(10, req.args["limit"])
        assertEquals(
            ProteinShoppingList.PROTEIN_QUERIES.size,
            ProteinShoppingList.searchRequests().size,
        )
    }

    // ── Парсер выдачи (фейковый JSON, форма ВкусВилла §6.3) ──────────────────

    private val fakeEnvelope = """
        {"ok":true,"data":{"meta":{"total":3},"items":[
          {"id":101,"name":"Творог&nbsp;9% 180 г","price":{"current":129},
           "properties":[{"name":"Пищевая ценность на 100 г","value":"белки 16,5 г, жиры 9 г, углеводы 1,3 г; 158,7 ккал"}]},
          {"id":102,"name":"Куриная грудка","price":{"current":289},
           "properties":[{"name":"Пищевая ценность на 100 г","value":"белки 23.1 г, жиры 1,2 г, углеводы 0 г; 110 ккал"}]},
          {"id":-5,"name":"без id — мимо"},
          {"id":103,"name":"Хлеб белый","properties":[{"name":"Пищевая ценность на 100 г","value":"белки 8 г, жиры 1 г, углеводы 50 г; 250 ккал"}]}
        ]}}
    """.trimIndent()

    @Test
    fun `parser extracts protein items with refs and prices`() {
        val items = ProteinShoppingList.parseItems(fakeEnvelope)
        // 4-я позиция (id=-5) — без валидного id; «Хлеб» парсится (белок 8 > 0 —
        // фильтр «белковости» живёт в portionPlan, парсер честен).
        assertEquals(3, items.size)
        val curd = items.first()
        assertEquals("vv:101", curd.productRef)
        assertEquals("Творог 9% 180 г", curd.name)
        assertEquals(16.5, curd.protein100g, 1e-9)
        assertEquals(158.7, curd.kcal100g!!, 1e-9)
        assertEquals(129, curd.priceRub)
        assertEquals(23.1, items[1].protein100g, 1e-9)
    }

    @Test
    fun `parser degrades gracefully on broken payloads`() {
        assertTrue(ProteinShoppingList.parseItems("не json {{{").isEmpty())
        assertTrue(ProteinShoppingList.parseItems("""{"ok":false,"error":{"message":"x"}}""").isEmpty())
        assertTrue(ProteinShoppingList.parseItems("""{"ok":true,"data":{}}""").isEmpty())
    }
}
