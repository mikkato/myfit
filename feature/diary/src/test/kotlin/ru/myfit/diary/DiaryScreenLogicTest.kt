package ru.myfit.diary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Host-тест чистой логики шапки-дашборда (AMENDMENTS-V1.3 A-2/A-3):
 * границы приветствия по wall-clock часу и подписи источника шагов.
 */
class DiaryScreenLogicTest {

    @Test
    fun `границы «Доброе утро» — 4 и 10 включительно`() {
        assertEquals("Доброе утро", DiaryScreenLogic.greetingForHour(4))
        assertEquals("Доброе утро", DiaryScreenLogic.greetingForHour(10))
    }

    @Test
    fun `границы «Добрый день» — 11 и 16 включительно`() {
        assertEquals("Добрый день", DiaryScreenLogic.greetingForHour(11))
        assertEquals("Добрый день", DiaryScreenLogic.greetingForHour(16))
    }

    @Test
    fun `границы «Добрый вечер» — 17 и 21 включительно`() {
        assertEquals("Добрый вечер", DiaryScreenLogic.greetingForHour(17))
        assertEquals("Добрый вечер", DiaryScreenLogic.greetingForHour(21))
    }

    @Test
    fun `границы «Доброй ночи» — 22, 23, 0 и 3, а 4 утра — уже утро`() {
        assertEquals("Доброй ночи", DiaryScreenLogic.greetingForHour(22))
        assertEquals("Доброй ночи", DiaryScreenLogic.greetingForHour(23))
        assertEquals("Доброй ночи", DiaryScreenLogic.greetingForHour(0))
        assertEquals("Доброй ночи", DiaryScreenLogic.greetingForHour(3))
        assertEquals("Доброе утро", DiaryScreenLogic.greetingForHour(4))
    }

    @Test
    fun `полное покрытие суток — 24 часа без пропусков`() {
        val expected = List(24) { h ->
            when (h) {
                in 4..10 -> "Доброе утро"
                in 11..16 -> "Добрый день"
                in 17..21 -> "Добрый вечер"
                else -> "Доброй ночи"
            }
        }
        assertEquals(expected, (0..23).map { DiaryScreenLogic.greetingForHour(it) })
    }

    @Test
    fun `исходный источник шагов — русские подписи, неизвестный как есть`() {
        assertEquals("Health Connect", DiaryScreenLogic.sourceLabelRu("hc"))
        assertEquals("шагомер", DiaryScreenLogic.sourceLabelRu("sensor"))
        assertEquals("архив", DiaryScreenLogic.sourceLabelRu("zip"))
        assertEquals("вручную", DiaryScreenLogic.sourceLabelRu("manual"))
        assertEquals("что-то", DiaryScreenLogic.sourceLabelRu("что-то"))
    }

    @Test
    fun `цель шагов заморожена 8000 (CHARTS-DESIGN C-9)`() {
        assertEquals(8000, DiaryScreenLogic.STEP_GOAL)
    }

    @Test
    fun `приветствие с именем — через запятую, пустое имя — голое`() {
        assertEquals("Добрый вечер, Михаил", DiaryScreenLogic.greetingForHour(19, "Михаил"))
        assertEquals("Добрый день", DiaryScreenLogic.greetingForHour(12, null))
        assertEquals("Добрый день", DiaryScreenLogic.greetingForHour(12, "   "))
        assertEquals("Доброе утро, А", DiaryScreenLogic.greetingForHour(7, " А "))
    }

    // ── Форматтеры дашборда (правка владельца 13.12) ─────────────────────────

    private val nbsp = "\u00A0"

    @Test
    fun `formatIntRu — неразрывный разделитель тысяч, 999 без разделителя`() {
        assertEquals("999", DiaryScreenLogic.formatIntRu(999))
        assertEquals("1${nbsp}000", DiaryScreenLogic.formatIntRu(1000))
        assertEquals("11${nbsp}482", DiaryScreenLogic.formatIntRu(11482))
        assertEquals("1${nbsp}000${nbsp}000", DiaryScreenLogic.formatIntRu(1000000))
        assertEquals("0", DiaryScreenLogic.formatIntRu(0))
        assertEquals("-1${nbsp}234", DiaryScreenLogic.formatIntRu(-1234))
        // разделитель именно неразрывный U+00A0, не обычный пробел
        assertTrue(DiaryScreenLogic.formatIntRu(1000).contains('\u00A0'))
        assertTrue(!DiaryScreenLogic.formatIntRu(1000).contains(' '))
    }

    @Test
    fun `formatKmRu — null прочерк, 8400 это 8,4 км, целый км без дроби`() {
        assertEquals("—", DiaryScreenLogic.formatKmRu(null))
        assertEquals("8,4${nbsp}км", DiaryScreenLogic.formatKmRu(8400))
        assertEquals("1${nbsp}км", DiaryScreenLogic.formatKmRu(1000))
        assertEquals("0${nbsp}км", DiaryScreenLogic.formatKmRu(0))
        assertEquals("0,5${nbsp}км", DiaryScreenLogic.formatKmRu(500))
        assertEquals("12,3${nbsp}км", DiaryScreenLogic.formatKmRu(12345))
    }

    @Test
    fun `formatMlRu — 250 мл, 1500 это 1,5 л, 2000 это 2 л без дроби`() {
        assertEquals("250${nbsp}мл", DiaryScreenLogic.formatMlRu(250))
        assertEquals("0${nbsp}мл", DiaryScreenLogic.formatMlRu(0))
        assertEquals("999${nbsp}мл", DiaryScreenLogic.formatMlRu(999))
        assertEquals("1,5${nbsp}л", DiaryScreenLogic.formatMlRu(1500))
        assertEquals("2${nbsp}л", DiaryScreenLogic.formatMlRu(2000))
        assertEquals("1${nbsp}л", DiaryScreenLogic.formatMlRu(1000))
    }

    @Test
    fun `цель воды заморожена 2000 мл`() {
        assertEquals(2000, DiaryScreenLogic.WATER_TARGET_ML)
    }

    @Test
    fun `formatWeekdayRu — 2026-12-07 это Пн, полный круг Пн-Вс`() {
        assertEquals("Пн", DiaryScreenLogic.formatWeekdayRu("2026-12-07"))
        assertEquals("Вт", DiaryScreenLogic.formatWeekdayRu("2026-12-08"))
        assertEquals("Ср", DiaryScreenLogic.formatWeekdayRu("2026-12-09"))
        assertEquals("Чт", DiaryScreenLogic.formatWeekdayRu("2026-12-10"))
        assertEquals("Пт", DiaryScreenLogic.formatWeekdayRu("2026-12-11"))
        assertEquals("Сб", DiaryScreenLogic.formatWeekdayRu("2026-12-12"))
        assertEquals("Вс", DiaryScreenLogic.formatWeekdayRu("2026-12-13"))
        assertEquals("—", DiaryScreenLogic.formatWeekdayRu("не дата"))
    }

    @Test
    fun `mealKcalLabel — число с ккал, null прочерк`() {
        assertEquals("420${nbsp}ккал", DiaryScreenLogic.mealKcalLabel(420.0))
        assertEquals("420${nbsp}ккал", DiaryScreenLogic.mealKcalLabel(420.9)) // дробная часть отброшена
        assertEquals("—", DiaryScreenLogic.mealKcalLabel(null))
    }
}
