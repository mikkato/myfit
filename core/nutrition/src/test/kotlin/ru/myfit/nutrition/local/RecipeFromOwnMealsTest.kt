package ru.myfit.nutrition.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Хост-тест «идей приёмов из своих данных» (без сети/ВкусВилл/LLM):
 * эвристика ролей, гейт остатка ккал (через RecipeResolver), топ-3,
 * ранжирование по частоте истории, антигаллюцинация (только реальные
 * записи), пустые входы.
 */
class RecipeFromOwnMealsTest {

    private fun rec(
        name: String,
        kcal: Double,
        protein: Double = 0.0,
        fat: Double = 0.0,
        carb: Double = 0.0,
    ) = LocalFoodRecord(
        id = "dump:$name", name = name, kcal100g = kcal,
        protein100g = protein, fat100g = fat, carb100g = carb,
    )

    private val tvorog = rec("Творог 5%", kcal = 117.0, protein = 15.0, fat = 5.0, carb = 1.8)
    private val kuritsa = rec("Курица отварная", kcal = 137.0, protein = 25.0, fat = 3.0, carb = 0.5)
    private val grechka = rec("Гречка отварная", kcal = 110.0, protein = 4.2, fat = 1.1, carb = 21.3)
    private val ris = rec("Рис отварной", kcal = 116.0, protein = 2.2, fat = 0.5, carb = 24.9)
    private val ogurec = rec("Огурец свежий", kcal = 15.0, protein = 0.8, fat = 0.1, carb = 2.8)
    private val pomidor = rec("Помидор свежий", kcal = 20.0, protein = 1.2, fat = 0.2, carb = 3.7)
    private val all = listOf(tvorog, kuritsa, grechka, ris, ogurec, pomidor)

    @Test
    fun `роли — эвристика подстрок, приоритет белковое`() {
        assertEquals(MealRole.PROTEIN, RecipeFromOwnMeals.roleOf("Творог 5%"))
        assertEquals(MealRole.PROTEIN, RecipeFromOwnMeals.roleOf("Котлета куриная с картофелем"))
        assertEquals(MealRole.SIDE, RecipeFromOwnMeals.roleOf("Гречка отварная"))
        assertEquals(MealRole.SIDE, RecipeFromOwnMeals.roleOf("Картофель отварной"))
        assertEquals(MealRole.VEG, RecipeFromOwnMeals.roleOf("Огурец свежий"))
        assertEquals(MealRole.VEG, RecipeFromOwnMeals.roleOf("Салат из капусты"))
        assertEquals(null, RecipeFromOwnMeals.roleOf("Жвачка со вкусом мяты"))
    }

    @Test
    fun `идея — тройка, сумма КБЖУ из записей, гейт пройден`() {
        val ideas = RecipeFromOwnMeals.ideas(
            typicalMeals = listOf("Творог 5%", "Гречка отварная", "Огурец свежий"),
            history = emptyList(),
            records = all,
            kcalRemainingOfDay = 400.0,
        )
        assertEquals(1, ideas.size)
        val idea = ideas.first()
        assertEquals("Творог 5% + Гречка отварная + Огурец свежий", idea.title)
        // 117*1.5 + 110*1 + 15*1 = 300.5 ккал на порцию.
        assertEquals(300.5, idea.portionKcal, 1e-6)
        // 15*1.5 + 4.2 + 0.8 = 27.5 г белка.
        assertEquals(27.5, idea.proteinG, 1e-6)
        assertEquals(
            listOf("dump:Творог 5%", "dump:Гречка отварная", "dump:Огурец свежий"),
            idea.items.map { it.id },
        )
        assertEquals(MealRole.PROTEIN, idea.roleByItemId["dump:Творог 5%"])
    }

