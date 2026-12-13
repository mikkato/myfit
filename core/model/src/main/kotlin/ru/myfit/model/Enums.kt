package ru.myfit.model

/** Пол (ТЗ §4.8: profiles.sex CHECK ('m','f')). */
enum class Sex(val dbKey: String) {
    MALE("m"),
    FEMALE("f"),
    ;

    companion object {
        fun fromKey(key: String): Sex? = entries.firstOrNull { it.dbKey == key }
    }
}

/**
 * Приём пищи (ТЗ §4.5: food_entries.meal_type CHECK).
 * Угадывание по времени суток заморожено ТЗ §5.3: <11 завтрак, 11–16 обед,
 * 16–21 ужин, иначе перекус.
 */
enum class MealType(val dbKey: String, val labelRu: String) {
    BREAKFAST("breakfast", "Завтрак"),
    LUNCH("lunch", "Обед"),
    DINNER("dinner", "Ужин"),
    SNACK("snack", "Перекус"),
    ;

    companion object {
        fun fromKey(key: String): MealType? = entries.firstOrNull { it.dbKey == key }

        /** Замороженная эвристика часа приёма пищи (ТЗ §5.3). */
        fun guessByHour(hourOfDay: Int): MealType = when {
            hourOfDay < 11 -> BREAKFAST
            hourOfDay < 16 -> LUNCH
            hourOfDay < 21 -> DINNER
            else -> SNACK
        }
    }
}
