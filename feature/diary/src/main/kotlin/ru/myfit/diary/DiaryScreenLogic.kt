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

    // ── Форматтеры дашборда (правка владельца 13.12) ─────────────────────────
    // Все числа — русская типографика: неразрывный пробел (\u00A0) тысяч и
    // между числом и единицей, запятая десятичная (ТЗ §1.9; Locale ru).

    /** Неразрывный пробел-разделитель (U+00A0) — единый для всех форматтеров. */
    const val NBSP = "\u00A0"

    /**
     * Целое с неразрывными разделителями тысяч: 11482 → «11\u00A0482»,
     * 999 → «999» (без разделителя), знак сохраняется.
     */
    fun formatIntRu(n: Int): String {
        val neg = n < 0
        val digits = kotlin.math.abs(n.toLong()).toString()
        val grouped = buildString {
            digits.forEachIndexed { i, c ->
                if (i > 0 && (digits.length - i) % 3 == 0) append(NBSP)
                append(c)
            }
        }
        return if (neg) "-$grouped" else grouped
    }

    /**
     * Метры в километры: 8400 → «8,4\u00A0км»; целый километр — без дроби
     * (1000 → «1\u00A0км»); null — «—» (честная дыра, research §3 «дыра C-4»).
     */
    fun formatKmRu(meters: Int?): String {
        meters ?: return "—"
        val tenthKm = ((meters + 50) / 100) // округление до 0,1 км
        val whole = tenthKm / 10
        val frac = tenthKm % 10
        return if (frac == 0) "$whole${NBSP}км" else "$whole,$frac${NBSP}км"
    }

    /**
     * Миллилитры: ≥1000 — литры с одной десятой («1,5\u00A0л», 2000 → «2\u00A0л»),
     * иначе миллилитры («750\u00A0мл»).
     */
    fun formatMlRu(ml: Int): String {
        if (ml < 1000) return "$ml${NBSP}мл"
        val tenthL = ((ml + 50) / 100)
        val whole = tenthL / 10
        val frac = tenthL % 10
        return if (frac == 0) "$whole${NBSP}л" else "$whole,$frac${NBSP}л"
    }

    /** Дневная цель воды (правка владельца 13.12): 2 л константой; water_cups
     *  анкеты — НЕ суточная цель, игнорируется осознанно. */
    const val WATER_TARGET_ML = 2000

    /**
     * День недели по ISO-дате 'yyyy-MM-dd': 2026-12-07 → «Пн» … Вс.
     * Разбор через java.time (host-JVM); битая дата — «—» (не падаем на UI).
     */
    fun formatWeekdayRu(day: String): String {
        val dow = runCatching { java.time.LocalDate.parse(day).dayOfWeek.value }.getOrNull()
        return when (dow) {
            1 -> "Пн"; 2 -> "Вт"; 3 -> "Ср"; 4 -> "Чт"
            5 -> "Пт"; 6 -> "Сб"; 7 -> "Вс"
            else -> "—"
        }
    }

    /** Ккал приёма пищи в сетке 2x2: 420.0 → «420\u00A0ккал»; null — «—». */
    fun mealKcalLabel(kcal: Double?): String =
        kcal?.let { "${it.toInt()}${NBSP}ккал" } ?: "—"
}