    @Test
    fun `гейт остатка — порция дороже остатка, идей нет`() {
        // Минимальная тройка = 300.5 ккал; остаток 250 не проходит.
        val ideas = RecipeFromOwnMeals.ideas(
            typicalMeals = listOf("Творог 5%", "Гречка отварная", "Рис отварной", "Огурец свежий"),
            history = emptyList(),
            records = all,
            kcalRemainingOfDay = 250.0,
        )
        assertTrue(ideas.isEmpty())
        val noBudget = RecipeFromOwnMeals.ideas(
            typicalMeals = listOf("Творог 5%", "Гречка отварная", "Огурец свежий"),
            history = emptyList(),
            records = all,
            kcalRemainingOfDay = 0.0,
        )
        assertTrue(noBudget.isEmpty())
    }

    @Test
    fun `антигаллюцинация — только реальные записи, без КБЖУ имя выбывает`() {
        val ideas = RecipeFromOwnMeals.ideas(
            typicalMeals = listOf("Стейк рибей", "Творог 5%", "Гречка отварная", "Огурец свежий"),
            history = emptyList(),
            records = all, // «Стейк рибей» — только в профиле, записи с КБЖУ нет
            kcalRemainingOfDay = 2000.0,
        )
        assertTrue(ideas.all { idea -> idea.items.none { it.name.contains("Стейк") } })
        assertTrue(ideas.all { idea -> !idea.title.contains("Стейк") })
    }

    @Test
    fun `короткие имена (короче MIN_MATCH_LEN) не участвуют — ккал не теряется молча`() {
        val ideas = RecipeFromOwnMeals.ideas(
            typicalMeals = listOf("Творог 5%", "Рис", "Огурец свежий"),
            history = emptyList(),
            records = all + rec("Рис", kcal = 350.0, protein = 7.0),
            kcalRemainingOfDay = 2000.0,
        )
        // Гарниров кроме «Рис» (3 буквы) нет → троек не собрать.
        assertTrue(ideas.isEmpty())
    }

    @Test
    fun `топ-3 и ранжирование по частоте истории, детерминизм`() {
        val history = listOf(
            OwnMealStat("Творог 5%", count30d = 10),
            OwnMealStat("Гречка отварная", count30d = 8),
            OwnMealStat("Огурец свежий", count30d = 6),
            OwnMealStat("Курица отварная", count30d = 5),
            OwnMealStat("Рис отварной", count30d = 4),
            OwnMealStat("Помидор свежий", count30d = 3),
        )
        val ideas = RecipeFromOwnMeals.ideas(
            typicalMeals = null,
            history = history,
            records = all,
            kcalRemainingOfDay = 400.0,
        )
        assertEquals(3, ideas.size)
        assertEquals(
            listOf(
                "Творог 5% + Гречка отварная + Огурец свежий",   // 10+8+6=24
                "Творог 5% + Гречка отварная + Помидор свежий",  // 21
                "Творог 5% + Рис отварной + Огурец свежий",      // 20
            ),
            ideas.map { it.title },
        )
        assertEquals(24, ideas.first().popularity)
        // Вход в перемешанном порядке — тот же результат.
        val shuffled = RecipeFromOwnMeals.ideas(
            typicalMeals = null,
            history = history.reversed(),
            records = all.reversed(),
            kcalRemainingOfDay = 400.0,
        )
        assertEquals(ideas.map { it.title }, shuffled.map { it.title })
    }

    @Test
    fun `пустые данные — пустой список, еда не выдумывается`() {
        assertTrue(
            RecipeFromOwnMeals.ideas(
                typicalMeals = null, history = emptyList(),
                records = all, kcalRemainingOfDay = 2000.0,
            ).isEmpty(),
        )
        assertTrue(
            RecipeFromOwnMeals.ideas(
                typicalMeals = emptyList(), history = emptyList(),
                records = emptyList(), kcalRemainingOfDay = 2000.0,
            ).isEmpty(),
        )
        // Есть все роли, но нет ни одной записи с КБЖУ — идей нет.
        assertTrue(
            RecipeFromOwnMeals.ideas(
                typicalMeals = listOf("Творог 5%", "Гречка отварная", "Огурец свежий"),
                history = emptyList(), records = emptyList(),
                kcalRemainingOfDay = 2000.0,
            ).isEmpty(),
        )
    }
}
