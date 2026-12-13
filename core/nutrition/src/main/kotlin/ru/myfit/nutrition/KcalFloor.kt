package ru.myfit.nutrition

import ru.myfit.model.Sex

/**
 * Пол таргета калоража (РПП-гейт C-11, ТЗ §3.3/§5.5/§7.3): computed-норма не
 * ниже 1200 ккал (Ж) / 1500 ккал (М); ниже — только ручной override с явным
 * предупреждением; tool `myfit_meal_plan_create` при kcal_budget ниже пола
 * отказывает с русской строкой (текст — дословно из ТЗ §7.3).
 */
object KcalFloor {

    const val FEMALE_KCAL = 1200.0
    const val MALE_KCAL = 1500.0

    /** Русская строка отказа (ТЗ §7.3, C-11 — замороженный текст). */
    const val BELOW_FLOOR_MESSAGE_RU =
        "Это ниже безопасного минимума; скорректируйте цель или таргет"

    fun floorKcal(sex: Sex): Double = if (sex == Sex.FEMALE) FEMALE_KCAL else MALE_KCAL

    /** True, если [kcal] строго ниже пола для пола (на равном полу — не ниже). */
    fun isBelowFloor(kcal: Double, sex: Sex): Boolean = kcal < floorKcal(sex)

    /**
     * Результат гейта: [value] — целевое значение (ниже пола не возвращаем —
     * это делает вызывающий код осознанно через [warnRequired]);
     * [warnRequired] — «требуется предупреждение»: таргет ниже безопасного
     * минимума, применять можно только ручным override с красной плашкой (ТЗ §9.2).
     */
    data class FloorResult(val value: Double, val warnRequired: Boolean)

    /**
     * Гейт таргета: ниже пола → предупреждение (значение не молча поднимаем —
     * решение о ручном override принимает пользователь/UI; here we only flag).
     */
    fun floor(target: Double, sex: Sex): FloorResult =
        FloorResult(value = target, warnRequired = isBelowFloor(target, sex))
}
