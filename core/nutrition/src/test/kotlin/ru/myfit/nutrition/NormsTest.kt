package ru.myfit.nutrition

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.myfit.model.ActivityLevel
import ru.myfit.model.Formula
import ru.myfit.model.Goal
import ru.myfit.model.Profile
import ru.myfit.model.Sex

/**
 * Табличные кейсы норм (ТЗ §11.2): Mifflin ♂/♀, HB revised, все 5 градаций КФА,
 * коррекция цели ±delta, ручной override, сплит Б/Ж/У 30/30/40.
 */
class NormsTest {

    private val calc = NormsCalculator()

    private fun profile(
        sex: Sex = Sex.MALE,
        formula: Formula = Formula.MSJ,
        activity: ActivityLevel = ActivityLevel.LOW,
        deltaPct: Int = 0,
        override: Int? = null,
    ) = Profile(
        sex = sex,
        birthDate = "1996-06-01",
        heightCm = if (sex == Sex.MALE) 180.0 else 165.0,
        activity = activity,
        formula = formula,
        goal = Goal.MAINTAIN,
        kcalDeltaPct = deltaPct,
        targetKcalOverride = override,
        updatedAt = 0L,
    )

    // ── ВОО: эталонные ручные расчёты по формулам ТЗ §3.3 ─────────────────────

    @Test
    fun `mifflin male table case`() {
        // ♂ 80 кг, 180 см, 30 лет: 800 + 1125 − 150 + 5 = 1780
        assertEquals(1780.0, MifflinStJeor.bmr(Sex.MALE, 80.0, 180.0, 30), 1e-9)
    }

    @Test
    fun `mifflin female table case`() {
        // ♀ 60 кг, 165 см, 30 лет: 600 + 1031.25 − 150 − 161 = 1320.25
        assertEquals(1320.25, MifflinStJeor.bmr(Sex.FEMALE, 60.0, 165.0, 30), 1e-9)
    }

    @Test
    fun `harris_benedict revised table cases`() {
        // ♂: 864 + 1096 + 900.54 − 204 = 2656.54
        assertEquals(2656.54, HarrisBenedictRevised.bmr(Sex.MALE, 80.0, 180.0, 30), 1e-9)
        // ♀: 925 + 573.78 + 305.25 − 140.28 = 1663.75
        assertEquals(1663.75, HarrisBenedictRevised.bmr(Sex.FEMALE, 60.0, 165.0, 30), 1e-9)
    }

    @Test
    fun `hb systematically higher than msj`() {
        val msj = MifflinStJeor.bmr(Sex.MALE, 80.0, 180.0, 30)
        val hb = HarrisBenedictRevised.bmr(Sex.MALE, 80.0, 180.0, 30)
        assertEquals(true, hb > msj)
    }

    // ── КФА: все пять замороженных градаций ───────────────────────────────────

    @Test
    fun `kfa scale all levels`() {
        val bmr = 1780.0
        val expected = mapOf(
            ActivityLevel.LOW to 2492.0,        // ×1.4
            ActivityLevel.LIGHT to 2759.0,      // ×1.55
            ActivityLevel.MODERATE to 3026.0,   // ×1.7
            ActivityLevel.HIGH to 3560.0,       // ×2.0
            ActivityLevel.VERY_HIGH to 4272.0,  // ×2.4
        )
        for ((level, target) in expected) {
            val norms = calc.compute(profile(activity = level), weightKg = 80.0, ageYears = 30)
            assertEquals("КФА ${level.dbKey}", level.factor, norms.kfa, 1e-9)
            assertEquals("таргет ${level.dbKey}", target, norms.targetKcal, 0.05)
        }
    }

    // ── Коррекция цели (дефицит/профицит) ─────────────────────────────────────

