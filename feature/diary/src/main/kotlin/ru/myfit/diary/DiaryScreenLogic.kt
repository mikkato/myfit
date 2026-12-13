package ru.myfit.diary

/**
 * Чистые помощники шапки-дашборда Дневника (AMENDMENTS-V1.3 A-2/A-3/A-5),
 * host-тест [DiaryScreenLogicTest] — по образцу DiaryDayKey (:app): AppContainer
 * не поднимается, только строки/арифметика.
 */
object DiaryScreenLogic {

    /**
     * Замороженная цель шагов (CHARTS-DESIGN C-9, §5). Первоисточник —
     * `ChartGoals.STEP_GOAL` (:core:charts), который недоступен этому модулю;
     * копия осознанна (прецедент двойников ReportCatalog/ChartGoals).
     * Вызывающий (:app) может передать явное значение параметром `stepGoal`.
     */
    const val STEP_GOAL = 8000

    /**
     * Приветствие по wall-clock часу (A-2): 04:00–10:59 «Доброе утро»,
     * 11:00–16:59 «Добрый день», 17:00–21:59 «Добрый вечер»,
     * 22:00–03:59 «Доброй ночи». Час — НАСТОЯЩИЙ (wall-clock), а не ключ дня
     * DayBoundary 04:00: в 01:30 — «Доброй ночи», хотя данные принадлежат
     * вчерашнему дню (осознанное разделение двух часов, research §7).
     */
    fun greetingForHour(hour: Int): String {
        val h = ((hour % 24) + 24) % 24
        return when (h) {
            in 4..10 -> "Доброе утро"
            in 11..16 -> "Добрый день"
            in 17..21 -> "Добрый вечер"
            else -> "Доброй ночи" // 22..23 и 0..3
        }
    }

    /**
     * Приветствие с именем (правка владельца 13.12): «Добрый вечер, Михаил».
     * Пустое/отсутствующее имя — голое приветствие, как раньше.
     */
    fun greetingForHour(hour: Int, name: String?): String {
        val base = greetingForHour(hour)
        val trimmed = name?.trim()?.takeIf { it.isNotEmpty() } ?: return base
        return "$base, $trimmed"
    }

    /**
     * Подпись источника шагов для чипа «нагрузка» (ТЗ §9.1; роли палитры
     * UI-DOC §2.6): hc/sensor/zip/manual; неизвестный — как есть (прецедент
     * sourceLabel в WeightScreen).
     */
    fun sourceLabelRu(source: String): String = when (source) {
        "hc" -> "Health Connect"
        "sensor" -> "шагомер"
        "zip" -> "архив"
        "manual" -> "вручную"
        else -> source
    }
}
