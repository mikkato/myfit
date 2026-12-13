package ru.myfit.diary

import ru.myfit.model.FoodEntry

/**
 * Строка записи дневника в секции приёма пищи (ТЗ §15). M1 — только data-holder:
 * Compose-ряд с калориями и кнопкой soft-delete подключается, когда экран
 * начнёт показывать реальные записи (M1 далее).
 */
data class EntryRow(
    val entry: FoodEntry,
) {
    val kcalLabel: String get() = "${entry.kcal.toInt()} ккал"
    val gramsLabel: String get() = "${entry.grams.toInt()} г"
}
