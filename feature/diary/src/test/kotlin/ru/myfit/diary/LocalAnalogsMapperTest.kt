package ru.myfit.diary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.myfit.nutrition.local.AnalogBadge
import ru.myfit.nutrition.local.AnalogReference
import ru.myfit.nutrition.local.LocalAnalog
import ru.myfit.nutrition.local.LocalAnalogEngine
import ru.myfit.nutrition.local.LocalCandidate
import ru.myfit.nutrition.local.LocalFoodRecord
import ru.myfit.nutrition.local.MealIdea
import ru.myfit.nutrition.local.MealRole
import ru.myfit.nutrition.local.RecipeFromOwnMeals

/**
 * Хост-тест чистых маппингов локального ядра в UI AnalogsSheet: ключи
 * уникальны (lazy-листы), порядок сохраняется, метки конвертируются 1-в-1,
 * превью идеи — русские строки с числами из движка.
 */
class LocalAnalogsMapperTest {

    private fun analog(name: String, kcal: Double, protein: Double) = LocalAnalog(
        candidate = LocalCandidate(id = name, name = name, kcal100g = kcal, protein100g = protein),
        badge = AnalogBadge.Neutral,
        deltaKcal = 0.0,
        deltaProtein = 0.0,
    )

    @Test
    fun `toAnalogItems — ключи уникальны, порядок и КБЖУ сохранены`() {
        val items = listOf(analog("Творог 2%", 81.0, 16.5), analog("Творожок", 71.0, 16.5))
            .toAnalogItems()
        assertEquals(listOf(1, 2), items.map { it.id })
        assertEquals(listOf("Творог 2%", "Творожок"), items.map { it.name })
        assertEquals(81.0, items.first().kcal100g!!, 1e-9)
        assertEquals(16.5, items.first().protein100g!!, 1e-9)
        assertTrue(items.all { it.priceRub == null })
        // Пустой вход — пустой выход.
        assertTrue(emptyList<LocalAnalog>().toAnalogItems().isEmpty())
    }

    @Test
    fun `метки движка → метки sheet'а, стабильно`() {
        val ref = AnalogReference("Творог 5%", kcal100g = 117.0, protein100g = 15.0)
        fun withBadge(kcal: Double, protein: Double) = LocalAnalog(
            candidate = LocalCandidate(id = "c", name = "Т", kcal100g = kcal, protein100g = protein),
            badge = LocalAnalogEngine.badgeOf(ref, LocalCandidate("c", "Т", kcal, protein)),
            deltaKcal = 0.0,
            deltaProtein = 0.0,
        )
        assertEquals(AnalogDelta.BetterProtein, withBadge(117.0, 17.3).toAnalogDelta())
        assertEquals(AnalogDelta.FewerKcal, withBadge(90.0, 15.0).toAnalogDelta())
        assertEquals(AnalogDelta.Neutral, withBadge(90.0, 12.0).toAnalogDelta())
    }

    @Test
    fun `previewRu — числа из движка, строка русская`() {
        val protein = LocalFoodRecord("usr:1", "Творог 5%", 117.0, 15.0, 5.0, 1.8)
        val side = LocalFoodRecord("dump:2", "Гречка отварная", 110.0, 4.2, 1.1, 21.3)
        val veg = LocalFoodRecord("dump:3", "Огурец свежий", 15.0, 0.8, 0.1, 2.8)
        val idea = MealIdea(
            title = "Творог 5% + Гречка отварная + Огурец свежий",
            items = listOf(protein, side, veg),
            roleByItemId = mapOf(
                protein.id to MealRole.PROTEIN,
                side.id to MealRole.SIDE,
                veg.id to MealRole.VEG,
            ),
            portionKcal = 300.5,
            proteinG = 27.5,
            fatG = 9.0,
            carbG = 26.0,
            popularity = 0,
        )
        assertEquals(
            "Творог 5% + Гречка отварная + Огурец свежий — 300 ккал · Б 27",
            idea.previewRu(),
        )
        assertEquals("Творог 5% (150 г)", idea.componentLineRu(protein))
        assertEquals("Гречка отварная (100 г)", idea.componentLineRu(side))
        assertEquals("Огурец свежий (100 г)", idea.componentLineRu(veg))
    }

    @Test
    fun `граммовки превью совпадают с гейтом движка`() {
        assertEquals(150.0, RecipeFromOwnMeals.PROTEIN_G, 1e-9)
        assertEquals(100.0, RecipeFromOwnMeals.SIDE_G, 1e-9)
        assertEquals(100.0, RecipeFromOwnMeals.VEG_G, 1e-9)
    }
}
