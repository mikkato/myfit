package ru.myfit.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import ru.myfit.model.ActivityLevel
import ru.myfit.model.ActivityType
import ru.myfit.model.Alcohol
import ru.myfit.model.BfSource
import ru.myfit.model.CookingStyle
import ru.myfit.model.DietStyle
import ru.myfit.model.Formula
import ru.myfit.model.Goal
import ru.myfit.model.Profile
import ru.myfit.model.SnackHabit
import ru.myfit.model.Smoking
import ru.myfit.model.Sex

/**
 * Чистая сборка Profile из формы (ТЗ §9.1.2/§4.8): валидация даты/роста/дельты,
 * сохранение не-формовых полей из initial AS IS.
 */
class ProfileFormLogicTest {

    private val initial = Profile(
        sex = Sex.FEMALE,
        birthDate = "1990-05-04",
        heightCm = 168.0,
        activity = ActivityLevel.LIGHT,
        bodyFatPct = 27.0,
        bfSource = BfSource.PHOTO,
        formula = Formula.HB,
        goal = Goal.MAINTAIN,
        kcalDeltaPct = 0,
        strideCm = 70.0,
        targetKcalOverride = 1800,
        updatedAt = 1L,
    )

    private fun build(
        birth: String = "1990-05-04",
        height: String = "170",
        delta: String = "-15",
        init: Profile? = initial,
    ) = ProfileFormLogic.buildProfile(
        sex = Sex.FEMALE, birthDate = birth, heightCmText = height,
        activity = ActivityLevel.MODERATE, goal = Goal.LOSS, deltaPctText = delta,
        initial = init, nowMs = 42L,
    )

    @Test
    fun `valid input builds profile and keeps non-form fields`() {
        val p = build()
        assertNotNull(p)
        p!!
        assertEquals("1990-05-04", p.birthDate)
        assertEquals(170.0, p.heightCm, 0.0)
        assertEquals(ActivityLevel.MODERATE, p.activity)
        assertEquals(Goal.LOSS, p.goal)
        assertEquals(-15, p.kcalDeltaPct)
        assertEquals(42L, p.updatedAt)
        // AS IS из initial (редакторы M3/M5 не затираются):
        assertEquals(27.0, p.bodyFatPct!!, 0.0)
        assertEquals(BfSource.PHOTO, p.bfSource)
        assertEquals(Formula.HB, p.formula)
        assertEquals(70.0, p.strideCm!!, 0.0)
        assertEquals(1800, p.targetKcalOverride)
    }

    @Test
    fun `invalid birth date rejected`() {
        assertNull(build(birth = "04.05.1990"))
        assertNull(build(birth = "1990-13-04"))
        assertNull(build(birth = "2999-01-01"))
    }

    @Test
    fun `height outside 100-250 rejected`() {
        assertNull(build(height = "90"))
        assertNull(build(height = "260"))
        assertNull(build(height = "abc"))
    }

    @Test
    fun `delta outside minus25-plus20 rejected`() {
        assertNull(build(delta = "-26"))
        assertNull(build(delta = "21"))
        assertEquals(-25, build(delta = "-25")!!.kcalDeltaPct)
        assertEquals(20, build(delta = "20")!!.kcalDeltaPct)
    }

    @Test
    fun `first save without initial gets defaults`() {
        val p = build(init = null)!!
        assertEquals(BfSource.MANUAL, p.bfSource)
        assertEquals(Formula.AUTO, p.formula)
        assertNull(p.bodyFatPct)
        assertNull(p.strideCm)
        assertNull(p.targetKcalOverride)
    }

    @Test
    fun `defaultDeltaPct by goal`() {
        assertEquals(-15, ProfileFormLogic.defaultDeltaPct(Goal.LOSS))
        assertEquals(0, ProfileFormLogic.defaultDeltaPct(Goal.MAINTAIN))
        assertEquals(10, ProfileFormLogic.defaultDeltaPct(Goal.GAIN))
    }

    // ── Анкета (ТЗ §4.8 v1.2, 13.12) ─────────────────────────────────────────

    @Test
    fun `anketa fields flow into built profile`() {
        val p = ProfileFormLogic.buildProfile(
            sex = Sex.FEMALE, birthDate = "1990-05-04", heightCmText = "170",
            activity = ActivityLevel.MODERATE, goal = Goal.LOSS, deltaPctText = "-15",
            initial = null, nowMs = 42L,
            activityType = ActivityType.OFFICE,
            typicalMeals = listOf("Овсянка", "Курица-гриль"),
            mealFreq = 4,
            snackHabit = SnackHabit.SWEET,
            waterCups = 5,
            sleepHours = 7,
            alcohol = Alcohol.OCCASIONAL,
            smoking = Smoking.NO,
            dietStyle = DietStyle.KETO,
            foodDislikes = "  грибы, манка  ",
            cookingStyle = CookingStyle.HOME,
        )!!
        assertEquals(ActivityType.OFFICE, p.activityType)
        assertEquals(listOf("Овсянка", "Курица-гриль"), p.typicalMeals)
        assertEquals(4, p.mealFreq)
        assertEquals(SnackHabit.SWEET, p.snackHabit)
        assertEquals(5, p.waterCups)
        assertEquals(7, p.sleepHours)
        assertEquals(Alcohol.OCCASIONAL, p.alcohol)
        assertEquals(Smoking.NO, p.smoking)
        assertEquals(DietStyle.KETO, p.dietStyle)
        assertEquals("грибы, манка", p.foodDislikes) // trim
        assertEquals(CookingStyle.HOME, p.cookingStyle)
    }

    @Test
    fun `empty anketa stores nulls and never blocks save`() {
        val p = build()!!
        assertNull(p.activityType)
        assertNull(p.typicalMeals) // пустой список → null
        assertNull(p.mealFreq)
        assertNull(p.snackHabit)
        assertNull(p.waterCups)
        assertNull(p.sleepHours)
        assertNull(p.alcohol)
        assertNull(p.smoking)
        assertNull(p.dietStyle)
        assertNull(p.foodDislikes) // пустая строка → null
        assertNull(p.cookingStyle)
    }

    @Test
    fun `blank foodDislikes trimmed to null`() {
        val p = ProfileFormLogic.buildProfile(
            sex = Sex.FEMALE, birthDate = "1990-05-04", heightCmText = "170",
            activity = ActivityLevel.MODERATE, goal = Goal.LOSS, deltaPctText = "-15",
            initial = null, nowMs = 42L, foodDislikes = "   ",
        )!!
        assertNull(p.foodDislikes)
    }

    @Test
    fun `parseMealInput splits csv trims and dedupes`() {
        assertEquals(
            listOf("Овсянка", "Курица-гриль"),
            ProfileFormLogic.parseMealInput("  Овсянка, Курица-гриль,Овсянка, , "),
        )
        assertEquals(emptyList<String>(), ProfileFormLogic.parseMealInput(" , , "))
    }

    @Test
    fun `mealsToJsonOrNull empty is null and json is array`() {
        assertNull(ProfileFormLogic.mealsToJsonOrNull(emptyList()))
        val json = ProfileFormLogic.mealsToJsonOrNull(listOf("Борщ", "Плов"))
        assertEquals("""["Борщ","Плов"]""", json)
    }
}
