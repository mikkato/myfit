package ru.myfit.nutrition

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.myfit.model.ActivityLevel
import ru.myfit.model.ActivityType
import ru.myfit.model.Alcohol
import ru.myfit.model.Goal
import ru.myfit.model.Norms
import ru.myfit.model.Profile
import ru.myfit.model.Sex
import ru.myfit.model.SnackHabit

/**
 * Сводка анкеты для LLM (ТЗ §4.8 v1.2/§7.3): только заполненные поля,
 * пустая анкета → базовая строка без «null».
 */
class ProfileInsightsTest {

    private val norms = Norms(
        bmr = 1654.0, kfa = 1.55, targetKcal = 2179.0,
        proteinG = 163.4, fatG = 72.6, carbG = 217.9,
    )

    private fun profile(withAnketa: Boolean) = Profile(
        sex = Sex.FEMALE,
        birthDate = "1990-05-12",
        heightCm = 168.0,
        activity = ActivityLevel.LIGHT,
        goal = Goal.LOSS,
        activityType = if (withAnketa) ActivityType.OFFICE else null,
        typicalMeals = if (withAnketa) listOf("овсянка", "курица-гриль") else null,
        mealFreq = if (withAnketa) 4 else null,
        snackHabit = if (withAnketa) SnackHabit.SWEET else null,
        waterCups = if (withAnketa) 5 else null,
        sleepHours = if (withAnketa) 7 else null,
        alcohol = if (withAnketa) Alcohol.OCCASIONAL else null,
        dietStyle = if (withAnketa) ru.myfit.model.DietStyle.NONE else null,
        foodDislikes = if (withAnketa) "грибы, манка" else null,
        updatedAt = 1L,
    )

    @Test
    fun `full anketa summary contains all filled fields`() {
        val s = ProfileInsights.summaryForLlm(profile(withAnketa = true), 82.5, norms)
        assertTrue(s, s.contains("женщина"))
        assertTrue(s, s.contains("рост 168 см"))
        assertTrue(s, s.contains("вес 82,5 кг"))
        assertTrue(s, s.contains("тип активности: офисная"))
        assertTrue(s, s.contains("типичные блюда: овсянка, курица-гриль"))
        assertTrue(s, s.contains("приёмов пищи 4"))
        assertTrue(s, s.contains("вода 5 стаканов"))
        assertTrue(s, s.contains("сон 7 ч"))
        assertTrue(s, s.contains("алкоголь редко"))
        assertTrue(s, s.contains("стиль: без особенностей"))
        assertTrue(s, s.contains("нелюбимые: грибы, манка"))
        assertTrue(s, s.contains("норма 2179 ккал"))
        assertFalse(s, s.contains("null"))
    }

    @Test
    fun `empty anketa yields base line without null`() {
        val s = ProfileInsights.summaryForLlm(profile(withAnketa = false), 70.0, null)
        assertFalse(s, s.contains("null"))
        assertFalse(s, s.contains("типичные блюда"))
        assertFalse(s, s.contains("сон"))
        assertFalse(s, s.contains("вода"))
        assertTrue(s, s.contains("женщина"))
        assertTrue(s, s.contains("вес 70 кг"))
        assertTrue(s, s.contains("активность ×1.55"))
        // нормы нет — строки про норму нет, но и «нет» не пишется как null
        assertFalse(s, s.contains("норма"))
    }

    @Test
    fun `missing weight stated in words not null`() {
        val s = ProfileInsights.summaryForLlm(profile(withAnketa = false), null, norms)
        assertTrue(s, s.contains("вес не записан"))
        assertFalse(s, s.contains("null"))
    }

    @Test
    fun `empty meal list is skipped`() {
        val s = ProfileInsights.summaryForLlm(
            profile(withAnketa = true).copy(typicalMeals = emptyList()), 70.0, norms,
        )
        assertFalse(s, s.contains("типичные блюда"))
    }

    @Test
    fun `splitCsv trims and drops empties`() {
        assertEquals(listOf("грибы", "манка"), ProfileInsights.splitCsv("грибы, ,манка,"))
    }
}
