package ru.myfit.nutrition

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.myfit.model.ActivityLevel
import ru.myfit.model.Formula
import ru.myfit.model.Goal
import ru.myfit.model.Profile
import ru.myfit.model.Sex

/**
 * Локальная рекомендация целей (Поправки v1.3 §B-2): дефицит/профицит,
 * пол РПП 1200/1500 с BELOW_FLOOR_MESSAGE_RU, активные ккал null → пометка,
 * границы веса/дельты клампятся, темп 0,25..0,75 кг/нед + срок в неделях.
 */
class GoalSuggestionTest {

    // Женщина 30 лет, 170 см, КФА 1.55, MSJ, дельта −15 (LOSS):
    // BMR = 10·70 + 6.25·170 − 5·30 − 161 = 700 + 1062.5 − 150 − 161 = 1451.5
    // maint = 1451.5·1.55 = 2249.825 → 2250; target = ·0.85 = 1912.35 → 1912
    private fun female(delta: Int = -15, override: Int? = null) = Profile(
        sex = Sex.FEMALE,
        birthDate = "1996-01-01",
        heightCm = 170.0,
        activity = ActivityLevel.LIGHT,
        formula = Formula.MSJ,
        goal = if (delta < 0) Goal.LOSS else Goal.GAIN,
        kcalDeltaPct = delta,
        targetKcalOverride = override,
        updatedAt = 0L,
    )

    @Test
    fun `deficit - target below maintenance, positive rate and weeks`() {
        val s = GoalSuggestion.suggest(
            profile = female(), weightKg = 70.0, ageYears = 30,
            targetWeightKg = 65.0, stepsActiveKcal = 200,
        )
        assertEquals(2250, s.maintainKcal)
        assertEquals(1912, s.targetKcal)
        assertTrue("цель ниже поддержания", s.targetKcal < s.maintainKcal)
        // затраты = (2250−1451.5) + 200 = ~998
        assertEquals(998, s.burnKcal)
        // дефицит 337.5 ккал/сут → 2362 ккал/нед → 0.307 кг/нед → 0.31
        assertEquals(0.31, s.weeklyRateKg!!, 1e-9)
        // дельта 5 кг / 0.31 → ceil(16.13) = 17 недель
        assertEquals(17, s.weeksToTarget)
        assertEquals(65.0, s.targetWeightKg!!, 1e-9)
        assertTrue(s.notes.isEmpty())
    }

    @Test
    fun `surplus - rate clamped to max 75 hundredths for aggressive delta`() {
        // Дельта +20 % на крупном мужчине: дефицит-наоборот огромный → темп up-кламп 0.75
        val male = Profile(
            sex = Sex.MALE, birthDate = "1986-01-01", heightCm = 190.0,
            activity = ActivityLevel.VERY_HIGH, formula = Formula.MSJ,
            goal = Goal.GAIN, kcalDeltaPct = 20, updatedAt = 0L,
        )
        // BMR = 950 + 1187.5 − 200 + 5 = 1942.5; maint = 4662; target = 5594.4
        val s = GoalSuggestion.suggest(
            profile = male, weightKg = 95.0, ageYears = 40,
            targetWeightKg = 100.0, stepsActiveKcal = null,
        )
        assertEquals(4662, s.maintainKcal)
        assertEquals(5594, s.targetKcal)
        // raw = 932.4·7/7700 = 0.848 → clamp 0.75
        assertEquals(0.75, s.weeklyRateKg!!, 1e-9)
        assertEquals(7, s.weeksToTarget) // 5/0.75 = 6.67 → ceil 7
    }

    @Test
    fun `female floor 1200 clamps computed target with frozen note`() {
        // Пожилая миниатюрная женщина: computed ниже 1200 → кламп + BELOW_FLOOR_MESSAGE_RU
        val p = female(delta = -25)
        // BMR = 10·45 + 1062.5 − 5·70 − 161 = 450 + 1062.5 − 350 − 161 = 1001.5
        // maint = 1552.3, target·0.75 = 1164.2 < 1200 → 1200
        val s = GoalSuggestion.suggest(
            profile = p, weightKg = 45.0, ageYears = 70,
            targetWeightKg = 45.0, stepsActiveKcal = 0,
        )
        assertEquals(1200, s.targetKcal)
        assertTrue(
            "замороженная строка пола",
            s.notes.contains(KcalFloor.BELOW_FLOOR_MESSAGE_RU),
        )
    }

