package ru.myfit.model

/**
 * Профиль-синглтон (id = 1) и расчётные нормы (ТЗ §4.8).
 * Формулировки CHECK'ов — зеркало MyFitSchemaV01.
 */

/** Формула ВОО (profiles.formula: 'auto' | 'msj' | 'hb' | 'katch', ТЗ §4.8 ред. 13.12). */
enum class Formula(val dbKey: String) {
    /**
     * Katch-McArdle при body_fat_pct != null **и bf_source == MANUAL**, иначе MSJ
     * (заморожено, требование владельца + гейт ТЗ §5.5 C-1: оценка по фото
     * Кэтч не включает). Явный выбор KATCH пользователем возможен всегда.
     */
    AUTO("auto"),
    MSJ("msj"),
    HB("hb"),
    KATCH("katch"),
    ;

    companion object {
        fun fromKey(key: String): Formula? = entries.firstOrNull { it.dbKey == key }
    }
}

/**
 * Происхождение % жира (profiles.bf_source CHECK ('manual','photo'), ТЗ §5.5
 * v1.1 C-1): 'manual' — ручной ввод/правка (включает Katch в режиме 'auto');
 * 'photo' — применение визуальной оценки (в 'auto' Кэтч ЗАПРЕЩЁН, считаем MSJ —
 * грубая оценка с ошибкой >10 п.п. не должна ускорять норму).
 */
enum class BfSource(val dbKey: String) {
    MANUAL("manual"),
    PHOTO("photo"),
    ;

    companion object {
        fun fromKey(key: String): BfSource? = entries.firstOrNull { it.dbKey == key }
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

/**
 * Тип дневной активности из анкеты (profiles.activity_type, ТЗ §4.8 v1.2 —
 * анкета владельца 13.12). Отличается от шкалы КФА [ActivityLevel]: это
 * качественный портрет для LLM-профилирования, а не множитель нормы.
 */
enum class ActivityType(val dbKey: String, val labelRu: String) {
    OFFICE("office", "Офисная"),
    ON_FOOT("on_foot", "На ногах"),
    PHYSICAL("physical", "Физическая"),
    SHIFT("shift", "Сменная"),
    ;

    companion object {
        fun fromKey(key: String): ActivityType? = entries.firstOrNull { it.dbKey == key }
    }
}

/** Привычка перекусов (profiles.snack_habit, ТЗ §4.8 v1.2). */
enum class SnackHabit(val dbKey: String, val labelRu: String) {
    NONE("none", "Нет"),
    SWEET("sweet", "Сладкое"),
    SALTY("salty", "Солёное"),
    MIXED("mixed", "Разное"),
    ;

    companion object {
        fun fromKey(key: String): SnackHabit? = entries.firstOrNull { it.dbKey == key }
    }
}

/** Употребление алкоголя (profiles.alcohol, ТЗ §4.8 v1.2). */
enum class Alcohol(val dbKey: String, val labelRu: String) {
    NONE("none", "Нет"),
    OCCASIONAL("occasional", "Редко"),
    WEEKLY("weekly", "Еженедельно"),
    ;

    companion object {
        fun fromKey(key: String): Alcohol? = entries.firstOrNull { it.dbKey == key }
    }
}

/** Курение (profiles.smoking, ТЗ §4.8 v1.2). */
enum class Smoking(val dbKey: String, val labelRu: String) {
    NO("no", "Не курю"),
    YES("yes", "Курю"),
    QUIT("quit", "Бросил"),
    ;

    companion object {
        fun fromKey(key: String): Smoking? = entries.firstOrNull { it.dbKey == key }
    }
}

/** Диетический стиль (profiles.diet_style, ТЗ §4.8 v1.2). */
enum class DietStyle(val dbKey: String, val labelRu: String) {
    NONE("none", "Без особенностей"),
    VEGETARIAN("vegetarian", "Вегетарианец"),
    VEGAN("vegan", "Веган"),
    HALAL("halal", "Халяль"),
    KETO("keto", "Кето"),
    PALEO("paleo", "Палео"),
    INTERMITTENT_FASTING("intermittent_fasting", "Интерв. питание"),
    ;

    companion object {
        fun fromKey(key: String): DietStyle? = entries.firstOrNull { it.dbKey == key }
    }
}

/** Стиль приготовления еды (profiles.cooking_style, ТЗ §4.8 v1.2). */
enum class CookingStyle(val dbKey: String, val labelRu: String) {
    HOME("home", "Дома"),
    CANTEEN("canteen", "Столовая"),
    DELIVERY("delivery", "Доставка"),
    MIXED("mixed", "Смешанно"),
    ;

    companion object {
        fun fromKey(key: String): CookingStyle? = entries.firstOrNull { it.dbKey == key }
    }
}

data class Profile(
    val name: String? = null, // имя владельца: приветствие Дневника, персонализация отчётов
    val sex: Sex,
    val birthDate: String, // 'YYYY-MM-DD'; возраст derived
    val heightCm: Double,
    val activity: ActivityLevel,
    val bodyFatPct: Double? = null, // опц.; при наличии включает Кэтч-Мак-Олди (ТЗ §3.3/§4.8)
    /** Происхождение BF (ТЗ §5.5 C-1): PHOTO блокирует Katch в режиме AUTO. */
    val bfSource: BfSource = BfSource.MANUAL,
    val formula: Formula = Formula.AUTO,
    val goal: Goal = Goal.MAINTAIN,
    val kcalDeltaPct: Int = 0, // диапазон −25..+20 (ТЗ §4.8)
    val strideCm: Double? = null, // дефолт stride = рост × 0.415 (заморожено)
    val targetKcalOverride: Int? = null,
    // ── Анкета владельца (ТЗ §4.8 v1.2, 13.12): всё nullable, необязательно ──
    val activityType: ActivityType? = null,
    val typicalMeals: List<String>? = null, // JSON-массив в БД (profiles.typical_meals)
    val mealFreq: Int? = null, // приёмов пищи в день 2..6
    val snackHabit: SnackHabit? = null,
    val waterCups: Int? = null, // стаканов воды в день 0..15
    val sleepHours: Int? = null, // часов сна 0..14
    val alcohol: Alcohol? = null,
    val smoking: Smoking? = null,
    val dietStyle: DietStyle? = null,
    val foodDislikes: String? = null, // CSV через запятую
    val cookingStyle: CookingStyle? = null,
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
    /**
     * Флаг гейта РПП (ТЗ §3.3/§5.5 C-11): итоговый targetKcal ниже пола
     * 1200 ккал (Ж) / 1500 ккал (М) — UI обязан показать предупреждение
     * (bannerErrBg в NormsCard). Ставится и на ручной override (пол не
     * перекрывает, но предупреждение требуется); блокировка — решение UI.
     */
    val needsFloorWarning: Boolean = false,
)

/** Возраст по дате рождения (группировочный ключ — локальная дата). */
fun ageYears(birthDate: String, today: String): Int {
    val b = birthDate.split('-').map { it.toInt() }
    val t = today.split('-').map { it.toInt() }
    var age = t[0] - b[0]
    if (t[1] < b[1] || (t[1] == b[1] && t[2] < b[2])) age -= 1
    return age.coerceAtLeast(0)
}