    @Test
    fun `goal delta loss and gain`() {
        val base = calc.compute(profile(), 80.0, 30).targetKcal // 2492
        // Коррекция цели — процент из профиля (ТЗ §4.8 kcal_delta_pct −25..+20).
        // −20 % от 2492 = −498.4 ккал (дефицит ~500), +20 % = +498.4 (профицит).
        val loss = calc.compute(profile(deltaPct = -20), 80.0, 30).targetKcal
        assertEquals(base * 0.8, loss, 0.05)
        assertEquals(498.4, base - loss, 0.05)
        val gain = calc.compute(profile(deltaPct = 20), 80.0, 30).targetKcal
        assertEquals(base * 1.2, gain, 0.05)
        assertEquals(498.4, gain - base, 0.05)
    }

    @Test
    fun `explicit minus and plus 500 kcal via override`() {
        // Ручной переопределённый таргет = норма ±500 ккал (кейс чек-листа M1).
        val base = calc.compute(profile(activity = ActivityLevel.MODERATE), 80.0, 30).targetKcal
        assertEquals(3026.0, base, 0.05)
        assertEquals(2526.0, calc.compute(profile(activity = ActivityLevel.MODERATE, override = 2526), 80.0, 30).targetKcal, 1e-9)
        assertEquals(3526.0, calc.compute(profile(activity = ActivityLevel.MODERATE, override = 3526), 80.0, 30).targetKcal, 1e-9)
    }

    @Test
    fun `target override wins`() {
        val norms = calc.compute(profile(override = 2000), 80.0, 30)
        assertEquals(2000.0, norms.targetKcal, 1e-9)
    }

    // ── Сплит макросов 30/30/40 ───────────────────────────────────────────────

    @Test
    fun `macro split 30 30 40`() {
        val norms = calc.compute(
            profile(activity = ActivityLevel.MODERATE, override = 2000), 80.0, 30,
        )
        // Б: 2000*0.3/4 = 150 г; Ж: 2000*0.3/9 = 66.7 г; У: 2000*0.4/4 = 200 г
        assertEquals(150.0, norms.proteinG, 0.05)
        assertEquals(66.7, norms.fatG, 0.05)
        assertEquals(200.0, norms.carbG, 0.05)
        // Обратная проверка калорий из макросов = таргет (±округление).
        val kcalFromMacros =
            norms.proteinG * 4 + norms.fatG * 9 + norms.carbG * 4
        assertEquals(2000.0, kcalFromMacros, 0.5)
    }

    @Test
    fun `hb formula flows through compute`() {
        val norms = calc.compute(profile(formula = Formula.HB), 80.0, 30)
        // HB ♂ 2656.54 × 1.4 = 3719.156 → округление до 0.1
        assertEquals(2656.5, norms.bmr, 0.05)
        assertEquals(3719.2, norms.targetKcal, 0.1)
    }

    // ── Кэтч-Мак-Олди и режим 'auto' (требование владельца 13.12, ТЗ §3.3) ────

    @Test
    fun `katch table case bf20 80kg`() {
        // LBM = 80 × (1 − 0.20) = 64 кг; BMR = 370 + 21.6 × 64 = 1752.4
        assertEquals(64.0, KatchMcArdle.lbm(80.0, 20.0), 1e-9)
        assertEquals(1752.4, KatchMcArdle.bmr(80.0, 20.0), 1e-9)
    }

    @Test
    fun `auto mode picks katch when bf known else msj`() {
        // auto + BF=20 % → Katch 1752.4
        val withBf = calc.compute(
            profile(formula = Formula.AUTO).copy(bodyFatPct = 20.0), 80.0, 30,
        )
        assertEquals(1752.4, withBf.bmr, 0.05)
        // auto без BF → MSJ (♂ 80/180/30 = 1780)
        val noBf = calc.compute(profile(formula = Formula.AUTO), 80.0, 30)
        assertEquals(1780.0, noBf.bmr, 0.05)
    }

    @Test
    fun `explicit katch formula and graceful degradation without bf`() {
        val withBf = calc.compute(
            profile(formula = Formula.KATCH).copy(bodyFatPct = 20.0), 80.0, 30,
        )
        assertEquals(1752.4, withBf.bmr, 0.05)
        // katch без BF неопределим → деградация в MSJ, не краш.
        val noBf = calc.compute(profile(formula = Formula.KATCH), 80.0, 30)
        assertEquals(1780.0, noBf.bmr, 0.05)
    }
}
