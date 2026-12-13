package ru.myfit.model

/**
 * Профиль-синглтон (id = 1) и расчётные нормы (ТЗ §4.8).
 * Формулировки CHECK'ов — зеркало MyFitSchemaV01.
 */

/** Формула ВОО (profiles.formula: 'auto' | 'msj' | 'hb' | 'katch', ТЗ §4.8 ред. 13.12). */
enum class Formula(val dbKey: String) {
    /** Katch-McArdle при наличии body_fat_pct, иначе MSJ (заморожено, требование владельца). */
    AUTO("auto"),
    MSJ("msj"),
    HB("hb"),
    KATCH("katch"),
    ;

    companion object {
        fun fromKey(key: String): Formula? = entries.firstOrNull { it.dbKey == key }
    }
}

/** Цель по весу (profiles.goal, ТЗ §4.8). */
enum class Goal(val dbKey: String) {
    LOSS("loss"),
    MAINTAIN("maintain"),
    GAIN("gain"),
    ;

    companion object {
        fun fromKey(key: String): Goal? = entries.firstOrNull { it.dbKey == key }
    }
}

/**
 * Шкала КФА — замороженные дефолтные градации приложения (ТЗ §3.3,
 * ключи profiles.activity 'a14'…'a24').
 */
enum class ActivityLevel(val dbKey: String, val factor: Double) {
    LOW("a14", 1.4),
    LIGHT("a155", 1.55),
    MODERATE("a17", 1.7),
    HIGH("a20", 2.0),
    VERY_HIGH("a24", 2.4),
    ;

    companion object {
        fun fromKey(key: String): ActivityLevel? = entries.firstOrNull { it.dbKey == key }
    }
}

data class Profile(
    val sex: Sex,
    val birthDate: String, // 'YYYY-MM-DD'; возраст derived
    val heightCm: Double,
    val activity: ActivityLevel,
    val bodyFatPct: Double? = null, // опц.; при наличии включает Кэтч-Мак-Олди (ТЗ §3.3/§4.8)
    val formula: Formula = Formula.AUTO,
    val goal: Goal = Goal.MAINTAIN,
    val kcalDeltaPct: Int = 0, // диапазон −25..+20 (ТЗ §4.8)
    val strideCm: Double? = null, // дефолт stride = рост × 0.415 (заморожено)
    val targetKcalOverride: Int? = null,
    val updatedAt: Long,
)

/** Итог расчёта норм на день (зеркало norms_daily, ТЗ §4.8). */
data class Norms(
    val bmr: Double,
    val kfa: Double,
    val targetKcal: Double,
    val proteinG: Double,
    val fatG: Double,
    val carbG: Double,
)

/** Возраст по дате рождения (группировочный ключ — локальная дата). */
fun ageYears(birthDate: String, today: String): Int {
    val b = birthDate.split('-').map { it.toInt() }
    val t = today.split('-').map { it.toInt() }
    var age = t[0] - b[0]
    if (t[1] < b[1] || (t[1] == b[1] && t[2] < b[2])) age -= 1
    return age.coerceAtLeast(0)
}
