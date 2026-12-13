package ru.myfit.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Хост-тесты логики ленты «Логи»: разбор, фильтр уровней/поиска, счётчики. */
class LogFeedTest {

    private val sample = buildString {
        appendLine("2026-12-13 19:30:01.234 D/SKAN: камера открыта")
        appendLine("2026-12-13 19:30:02.001 E/СЕТЬ: запрос не выполнен")
        appendLine("java.lang.IllegalStateException: нет связи")
        appendLine("\tat ru.myfit.Net.post(Net.kt:10)")
        appendLine("2026-12-13 19:30:03.500 I/СИНК: синхронизация завершена")
        appendLine("2026-12-13 19:30:04.010 V/БД: запрос выборки")
        append("2026-12-13 19:30:05.000 W/КАСКАД: устаревшая цена")
    }

    @Test
    fun `разбор — записи с продолжениями стектрейса`() {
        val entries = LogFeed.parse(sample)
        assertEquals(5, entries.size)
        assertEquals('D', entries[0].level)
        assertEquals('E', entries[1].level)
        assertEquals(3, entries[1].lines.size)
        assertTrue(entries[1].text().contains("IllegalStateException"))
        assertEquals('W', entries[4].level)
    }

    @Test
    fun `разбор пустого текста`() {
        assertTrue(LogFeed.parse("").isEmpty())
        assertTrue(LogFeed.parse("  \n ").isEmpty())
    }

    @Test
    fun `фильтр по уровню`() {
        val entries = LogFeed.parse(sample)
        val errors = LogFeed.filter(entries, setOf('E'), "")
        assertEquals(1, errors.size)
        assertTrue(errors[0].text().contains("запрос не выполнен"))
        val warnError = LogFeed.filter(entries, setOf('W', 'E'), "")
        assertEquals(2, warnError.size)
        // Пустые уровни — всё.
        assertEquals(5, LogFeed.filter(entries, emptySet(), "").size)
    }

    @Test
    fun `поиск подстрокой без регистра`() {
        val entries = LogFeed.parse(sample)
        val found = LogFeed.filter(entries, emptySet(), "СИНХРОНИЗАЦИЯ")
        assertEquals(1, found.size)
        assertEquals('I', found[0].level)
        // Поиск по строке стектрейса находит всю запись целиком.
        val stack = LogFeed.filter(entries, emptySet(), "Net.kt")
        assertEquals(1, stack.size)
        assertEquals('E', stack[0].level)
    }

    @Test
    fun `фильтр уровня и поиск комбинируются`() {
        val entries = LogFeed.parse(sample)
        assertTrue(LogFeed.filter(entries, setOf('D'), "СИНХРОНИЗАЦИЯ").isEmpty())
        assertEquals(1, LogFeed.filter(entries, setOf('I'), "синхронизация").size)
    }

    @Test
    fun `рендер ленты сохраняет стектрейсы`() {
        val entries = LogFeed.parse(sample)
        val text = LogFeed.render(LogFeed.filter(entries, setOf('E'), ""))
        val lines = text.lines()
        assertEquals(3, lines.size)
        assertTrue(lines[0].endsWith("E/СЕТЬ: запрос не выполнен"))
    }

    @Test
    fun `формат размера ru`() {
        assertEquals("0 байт", LogFeed.formatRuBytes(0L))
        assertEquals("812 байт", LogFeed.formatRuBytes(812L))
        assertEquals("340 КБ", LogFeed.formatRuBytes(340_000L))
        assertEquals("1,2 МБ", LogFeed.formatRuBytes(1_200_000L))
    }

    @Test
    fun `склонение счётчика строк ru`() {
        assertEquals("1 строка", LogFeed.formatRuLines(1))
        assertEquals("2 строки", LogFeed.formatRuLines(2))
        assertEquals("5 строк", LogFeed.formatRuLines(5))
        assertEquals("11 строк", LogFeed.formatRuLines(11))
        assertEquals("14 строк", LogFeed.formatRuLines(14))
        assertEquals("21 строка", LogFeed.formatRuLines(21))
        assertEquals("105 строк", LogFeed.formatRuLines(105))
    }
}
