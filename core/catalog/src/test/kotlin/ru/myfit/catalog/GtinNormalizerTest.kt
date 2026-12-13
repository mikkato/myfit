package ru.myfit.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Табличные host-тесты нормализации GTIN (ТЗ §5.2/§11.2): кейсы правил OFF
 * (EAN-8/13, UPC-A, паддинг, префикс 200, КЦ-fallback) + ЧЗ-строки DataMatrix
 * (AI 01 + GS), перенесённые из донорских примеров MarkingCodeParserTest.
 */
class GtinNormalizerTest {

    private val gs = "\u001D"

    @Test
    fun `ean13 kept as is`() {
        val n = GtinNormalizer.normalize("4606779608209")!!
        assertEquals("4606779608209", n.code)
        assertTrue(n.checksumOk)
        assertFalse(n.wasChz)
    }

    @Test
    fun `ean8 kept short not padded to 13`() {
        // «96385074» — валидный EAN-8 из донорского теста.
        val n = GtinNormalizer.normalize("96385074")!!
        assertEquals("96385074", n.code)
        assertTrue(n.checksumOk)
    }

    @Test
    fun `upca gains leading zero`() {
        // «012345678905» — валидный UPC-A (донорский кейс).
        val n = GtinNormalizer.normalize("123456789051") // UPC-A без ведущего 0
        // КЦ у выдуманного кода не обязана сходиться — нормализация не блокирует.
        assertEquals("0123456789051", n!!.code)
        assertFalse(n.checksumOk)
        val withZero = GtinNormalizer.normalize("012345678905")!!
        assertEquals("0012345678905", withZero.code)
    }

    @Test
    fun `short codes pad to 8`() {
        // ≤7 значащих цифр после снятия ведущих нулей → паддинг до 8.
        val n = GtinNormalizer.normalize("123456")!!
        assertEquals("00123456", n.code)
    }

    @Test
    fun `nine to twelve digits pad to 13`() {
        // 9 цифр ядром → паддинг до 13.
        val n = GtinNormalizer.normalize("000123456789")!! // ядро 123456789 (9 цифр)
        assertEquals("0000123456789", n.code)
        assertEquals(13, n.code.length)
    }

    @Test
    fun `checksum mismatch is warning not block`() {
        val n = GtinNormalizer.normalize("4606779608200")!! // КЦ неверная
        assertEquals("4606779608200", n.code)
        assertFalse(n.checksumOk)
    }

    @Test
    fun `prefix 200 rejected`() {
        // Префикс 200 (внутренние коды без баркода) отсекается и в итоговом
        // коде, и в ядре после снятия ведущих нулей (паддинг не прячет фильтр).
        assertNull(GtinNormalizer.normalize("2001234567890"))
        assertNull(GtinNormalizer.normalize("2001234567"))
        assertNull(GtinNormalizer.normalize("2000001234567"))
    }

    @Test
    fun `garbage rejected`() {
        assertNull(GtinNormalizer.normalize(""))
        assertNull(GtinNormalizer.normalize("   "))
        assertNull(GtinNormalizer.normalize("https://example.com/x"))
        assertNull(GtinNormalizer.normalize("00000000"))
        assertNull(GtinNormalizer.normalize("1234567890123456")) // 16 цифр не GTIN
    }

    @Test
    fun `chz datamatrix long structure yields ean13`() {
        // Строка DataMatrix ЧЗ (донорский пример): AI01 GTIN-14 «04607809591454»
        // → снять ведущий 0 → EAN-13 «4607809591454»; криптохвост не просочился.
        val tail = "vdIdf340abcdefgHIJKLMNOPQRSTUVWXYZabcdefghij".take(44)
        val raw = "0104607809591454" + "21m9tNPzJTWzuc9exC5/M+" + gs + "91EE07" + gs + "92" + tail
        val n = GtinNormalizer.normalize(raw)!!
        assertEquals("4607809591454", n.code)
        assertTrue(n.checksumOk)
        assertTrue(n.wasChz)
        assertFalse(n.code.contains("92")) // хвост не в коде
    }

    @Test
    fun `chz short structure milk yields ean13`() {
        val raw = "0104602124002104" + "215i.7D(U" + gs + "9333kC"
        val n = GtinNormalizer.normalize(raw)!!
        assertEquals("4602124002104", n.code)
        assertTrue(n.wasChz)
    }

    @Test
    fun `chz bad checksum warned not blocked`() {
        val tail = "A".repeat(44)
        val raw = "0104607809591450" + "21X" + gs + "92" + tail
        val n = GtinNormalizer.normalize(raw)!!
        assertEquals("4607809591450", n.code)
        assertFalse(n.checksumOk)
        assertTrue(n.wasChz)
    }

    @Test
    fun `symbology prefix tolerated`() {
        val n = GtinNormalizer.normalize("]d2" + "0104602124002104" + "215i.7D(U" + gs + "9333kC")!!
        assertEquals("4602124002104", n.code)
    }
}
