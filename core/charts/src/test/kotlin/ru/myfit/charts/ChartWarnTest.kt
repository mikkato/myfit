package ru.myfit.charts

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Хост-тесты warn-правил (§9 ChartWarnTest): rhrWarnDays — медиана30 + 6,
 * серия из 3 подряд -> маркер на ТРЕТЬЕМ дне; 2 подряд -> нет; ложных при
 * ровной медиане нет; NULL-дни серию не продлевают и не прерывают.
 */
class ChartWarnTest {

    private fun series(values: List<Double?>): List<ChartPoint> =
        values.mapIndexed { i, v -> ChartPoint("d%03d".format(i), v) }

    @Test fun no_false_alarm_on_flat_series() {
        // ровная медиана без выброса: +5 < +6
        val pts = series(List(40) { 60.0 } + listOf(65.0, 65.0, 65.0))
        assertEquals(emptyList<String>(), ChartWarn.rhrWarnDays(pts))
    }

    @Test fun streak_of_three_marks_third_day() {
        val pts = series(List(35) { 60.0 } + listOf(67.0, 67.0, 67.0))
        val markers = ChartWarn.rhrWarnDays(pts)
        assertEquals(listOf("d037"), markers) // индекс 35+2 = третий день серии
    }

    @Test fun streak_of_two_no_marker() {
        val pts = series(List(35) { 60.0 } + listOf(67.0, 67.0))
        assertEquals(emptyList<String>(), ChartWarn.rhrWarnDays(pts))
    }

    @Test fun null_days_do_not_extend_streak() {
        // 67, null, 67, 67: дыра НЕ продлевает — счётчик не растёт на null;
        // после дыры серия продолжается с накопленного? Фиксация контракта:
        // дыра не продлевает серию (не увеличивает run), но и не обнуляет:
        // d035(67)->run1, d036(null)->run тот же 1, d037(67)->run2, d038(67)->run3 -> маркер d038.
        val pts = series(List(35) { 60.0 } + listOf(67.0, null, 67.0, 67.0))
        assertEquals(listOf("d038"), ChartWarn.rhrWarnDays(pts))
    }

    @Test fun null_days_do_not_break_streak() {
        // дыра в середине серии не обнуляет счётчик (см. фиксацию выше),
        // и одновременно НЕ добавляет фантомных нарушений за null-день.
        val pts = series(List(35) { 60.0 } + listOf(67.0, 67.0, null, 67.0))
        assertEquals(listOf("d038"), ChartWarn.rhrWarnDays(pts))
    }

    @Test fun median_window_is_last_30_points() {
        // первые 20 завышенных (55) вне 30-окна последних дней: медиана
        // окна для дней 20.. — по 60-м => маркеры идут как обычно
        val pts = series(List(20) { 55.0 } + List(20) { 60.0 } + listOf(66.5, 66.5, 66.5))
        assertEquals(listOf("d042"), ChartWarn.rhrWarnDays(pts))
    }

    @Test fun custom_params_respected() {
        val pts = series(List(10) { 50.0 } + listOf(54.0, 54.0))
        assertEquals(emptyList<String>(), ChartWarn.rhrWarnDays(pts)) // default delta 6
        assertEquals(listOf("d011"), ChartWarn.rhrWarnDays(pts, medianWindowDays = 10, deltaBpm = 3.0, streak = 2))
    }

    @Test fun gap_caption_russian_plural() {
        assertEquals("1 день без данных", ChartWarn.gapCaption(series(listOf(1.0, null))))
        assertEquals("2 дня без данных", ChartWarn.gapCaption(series(listOf(null, null, 1.0))))
        assertEquals("5 дней без данных", ChartWarn.gapCaption(series(List(5) { null } + listOf(1.0))))
        assertEquals("", ChartWarn.gapCaption(series(listOf(1.0, 2.0))))
    }

    @Test fun drawable_requires_three_values() {
        assertEquals(false, ChartWarn.drawable(series(listOf(1.0, 2.0))))
        assertEquals(true, ChartWarn.drawable(series(listOf(1.0, 2.0, 3.0))))
        assertEquals(false, ChartWarn.drawable(series(listOf(1.0, null, 2.0, null))))
    }
}
