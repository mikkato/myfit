package ru.myfit.settings

import ru.myfit.nutrition.BmiClass
import ru.myfit.nutrition.ProteinShoppingList

/**
 * Чистые подписи хвоста «Веса» M5-4 (секция визуальной оценки + карточка
 * добора белка) — вынесены из Composable-файлов, чтобы жилить в host-тестах
 * без Compose (паттерн TrendSpecs/ProfileFormLogic).
 */
object BodyAssessLogic {

    /** 'under'→'ниже нормы' и т.д. — нейтральный словарь ТЗ §5.5 (без «жир/лишний»). */
    fun bmiClassLabelRu(bmiClass: BmiClass): String = when (bmiClass) {
        BmiClass.UNDER -> "ниже нормы"
        BmiClass.NORMAL -> "норма"
        BmiClass.OVER -> "выше нормы"
        BmiClass.OBESE -> "значительно выше нормы"
    }

    /** '24,3' — одно десятичное с запятой (манера TrendSpecs.fmt1). */
    fun fmt1(v: Double): String {
        val tenths = kotlin.math.abs(v * 10).let { kotlin.math.floor(it + 0.5).toLong() }
        val sign = if (v < 0) "-" else ""
        return "$sign${tenths / 10},${tenths % 10}"
    }
}

/** Чистые подписи карточки «Список добора белка» (ТЗ §6.3 VK-3). */
object ProteinCardLogic {

    /**
     * «добрать по X г в день»: недельный дефицит, поделённый на
     * [ProteinShoppingList.WEEK_DAYS] дней, округление вверх до 5 г
     * (обещаем кратно пяти, а не «137,3 г»).
     */
    fun perDayGramsRu(deficitG: Double): String {
        val perDay = kotlin.math.ceil(deficitG / ProteinShoppingList.WEEK_DAYS / 5.0)
            .toInt() * 5
        return "$perDay г"
    }
}
