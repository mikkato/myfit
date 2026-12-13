package ru.myfit.charts

/**
 * Математика рядов (CHARTS-DESIGN §3). Чистые функции, чистый Kotlin
 * (`java.time` допустим, как в `core/nutrition/WeightTrend.kt`); хост-тесты §9.
 */
object TrendMath {

    /**
     * Плотная нарезка окна [fromDay..toDay] по календарю: дни без значения ->
     * ChartPoint(day, null). Канонический ключ дня 'YYYY-MM-DD' (сутки 04:00,
     * DayKeys/DayBoundary — одна граница на приложение).
     */
    fun binByDay(fromDay: String, toDay: String, values: Map<String, Double>): List<ChartPoint> {
        val from = java.time.LocalDate.parse(fromDay)
        val to = java.time.LocalDate.parse(toDay)
        require(!to.isBefore(from)) { "toDay раньше fromDay: $fromDay..$toDay" }
        val out = ArrayList<ChartPoint>()
        var d = from
        while (!d.isAfter(to)) {
            val key = d.toString()
            out += ChartPoint(key, values[key])
            d = d.plusDays(1)
        }
        return out
    }

    /**
     * MA7: скользящее среднее по 7 дням, включая текущий. По null-дням —
     * пропуск (окно считается по непустым); если в окне < 3 непустых —
     * null (не выдумываем сглаживание). Выход — тот же набор дней.
     */
    fun ma7(points: List<ChartPoint>): List<ChartPoint> {
        return points.mapIndexed { i, p ->
            val window = points.subList(maxOf(0, i - 6), i + 1).mapNotNull { it.value }
            val avg = if (window.size < 3) null else window.sum() / window.size
            ChartPoint(p.day, avg)
        }
    }

    /** Единственная мода агрегации; сумма не нужна (средние по UX §3.1). */
    enum class AggMode { AVG }

    /**
     * Недельная агрегация для чипа 365: iso-недели с понедельника;
     * ключ недели — понедельник; дней без данных в среднее не входят;
     * неделя целиком без данных -> точка null.
     */
    fun weeklyAggregate(points: List<ChartPoint>, mode: AggMode = AggMode.AVG): List<ChartPoint> {
        if (points.isEmpty()) return emptyList()
        require(mode == AggMode.AVG) { "неизвестная мода агрегации: $mode" }
        // Группируем по понедельнику iso-недели; порядок — по первому появлению
        // (вход упорядочен по дням), ключ отсортирован корректно сам.
        val groups = LinkedHashMap<String, MutableList<Double?>>()
        for (p in points) {
            val monday = java.time.LocalDate.parse(p.day)
                .with(java.time.DayOfWeek.MONDAY)
                .toString()
            groups.getOrPut(monday) { ArrayList() } += p.value
        }
        return groups.toSortedMap().map { (monday, vals) ->
            val present = vals.filterNotNull()
            ChartPoint(monday, if (present.isEmpty()) null else present.sum() / present.size)
        }
    }

    /** Доля дыр (0..1) — порог подписи «N дней без данных» (§3.4). */
    fun gapShare(points: List<ChartPoint>): Double =
        if (points.isEmpty()) 0.0 else points.count { it.value == null }.toDouble() / points.size

    /**
     * Индексы (в ряду) дней-нарушений RHR: медиана окна 30 дней по непустым,
     * warn — value >= median + 6.0 три дня подряд; маркер ставится на
     * ТРЕТИЙ день серии (дефолт владельца принят).
     *
     * Окно медианы для дня i — последние [medianWindowDays] точек ряда,
     * включая i, только непустые. NULL-день не является ни нарушением, ни
     * продолжением серии, но и НЕ прерывает её (фиксируется тестом §9:
     * дыры серию не продлевают). Возвращает дни-маркеры — по одному на
     * завершение каждой серии из [streak] подряд идущих нарушений.
     */
    fun rhrWarnDays(
        points: List<ChartPoint>,
        medianWindowDays: Int = 30,
        deltaBpm: Double = 6.0,
        streak: Int = 3,
    ): List<String> {
        if (streak <= 0) return emptyList()
        val markers = ArrayList<String>()
        var run = 0
        for (i in points.indices) {
            val v = points[i].value
            if (v == null) continue // дыра: не продлевает, не прерывает
            val windowStart = maxOf(0, i - medianWindowDays + 1)
            val window = points.subList(windowStart, i + 1).mapNotNull { it.value }.sorted()
            if (window.isEmpty()) { run = 0; continue }
            val median = medianOfSorted(window)
            if (v >= median + deltaBpm) {
                run++
                if (run == streak) markers += points[i].day
            } else {
                run = 0
            }
        }
        return markers
    }

    /** Медиана отсортированного непустого списка (чётный — среднее двух центральных). */
    private fun medianOfSorted(sorted: List<Double>): Double {
        val n = sorted.size
        return if (n % 2 == 1) sorted[n / 2] else (sorted[n / 2 - 1] + sorted[n / 2]) / 2.0
    }
}
