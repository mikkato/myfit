package ru.myfit.reports

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * NumberGuard (A-2, §2.4): чужое число заменяется, свои — нет; форматы
 * «1 234,5»/«1234.5» нормализуются; даты периода не ложные срабатывания.
 */
class NumberGuardTest {

    @Test
    fun `foreign number replaced a2`() {
        val brief = "Средние калории: 2 067 ккал за день."
        val prose = "В среднем получалось 2 500 ккал — выше нормы."
        val cleaned = NumberGuard.sanitize(prose, brief)
        assertTrue("число не заменено: $cleaned", cleaned.contains(NumberGuard.REPLACEMENT))
        assertFalse(cleaned.contains("2 500"))
    }

    @Test
    fun `own numbers kept across formats`() {
        val brief = "EMA 1 234,5; вес 79,3; шаги 8 000; сумма 1234.5"
        val prose = "EMA держится на 1234.5, вес 79,3 кг, шаги 8 000, итог 1 234,5."
        assertTrue(NumberGuard.verify(prose, brief))
    }

    @Test
    fun `tolerance 05 accepted, larger drift rejected`() {
        val brief = "Средние 2 067,00 ккал."
        assertTrue(NumberGuard.verify("Примерно 2 067,03 ккал.", brief))
        assertFalse(NumberGuard.verify("Примерно 2 067,20 ккал.", brief))
    }

    @Test
    fun `period dates allowed`() {
        // Даты периода лежат в brief (шапка/данные) — не должны резаться.
        val brief = "Период: 2026-12-07 — 2026-12-13. Дата сборки: 13.12.2026 18:30."
        val prose = "За неделю с 07.12.2026 по 13.12.2026 в 18:30."
        assertTrue(NumberGuard.verify(prose, brief))
    }

    @Test
    fun `prose without numbers untouched`() {
        val cleaned = NumberGuard.sanitize("Хорошая неделя, продолжай в том же духе.", "что угодно 12")
        assertEquals("Хорошая неделя, продолжай в том же духе.", cleaned)
    }

    @Test
    fun `normalize formats`() {
        assertEquals(1234.5, NumberGuard.normalize("1 234,5")!!, 1e-9)
        assertEquals(1234.5, NumberGuard.normalize("1234.5")!!, 1e-9)
        assertEquals(2500.0, NumberGuard.normalize("2 500")!!, 1e-9)
        assertEquals(-1.2, NumberGuard.normalize("-1,2")!!, 1e-9)
        assertEquals(null, NumberGuard.normalize(","))
    }

    @Test
    fun `numbersIn extracts grouped and plain`() {
        val numbers = NumberGuard.numbersIn("8 000 шаг., 79,3 кг и 1234.5 ккал за 7 дней")
        assertEquals(setOf(8000.0, 79.3, 1234.5, 7.0), numbers)
    }

    @Test
    fun `empty brief rejects every number`() {
        val cleaned = NumberGuard.sanitize("Съел 500 ккал.", "")
        assertTrue(cleaned.contains(NumberGuard.REPLACEMENT))
    }
}
