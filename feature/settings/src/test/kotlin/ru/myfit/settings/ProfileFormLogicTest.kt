package ru.myfit.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    // ── Секция «Цели» (Поправки v1.3 §B-1): валидация полей + рекомендация ───

    @Test
    fun `validateGoals blank fields are nulls`() {
        val d = ProfileFormLogic.validateGoals("", "", "")
        assertNull(d.weightKg)
        assertNull(d.kcal)
        assertNull(d.burnKcal)
    }

    @Test
    fun `validateGoals accepts comma decimals and bounds 20-400`() {
        val d = ProfileFormLogic.validateGoals("78,5", "1850", "620")
        assertEquals(78.5, d.weightKg!!, 1e-9)
        assertEquals(1850, d.kcal)
        assertEquals(620, d.burnKcal)
        assertNull(ProfileFormLogic.validateGoals("19", "", "").weightKg)
        assertNull(ProfileFormLogic.validateGoals("401", "", "").weightKg)
        assertNull(ProfileFormLogic.validateGoals("", "abc", "").kcal)
        assertNull(ProfileFormLogic.validateGoals("", "", "499").burnKcal)
        assertNull(ProfileFormLogic.validateGoals("", "18.5", "").kcal) // дробные ккал — не целые
    }

    @Test
    fun `suggestGoals needs weight and valid basics`() {
        // Нет взвешивания — рекомендации нет (не падаем).
        assertNull(
            ProfileFormLogic.suggestGoals(
                sex = Sex.FEMALE, birthDate = "1990-05-04", heightCmText = "170",
                activity = ActivityLevel.LIGHT, goal = Goal.LOSS,
                initial = null, lastWeightKg = null,
                goalWeightText = "", stepsActiveKcal = 0, today = "2026-12-13",
            ),
        )
        // Невалидные основные поля — тоже null.
        assertNull(
            ProfileFormLogic.suggestGoals(
                sex = Sex.FEMALE, birthDate = "мусор", heightCmText = "170",
                activity = ActivityLevel.LIGHT, goal = Goal.LOSS,
                initial = null, lastWeightKg = 70.0,
                goalWeightText = "", stepsActiveKcal = 0, today = "2026-12-13",
            ),
        )
        val s = ProfileFormLogic.suggestGoals(
            sex = Sex.FEMALE, birthDate = "1990-05-04", heightCmText = "170",
            activity = ActivityLevel.LIGHT, goal = Goal.LOSS,
            initial = null, lastWeightKg = 70.0,
            goalWeightText = "65", stepsActiveKcal = 200, today = "2026-12-13",
        )
        assertNotNull(s)
        assertEquals(65.0, s!!.targetWeightKg!!, 1e-9)
        // Дельта цели LOSS = дефолт −15 (поле «Коррекция, %» не читается):
        // BMR = 700 + 1062.5 − 180 − 161 = 1421.5; maint = 2203.325; target = 1872.8 → 1873
        assertEquals(2203, s.maintainKcal)
        assertEquals(1873, s.targetKcal)
        assertTrue(s.targetKcal < s.maintainKcal)
        assertTrue(s.notes.isEmpty()) // пол 1200 не нарушен, активные ккал есть
    }

    @Test
    fun `suggestGoals ignores percent correction field`() {
        // Правка владельца: рекомендации целей считаются от дефолта цели, а не
        // от поля «Коррекция нормы, %»: MAINTAIN → дельта 0 → target == поддержание
        // (если бы читался initial/поле −%, target уехал бы на 25 % ниже).
        val loss = ProfileFormLogic.suggestGoals(
            sex = Sex.FEMALE, birthDate = "1990-05-04", heightCmText = "170",
            activity = ActivityLevel.LIGHT, goal = Goal.MAINTAIN,
            initial = null, lastWeightKg = 70.0,
            goalWeightText = "", stepsActiveKcal = 0, today = "2026-12-13",
        )!!
        assertEquals(loss.maintainKcal, loss.targetKcal)
    }

    @Test
    fun `activityHelpRu covers all five levels in russian`() {
        // Покрытие всех 5 уровней замороженной КФА-шкалы (правка владельца 13.12).
        assertEquals(5, ActivityLevel.entries.size)
        val texts = ActivityLevel.entries.associateWith { ProfileFormLogic.activityHelpRu(it) }
        assertEquals(5, texts.values.distinct().size) // без дублей/заглушек
        texts.forEach { (level, text) ->
            assertTrue("${level.name}: пустой текст", text.isNotBlank())
            assertTrue("${level.name}: нет отсылки к движению", text.contains("шагов") || text.contains("движения"))
        }
        // Риск опечатки в факторах замороженной шкалы: сверка множителей.
        assertEquals(1.4, ActivityLevel.LOW.factor, 1e-9)
        assertEquals(1.55, ActivityLevel.LIGHT.factor, 1e-9)
        assertEquals(1.7, ActivityLevel.MODERATE.factor, 1e-9)
        assertEquals(2.0, ActivityLevel.HIGH.factor, 1e-9)
        assertEquals(2.4, ActivityLevel.VERY_HIGH.factor, 1e-9)
    }

    @Test
    fun `formatKg drops trailing zero and uses comma`() {
        assertEquals("75", formatKg(75.0))
        assertEquals("75,5", formatKg(75.5))
    }
}