    @Test
    fun `male floor 1500 respected`() {
        val p = Profile(
            sex = Sex.MALE, birthDate = "1956-01-01", heightCm = 160.0,
            activity = ActivityLevel.LOW, formula = Formula.MSJ,
            goal = Goal.LOSS, kcalDeltaPct = -25, updatedAt = 0L,
        )
        // BMR = 520 + 1000 − 350 + 5 = 1175; maint = 1645; target·0.75 = 1233.75 < 1500 → 1500
        val s = GoalSuggestion.suggest(
            profile = p, weightKg = 52.0, ageYears = 70,
            targetWeightKg = null, stepsActiveKcal = 0,
        )
        assertEquals(1500, s.targetKcal)
        assertTrue(s.notes.contains(KcalFloor.BELOW_FLOOR_MESSAGE_RU))
    }

    @Test
    fun `manual override below floor still flags note and clamps suggestion`() {
        val s = GoalSuggestion.suggest(
            profile = female(override = 900), weightKg = 70.0, ageYears = 30,
            targetWeightKg = 65.0, stepsActiveKcal = 100,
        )
        // Рекомендация никогда не ниже пола, даже если профильный override ниже.
        assertEquals(1200, s.targetKcal)
        assertTrue(s.notes.contains(KcalFloor.BELOW_FLOOR_MESSAGE_RU))
    }

    @Test
    fun `null active kcal - burn without steps and honest note`() {
        val withNull = GoalSuggestion.suggest(
            profile = female(), weightKg = 70.0, ageYears = 30,
            targetWeightKg = 65.0, stepsActiveKcal = null,
        )
        val withZero = GoalSuggestion.suggest(
            profile = female(), weightKg = 70.0, ageYears = 30,
            targetWeightKg = 65.0, stepsActiveKcal = 0,
        )
        assertEquals(withZero.burnKcal, withNull.burnKcal)
        assertEquals(withNull.burnKcal, withZero.burnKcal)
        assertTrue(
            "пометка про отсутствующие активные ккал",
            withNull.notes.any { it.contains("без шагов") },
        )
        assertTrue(withZero.notes.none { it.contains("без шагов") })
    }

    @Test
    fun `weight bounds clamp to schema 20-400`() {
        val s = GoalSuggestion.suggest(
            profile = female(), weightKg = 70.0, ageYears = 30,
            targetWeightKg = 999.0, stepsActiveKcal = 0,
        )
        assertEquals(400.0, s.targetWeightKg!!, 1e-9)
        val low = GoalSuggestion.suggest(
            profile = female(), weightKg = 5.0, ageYears = -3,
            targetWeightKg = 1.0, stepsActiveKcal = 0,
        )
        // аргументы клампятся, возрастной негатив → 0; ничего не тонет
        assertEquals(20.0, low.targetWeightKg!!, 1e-9)
        assertNotNull(low.maintainKcal)
    }

    @Test
    fun `delta outside minus25 plus20 clamped before compute`() {
        // Вне CHECK-диапазона → считаем по границе (как в модели), не падаем.
        val wide = GoalSuggestion.suggest(
            profile = female(delta = -90), weightKg = 70.0, ageYears = 30,
            targetWeightKg = 65.0, stepsActiveKcal = 0,
        )
        val edge = GoalSuggestion.suggest(
            profile = female(delta = -25), weightKg = 70.0, ageYears = 30,
            targetWeightKg = 65.0, stepsActiveKcal = 0,
        )
        assertEquals(edge.targetKcal, wide.targetKcal)
    }

    @Test
    fun `no target weight - note, rate null`() {
        val s = GoalSuggestion.suggest(
            profile = female(), weightKg = 70.0, ageYears = 30,
            targetWeightKg = null, stepsActiveKcal = 0,
        )
        assertNull(s.weeklyRateKg)
        assertNull(s.weeksToTarget)
        assertNull(s.targetWeightKg)
        assertTrue(s.notes.any { it.contains("Целевой вес не задан") })
    }

    @Test
    fun `at target weight - note, no rate`() {
        val s = GoalSuggestion.suggest(
            profile = female(), weightKg = 70.0, ageYears = 30,
            targetWeightKg = 70.0, stepsActiveKcal = 0,
        )
        assertNull(s.weeklyRateKg)
        assertTrue(s.notes.any { it.contains("совпадает с целевым") })
    }

    @Test
    fun `tiny deficit - rate floored to 25 hundredths with honest note`() {
        // Дельта −1 %: raw rate ≈ 0.02 → up-кламп 0.25 + пометка «медленнее».
        val s = GoalSuggestion.suggest(
            profile = female(delta = -1), weightKg = 70.0, ageYears = 30,
            targetWeightKg = 65.0, stepsActiveKcal = 0,
        )
        assertEquals(0.25, s.weeklyRateKg!!, 1e-9)
        assertTrue(s.notes.any { it.contains("могут быть медленнее") })
    }
}
