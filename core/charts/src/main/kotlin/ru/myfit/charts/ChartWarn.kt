package ru.myfit.charts

/**
 * Warn-правила (CHARTS-DESIGN §3/§0): дефолт владельца — RHR +6 уд/мин к
 * 30-дневной медиане три дня подряд, маркер на ТРЕТЬЕМ дне серии.
 * Правило lives здесь, арифметика окна — TrendMath (общая с тестами §9).
 */
object ChartWarn {

    /** Дефолты замороженного правила RHR (C-0, §0 «Дефолты владельца»). */
    const val RHR_MEDIAN_WINDOW_DAYS = 30
    const val RHR_DELTA_BPM = 6.0
    const val RHR_STREAK = 3

    /**
     * Дни-маркеры предупреждения RHR: медиана окна 30 дней по непустым,
     * warn — value >= median + 6.0 три дня подряд; маркер на третьем дне
     * серии. NULL-дни серию не продлевают и не прерывают (§9 ChartWarnTest).
     */
    fun rhrWarnDays(
        points: List<ChartPoint>,
        medianWindowDays: Int = RHR_MEDIAN_WINDOW_DAYS,
        deltaBpm: Double = RHR_DELTA_BPM,
        streak: Int = RHR_STREAK,
    ): List<String> =
        TrendMath.rhrWarnDays(points, medianWindowDays, deltaBpm, streak)

    /** Порог подписи «N дней без данных» (§3.4): доля дыр > 0.2 окна. */
    const val GAP_SHARE_THRESHOLD = 0.2

    /** True, если ряд требует подписи о дырах (TrendMath.gapShare > порога). */
    fun gapWarrantsCaption(points: List<ChartPoint>): Boolean =
        TrendMath.gapShare(points) > GAP_SHARE_THRESHOLD

    /** Русская подпись дыр: «N дней без данных» (склонение 1/2/5+). */
    fun gapCaption(points: List<ChartPoint>): String {
        val n = points.count { it.value == null }
        if (n == 0) return ""
        val word = when {
            n % 10 == 1 && n % 100 != 11 -> "день"
            n % 10 in 2..4 && n % 100 !in 12..14 -> "дня"
            else -> "дней"
        }
        return "$n $word без данных"
    }

    /** Минимум точек с значением для рисования графика (§3.5): < 3 — заглушка экрана. */
    const val MIN_POINTS_TO_DRAW = 3

    /** Ряд рисуем? (меньше [MIN_POINTS_TO_DRAW] значений — empty-ветка хозяина). */
    fun drawable(points: List<ChartPoint>): Boolean =
        points.count { it.value != null } >= MIN_POINTS_TO_DRAW
}
