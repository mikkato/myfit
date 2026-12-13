package ru.myfit.nutrition

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Табличный тест движка «добор нормы» (ТЗ §12-M5, VK-3; подготовка M5):
 * фильтры белок ≥10 г/100 г и ккал ≤120/100 г, ранжирование белок/ккал,
 * без рандома (стабильная сортировка), топ-8.
 */
class MealGapShopperTest {

    private fun candidate(
        name: String,
        kcal: Double,
        protein: Double,
    ) = GapCandidate(id = name, name = name, kcal100g = kcal, protein100g = protein)

    @Test
    fun `table — фильтры и порядок`() {
        val candidates = listOf(
            candidate("Творог 5%", kcal = 117.0, protein = 15.0),   // проходит, r=0.128
            candidate("Грудка", kcal = 113.0, protein = 23.0),      // проходит, r=0.204 — топ
            candidate("Скумбрия", kcal = 262.0, protein = 23.0),    // ккал >120 — вылет
            candidate("Хлеб цельнозерновой", kcal = 245.0, protein = 9.0), // оба хуже — вылет
            candidate("Йогурт греческий", kcal = 66.0, protein = 10.0), // ровно порог — входит, r=0.1515
            candidate("Сахарная газировка", kcal = 42.0, protein = 0.0), // белок <10 — вылет
            candidate("Творог обезжир", kcal = 71.0, protein = 16.5), // проходит, r=0.2324 — топ-1
        )
        val plan = MealGapShopper.plan(proteinRemainingG = 60.0, candidates = candidates)
        assertEquals(
            listOf("Творог обезжир", "Грудка", "Йогурт греческий", "Творог 5%"),
            plan.picks.map { it.name },
        )
        assertTrue(!plan.proteinGapClosed)
        assertEquals(60.0, plan.proteinGapG, 1e-9)
    }

    @Test
    fun `остаток белка закрыт — пусто и честный флаг`() {
        val plan = MealGapShopper.plan(
            proteinRemainingG = 0.0,
            candidates = listOf(candidate("Творог 5%", 117.0, 15.0)),
        )
        assertTrue(plan.proteinGapClosed)
        assertTrue(plan.picks.isEmpty())
    }

    @Test
    fun `топ не больше восьми — ties стабильны без рандома`() {
        // Десять кандидатов с одинаковым белок/ккал: tie-break по имени (А→Я).
        val candidates = (1..10).map { candidate("Продукт ${"%02d".format(11 - it)}", 100.0, 12.0) }
        val plan = MealGapShopper.plan(40.0, candidates)
        assertEquals(8, plan.picks.size)
        assertEquals(
            (1..8).map { "Продукт %02d".format(it) },
            plan.picks.map { it.name },
        )
        // Детерминизм: второй прогон идентичен.
        assertEquals(plan, MealGapShopper.plan(40.0, candidates))
    }

    @Test
    fun `ноль ккал не делит на ноль`() {
        val plan = MealGapShopper.plan(
            30.0,
            listOf(candidate("Вода вкусовая", 0.0, 12.0), candidate("Творог 5%", 117.0, 15.0)),
        )
        // 0 ккал — невалидный ранжирователь (белок/0), фильтруетсяguarded.
        assertEquals(listOf("Творог 5%"), plan.picks.map { it.name })
    }
}
