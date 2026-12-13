package ru.myfit.nutrition

import ru.myfit.model.ActivityLevel
import ru.myfit.model.Formula
import ru.myfit.model.Goal
import ru.myfit.model.Norms
import ru.myfit.model.Profile
import ru.myfit.model.Sex
import kotlin.math.roundToInt

/**
 * Расчёт норм (ТЗ §3.3). Чистый Kotlin, host-тестируется (NormsTest).
 *
 * ВОО — Миффлин-Сан Жеор (заморожена дефолтом; PMID 15883556) или
 * Harris-Benedict revised (выбор спортсмена, систематически завышает).
 * КФА — замороженная шкала приложения 1.4/1.55/1.7/2.0/2.4.
 * targetKcal = ВОО × КФА × (1 + kcal_delta_pct/100), ручной override — выше всего.
 * Сплит Б/Ж/У — 30/30/40 % ккал (замороженный дефолт §4.8).
 */

object MifflinStJeor {
    /** ♂ 10W + 6.25H − 5A + 5; ♀ 10W + 6.25H − 5A − 161 (ТЗ §3.3). */
    fun bmr(sex: Sex, weightKg: Double, heightCm: Double, ageYears: Int): Double =
        10.0 * weightKg + 6.25 * heightCm - 5.0 * ageYears + if (sex == Sex.MALE) 5.0 else -161.0
}

object HarrisBenedictRevised {
    /** Revised Harris-Benedict (Roza & Shizgal 1984). */
    fun bmr(sex: Sex, weightKg: Double, heightCm: Double, ageYears: Int): Double =
        if (sex == Sex.MALE) {
            864.0 + 13.7 * weightKg + 5.003 * heightCm - 6.8 * ageYears
        } else {
            925.0 + 9.563 * weightKg + 1.850 * heightCm - 4.676 * ageYears
        }
}

/**
 * Кэтч-Мак-Олди (заморожено, требование владельца 13.12, ТЗ §3.3):
 * `bmr = 370 + 21.6 × LBM`, `LBM = W × (1 − BF/100)` — точнее при известной
 * композиции тела; включается автоматически в режиме 'auto' при body_fat_pct != null.
 */
object KatchMcArdle {
    fun lbm(weightKg: Double, bodyFatPct: Double): Double =
        weightKg * (1.0 - bodyFatPct / 100.0)

    fun bmr(weightKg: Double, bodyFatPct: Double): Double =
        370.0 + 21.6 * lbm(weightKg, bodyFatPct)
}

object KfaScale {
    /** Замороженная пенташкала (ТЗ §3.3). */
    val levels: List<ActivityLevel> = ActivityLevel.entries
    fun factor(level: ActivityLevel): Double = level.factor
}

/** Сплит макросов по ккал: замороженный дефолт 30/30/40 (ТЗ §4.8). */
object MacroSplit {
    const val PROTEIN_PCT = 0.30
    const val FAT_PCT = 0.30
    const val CARB_PCT = 0.40
    const val KCAL_PER_G_PROTEIN = 4.0
    const val KCAL_PER_G_FAT = 9.0
    const val KCAL_PER_G_CARB = 4.0

    fun proteinG(targetKcal: Double): Double = targetKcal * PROTEIN_PCT / KCAL_PER_G_PROTEIN
    fun fatG(targetKcal: Double): Double = targetKcal * FAT_PCT / KCAL_PER_G_FAT
    fun carbG(targetKcal: Double): Double = targetKcal * CARB_PCT / KCAL_PER_G_CARB
}

class NormsCalculator {

    /**
     * ВОО по активной формуле (ТЗ §4.8 ред. 13.12):
     * auto → Katch при известном BF, иначе MSJ; katch при BF==null деградирует в MSJ
     * (Кэтч без композиции тела неопределим).
     */
    fun bmr(profile: Profile, weightKg: Double, ageYears: Int): Double =
        when (profile.formula) {
            Formula.MSJ -> MifflinStJeor.bmr(profile.sex, weightKg, profile.heightCm, ageYears)
            Formula.HB -> HarrisBenedictRevised.bmr(profile.sex, weightKg, profile.heightCm, ageYears)
            Formula.KATCH -> profile.bodyFatPct?.let { KatchMcArdle.bmr(weightKg, it) }
                ?: MifflinStJeor.bmr(profile.sex, weightKg, profile.heightCm, ageYears)
            Formula.AUTO -> profile.bodyFatPct?.let { KatchMcArdle.bmr(weightKg, it) }
                ?: MifflinStJeor.bmr(profile.sex, weightKg, profile.heightCm, ageYears)
        }

    /**
     * Целевые калории: ВОО × КФА с коррекцией цели из профиля
     * (kcal_delta_pct, диапазон −25..+20, ТЗ §4.8); target_kcal_override
     * перекрывает расчёт полностью.
     */
    fun compute(profile: Profile, weightKg: Double, ageYears: Int): Norms {
        val bmr = bmr(profile, weightKg, ageYears)
        val kfa = KfaScale.factor(profile.activity)
        val maint = bmr * kfa
        val target = profile.targetKcalOverride?.toDouble()
            ?: maint * (1.0 + profile.kcalDeltaPct / 100.0)
        return Norms(
            bmr = bmr.round1(),
            kfa = kfa,
            targetKcal = target.round1(),
            proteinG = MacroSplit.proteinG(target).round1(),
            fatG = MacroSplit.fatG(target).round1(),
            carbG = MacroSplit.carbG(target).round1(),
        )
    }

    /** Дефолтная коррекция цели в %, если пользователь её не задал (ТЗ §4.8 goal). */
    fun defaultDeltaPct(goal: Goal): Int = when (goal) {
        Goal.LOSS -> -15
        Goal.MAINTAIN -> 0
        Goal.GAIN -> 10
    }

    private fun Double.round1(): Double = (this * 10).roundToInt() / 10.0
}
