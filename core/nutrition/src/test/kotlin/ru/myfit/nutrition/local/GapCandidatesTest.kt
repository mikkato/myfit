package ru.myfit.nutrition.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.myfit.nutrition.MealGapShopper

/**
 * Хост-тест маппинга «локальные записи → MealGapShopper» и тонкой обёртки
 * LocalProteinGaps: гейты ТЗ §12 (белок ≥10, ккал ≤120, топ-8) делает движок —
 * проверяем, что обёртка их честно прокидывает, а не дублирует со сдвигом.
 */
class GapCandidatesTest {

    private fun rec(
        name: String,
        kcal: Double,
        protein: Double,
        id: String = "dump:$name",
        source: String = "dump",
    ) = LocalFoodRecord(id = id, name = name, kcal100g = kcal, protein100g = protein, source = source)

    @Test
    fun `toGapCandidate — поля один-в-один`() {
        val r = LocalFoodRecord(
            id = "usr:7", name = "Творог 5%", kcal100g = 117.0,
            protein100g = 15.0, fat100g = 5.0, carb100g = 1.8, source = "usr",
        )
        val c = r.toGapCandidate()
        assertEquals("usr:7", c.id)
        assertEquals("Творог 5%", c.name)
        assertEquals(117.0, c.kcal100g, 1e-9)
        assertEquals(15.0, c.protein100g, 1e-9)
        assertEquals(5.0, c.fat100g, 1e-9)
        assertEquals(1.8, c.carb100g, 1e-9)
    }

    @Test
    fun `pick — гейты движка, белок ≥10, ккал ≤120`() {
        val records = listOf(
            rec("Творог обезжиренный", kcal = 71.0, protein = 16.5),
            rec("Скумбрия горячего копчения", kcal = 262.0, protein = 23.0), // ккал >120 — вылет
            rec("Хлеб цельнозерновой", kcal = 245.0, protein = 9.0),         // белок <10 — вылет
            rec("Йогурт греческий", kcal = 66.0, protein = 10.0),            // ровно порог — входит
        )
        val plan = LocalProteinGaps.pick(records, kcalBudget = 60.0)
        assertEquals(
            listOf("Творог обезжиренный", "Йогурт греческий"),
            plan.picks.map { it.name },
        )
        assertTrue(!plan.proteinGapClosed)
        assertEquals(60.0, plan.proteinGapG, 1e-9)
    }

    @Test
    fun `pick — топ-8 по константе движка, не своей`() {
        val records = (1..10).map { rec("Творог $it", kcal = 100.0, protein = 10.0 + it) }
        val plan = LocalProteinGaps.pick(records, kcalBudget = 50.0)
        assertEquals(MealGapShopper.MAX_PICKS, plan.picks.size)
        // Ранжирование движком: белок/ккал ↓ → самые «белковые» первые.
        assertEquals(listOf("Творог 10", "Творог 9", "Творог 8"), plan.picks.take(3).map { it.name })
    }

    @Test
    fun `pick — остаток ≤0 → пустой план, белок закрыт`() {
        val records = listOf(rec("Творог обезжиренный", 71.0, 16.5))
        val plan = LocalProteinGaps.pick(records, kcalBudget = 0.0)
        assertTrue(plan.picks.isEmpty())
        assertTrue(plan.proteinGapClosed)
        val negative = LocalProteinGaps.pick(records, kcalBudget = -12.0)
        assertTrue(negative.picks.isEmpty())
        assertTrue(negative.proteinGapClosed)
    }

    @Test
    fun `pick — пустые записи → пустой список без исключений`() {
        val plan = LocalProteinGaps.pick(emptyList(), kcalBudget = 80.0)
        assertTrue(plan.picks.isEmpty())
        assertTrue(!plan.proteinGapClosed)
        assertEquals(80.0, plan.proteinGapG, 1e-9)
    }
}
