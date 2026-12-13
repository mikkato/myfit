package ru.myfit.health

/**
 * NEAT-оценки из шагов (ТЗ §4.6 distance_m/active_kcal: «своя оценка:
 * шаги × длина шага из профиля» и «своя MET-оценка»):
 *  - длина шага заморожена ТЗ §4.8: stride = рост_см × 0.415;
 *  - дистанция = шаги × stride;
 *  - active_kcal — MET-аппроксимация ходьбы: kcal = (MET − 1) × 3.5 × масса_кг / 200 × минуты
 *    (нетто-формула Compendium of Physical Activities; −1 вычитает сидячий фон,
 *    чтобы метрика была именно «активными» калориями).
 * Числовые MET-параметры в ТЗ не заморожены ([MED]) — зафиксированы константами здесь,
 * отклонение перечислено в отчёте кодера.
 */
object NeatEstimator {

    /** Замороженный ТЗ §4.8 коэффициент длины шага. */
    const val STRIDE_FACTOR = 0.415

    /** Скорость спокойной ходьбы, м/мин (≈4.8 км/ч) — перевод шагов в минуты. */
    const val WALK_SPEED_M_PER_MIN = 80.0

    /** MET ходьбы 4.8 км/ч (Compendium 2011:Walking, 3.0 mph ≈ 4.0). */
    const val WALK_MET = 4.0

    /** Формула нетто-ккал: (MET−1) × 3.5 мл O2/кг/мин × масса_кг / 200 × минуты
     *  (коэффициент 200 = 1000 мл/л ÷ 5 ккал на 1 л O2). */
    const val REST_O2_PER_KG_MIN = 3.5

    /** Длина шага, м (рост в см; stride = рост × 0.415 / 100). */
    fun strideMeters(heightCm: Double): Double {
        require(heightCm > 0) { "рост должен быть положительным: $heightCm" }
        return heightCm * STRIDE_FACTOR / 100.0
    }

    /** Дистанция, метры. */
    fun distanceMeters(steps: Int, heightCm: Double): Double {
        require(steps >= 0) { "шаги не могут быть отрицательными: $steps" }
        return steps * strideMeters(heightCm)
    }

    /** Активные ккал MET-аппроксимацией; вес в кг. 0 шагов → 0 ккал. */
    fun activeKcal(steps: Int, heightCm: Double, weightKg: Double): Double {
        require(weightKg in 20.0..400.0) { "вес вне диапазона схемы weight_log: $weightKg" }
        val meters = distanceMeters(steps, heightCm)
        if (meters <= 0.0) return 0.0
        val minutes = meters / WALK_SPEED_M_PER_MIN
        val netMet = WALK_MET - 1.0
        return netMet * REST_O2_PER_KG_MIN * weightKg / 200.0 * minutes
    }
}
