package ru.myfit.diary

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Хост-тест чистой diff-функции метки аналога (ТЗ §6.3 VK-2):
 * «больше белка» — белок строго больше и ккал не больше; «меньше ккал» —
 * ккал строго меньше и белок не меньше; нехватка чисел — Neutral.
 */
class AnalogsDeltaTest {

    @Test
    fun `больше белка при тех же ккал`() {
        assertEquals(
            AnalogDelta.BetterProtein,
            analogDelta(currentKcal = 117.0, currentProtein = 15.0, candidateKcal = 117.0, candidateProtein = 17.3),
        )
    }

    @Test
    fun `больше белка и меньше ккал тоже больше белка`() {
        assertEquals(
            AnalogDelta.BetterProtein,
            analogDelta(117.0, 15.0, 100.0, 20.0),
        )
    }

    @Test
    fun `меньше ккал при том же белке`() {
        assertEquals(
            AnalogDelta.FewerKcal,
            analogDelta(117.0, 15.0, 90.0, 15.0),
        )
    }

    @Test
    fun `меньше ккал но и меньше белка — neutral`() {
        assertEquals(AnalogDelta.Neutral, analogDelta(117.0, 15.0, 90.0, 12.0))
    }

    @Test
    fun `больше белка но и больше ккал — neutral`() {
        assertEquals(AnalogDelta.Neutral, analogDelta(117.0, 15.0, 260.0, 23.0))
    }

    @Test
    fun `одинаковые числа — neutral`() {
        assertEquals(AnalogDelta.Neutral, analogDelta(117.0, 15.0, 117.0, 15.0))
    }

    @Test
    fun `любые отсутствующие числа — neutral без выдумки`() {
        assertEquals(AnalogDelta.Neutral, analogDelta(null, 15.0, 100.0, 20.0))
        assertEquals(AnalogDelta.Neutral, analogDelta(117.0, null, 100.0, 20.0))
        assertEquals(AnalogDelta.Neutral, analogDelta(117.0, 15.0, null, 20.0))
        assertEquals(AnalogDelta.Neutral, analogDelta(117.0, 15.0, 100.0, null))
    }

    @Test
    fun `метки только русские`() {
        assertEquals("больше белка", AnalogDelta.BetterProtein.labelRu())
        assertEquals("меньше ккал", AnalogDelta.FewerKcal.labelRu())
        assertEquals("", AnalogDelta.Neutral.labelRu())
    }
}
