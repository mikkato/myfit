package ru.myfit.charts

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Маппинг подписей легенды в ПИКСЕЛЬ-ИМЕНА глифов пика (правка 13.12).
 * Тест чистый JVM (доктрина «Pure JVM Kotlin»): сверяются СТРОКИ-имена
 * реестра MfGlyph, без Android-зависимостей.
 */
class ChartLegendIconsTest {

    @Test
    fun `шаги легенда maps to target battery linechart`() {
        assertEquals("target", ChartLegendIcons.glyphName("в цели"))
        assertEquals("battery", ChartLegendIcons.glyphName("недобор"))
        assertEquals("linechart", ChartLegendIcons.glyphName("MA7"))
    }

    @Test
    fun `питание maps to flame target and macros`() {
        assertEquals("flame", ChartLegendIcons.glyphName("ккал"))
        assertEquals("target", ChartLegendIcons.glyphName("норма"))
        assertEquals("steak", ChartLegendIcons.glyphName("белки"))
        assertEquals("avocado", ChartLegendIcons.glyphName("жиры"))
        assertEquals("bread", ChartLegendIcons.glyphName("углеводы"))
    }

    @Test
    fun `сон — глубокий+rem идёт раньше простого глубокого`() {
        assertEquals("moon", ChartLegendIcons.glyphName("глубокий + REM, %"))
        assertEquals("moon", ChartLegendIcons.glyphName("глубокий"))
        assertEquals("sparkles", ChartLegendIcons.glyphName("REM"))
        assertEquals("meditate", ChartLegendIcons.glyphName("лёгкий"))
        assertEquals("timer", ChartLegendIcons.glyphName("бодрство"))
        assertEquals("stopwatch", ChartLegendIcons.glyphName("длительность"))
    }

    @Test
    fun `здоровье maps to hearts`() {
        assertEquals("heart", ChartLegendIcons.glyphName("пульс покоя"))
        assertEquals("heartEcg", ChartLegendIcons.glyphName("HRV"))
        assertEquals("heartEcg", ChartLegendIcons.glyphName("пульс"))
    }

    @Test
    fun `неизвестная подпись падает на fallback linechart`() {
        assertEquals(ChartLegendIcons.FALLBACK, ChartLegendIcons.glyphName("что-то новое"))
    }
}
