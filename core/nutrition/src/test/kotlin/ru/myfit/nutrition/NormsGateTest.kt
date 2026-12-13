package ru.myfit.nutrition

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.myfit.model.ActivityLevel
import ru.myfit.model.BfSource
import ru.myfit.model.Formula
import ru.myfit.model.Goal
import ru.myfit.model.Profile
import ru.myfit.model.Sex

/**
 * Гейты фикс-волны compliance-core (аудит M4/M5):
 * - пол РПП (ТЗ §3.3/§5.5 C-11): computed ниже 1200/1500 → floor + флаг;
 *   override ниже пола → значение владельца + флаг (пол override не касается);
 * - BF-гейт (ТЗ §5.5 C-1): AUTO+Katch только при bfSource=MANUAL;
 *   при PHOTO — MSJ; явный KATCH работает всегда.
 */
class NormsGateTest {

    private val calc = NormsCalculator()

    private fun profile(
        sex: Sex = Sex.FEMALE,
        formula: Formula = Formula.MSJ,
        activity: ActivityLevel = ActivityLevel.LOW,
        deltaPct: Int = 0,
        override: Int? = null,
        bodyFatPct: Double? = null,
        bfSource: BfSource = BfSource.MANUAL,
    ) = Profile(
        sex = sex,
        birthDate = "1996-06-01",
        heightCm = if (sex == Sex.MALE) 180.0 else 165.0,
        activity = activity,
        bodyFatPct = bodyFatPct,
        bfSource = bfSource,
        formula = formula,
        goal = Goal.MAINTAIN,
        kcalDeltaPct = deltaPct,
        targetKcalOverride = override,
        updatedAt = 0L,
    )

    // ── M4: пол РПП ──────────────────────────────────────────────────────────

    @Test
    fun `floor values per sex`() {
        assertEquals(1200.0, NormsFloor.floorKcal(Sex.FEMALE), 1e-9)
        assertEquals(1500.0, NormsFloor.floorKcal(Sex.MALE), 1e-9)
    }

    @Test
    fun `computed below floor clamps to floor and warns`() {
        // ♀ 40 кг, 150 см, 60 лет, низкая КФА, −25 %:
        // BMR = 400 + 937.5 − 300 − 161 = 876.5; ×1.4×0.75 = 919.275 < 1200.
        val p = profile(
            sex = Sex.FEMALE,
            deltaPct = -25,
        ).copy(heightCm = 150.0, birthDate = "1966-01-01")
        val norms = calc.compute(p, weightKg = 40.0, ageYears = 60)
        assertEquals(1200.0, norms.targetKcal, 1e-9)
        assertTrue("нужен флаг предупреждения", norms.needsFloorWarning)
        // Макросы пересчитаны от пола, не от исходного расчёта.
        assertEquals(90.0, norms.proteinG, 0.05) // 1200×0.30/4
    }

    @Test
    fun `computed above floor passes through without warning`() {
        val norms = calc.compute(profile(), 60.0, 30)
        assertFalse(norms.needsFloorWarning)
        assertTrue(norms.targetKcal >= 1200.0)
    }

    @Test
    fun `override below floor keeps value but sets warning`() {
        // Ручной override ниже пола: значение НЕ поднимается (решение за UI),
        // но флаг предупреждения стоит (плашка bannerErrBg, UI-DOC §8.7).
        val f = calc.compute(profile(override = 1100), 60.0, 30)
        assertEquals(1100.0, f.targetKcal, 1e-9)
        assertTrue("override 1100 < 1200 → warning", f.needsFloorWarning)

        val m = calc.compute(profile(sex = Sex.MALE, override = 1450), 80.0, 30)
        assertEquals(1450.0, m.targetKcal, 1e-9)
        assertTrue("override 1450 < мужского пола 1500 → warning", m.needsFloorWarning)
    }

    @Test
    fun `male floor boundary 1500 exact is not below floor`() {
        val m = calc.compute(profile(sex = Sex.MALE, override = 1500), 80.0, 30)
        assertEquals(1500.0, m.targetKcal, 1e-9)
        assertFalse("ровно пол — не ниже пола", m.needsFloorWarning)
    }

    @Test
    fun `override above floor no warning`() {
        assertFalse(calc.compute(profile(override = 1800), 60.0, 30).needsFloorWarning)
    }

    // ── M5: гейт BF-источника для AUTO ───────────────────────────────────────

    @Test
    fun `auto with manual bf uses katch`() {
        val p = profile(formula = Formula.AUTO, bodyFatPct = 20.0, bfSource = BfSource.MANUAL)
        val norms = calc.compute(p, weightKg = 80.0, ageYears = 30)
        // Katch: 370 + 21.6×64 = 1752.4
        assertEquals(1752.4, norms.bmr, 0.05)
    }

    @Test
    fun `auto with photo bf falls back to msj`() {
        // ТЗ §5.5 C-1: BF «оценка по фото» Кэтч не включает — MSJ.
        val p = profile(sex = Sex.MALE, formula = Formula.AUTO, bodyFatPct = 20.0, bfSource = BfSource.PHOTO)
        val norms = calc.compute(p, weightKg = 80.0, ageYears = 30)
        // MSJ ♂ 80/180/30 = 1780
        assertEquals(1780.0, norms.bmr, 0.05)
    }

    @Test
    fun `explicit katch ignores bf source`() {
        // Осознанный выбор владельца (ТЗ §5.5): явный 'katch' работает и с PHOTO.
        val p = profile(
            sex = Sex.MALE,
            formula = Formula.KATCH,
            bodyFatPct = 20.0,
            bfSource = BfSource.PHOTO,
        )
        val norms = calc.compute(p, weightKg = 80.0, ageYears = 30)
        assertEquals(1752.4, norms.bmr, 0.05)
    }

    @Test
    fun `bf source defaults to manual`() {
        val p = Profile(
            sex = Sex.FEMALE,
            birthDate = "1996-06-01",
            heightCm = 165.0,
            activity = ActivityLevel.LIGHT,
            updatedAt = 0L,
        )
        assertEquals(BfSource.MANUAL, p.bfSource)
    }

    @Test
    fun `db keys stable`() {
        assertEquals("manual", BfSource.MANUAL.dbKey)
        assertEquals("photo", BfSource.PHOTO.dbKey)
        assertEquals(BfSource.PHOTO, BfSource.fromKey("photo"))
        assertEquals(null, BfSource.fromKey("bogus"))
    }
}
