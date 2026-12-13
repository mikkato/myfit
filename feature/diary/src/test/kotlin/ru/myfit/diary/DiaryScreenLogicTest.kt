package ru.myfit.diary

import org.junit.Assert.assertEquals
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
}
