package ru.myfit.scanner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Порт MarkingCodeParserTest из MyAssist. Примеры структур — по официальным
 * схемам ЦРПТ (длинная 91/92, короткая 93); GS = \u001D.
 */
class MarkingCodeParserTest {

    private val gs = "\u001D"

    @Test
    fun `gtin checksum mod10`() {
        assertTrue(gtinChecksumOk("04607809591454")) // валидный GTIN из примера ЦРПТ
        assertTrue(gtinChecksumOk("4606779608209"))  // EAN-13
        assertFalse(gtinChecksumOk("4606779608200"))
        assertFalse(gtinChecksumOk("abc"))
    }

    @Test
    fun `long structure with crypto tail`() {
        // 01 GTIN | 21 серийный | GS | 91 ключ EE07 | GS | 92 хвост(44)
        val tail = "vdIdf340abcdefgHIJKLMNOPQRSTUVWXYZabcdefghij01" // 46 → обрежем ниже
        val tail44 = tail.take(44)
        assertEquals(44, tail44.length)
        val code = "0104607809591454" + "21m9tNPzJTWzuc9exC5/M+" + gs + "91EE07" + gs + "92" + tail44
        val r = parseMarkingCode(code)
        assertTrue(r is MarkingParseResult.Parsed)
        val c = (r as MarkingParseResult.Parsed).code
        assertEquals("04607809591454", c.gtin)
        assertEquals("m9tNPzJTWzuc9exC5/M+", c.serial)
        assertEquals("EE07", c.keyId)
        assertEquals(tail44, c.cryptoTailLong)
        assertNull(c.cryptoTailShort)
        assertEquals(MarkingCode.TailKind.LONG, c.tailKind)
        assertTrue(c.gtinChecksumOk)
        assertTrue(c.looksLikeMarkingCode)
        assertEquals("0104607809591454" + "21" + c.serial, c.codeId)
    }

    @Test
    fun `short structure milk`() {
        // 01 | 21 серийный(7) | GS | 93 (4)
        val code = "0104602124002104" + "215i.7D(U" + gs + "9333kC"
        val c = (parseMarkingCode(code) as MarkingParseResult.Parsed).code
        assertEquals("04602124002104", c.gtin)
        assertEquals("5i.7D(U", c.serial)
        assertEquals("33kC", c.cryptoTailShort)
        assertEquals(MarkingCode.TailKind.SHORT, c.tailKind)
        assertTrue(c.looksLikeMarkingCode)
    }

    @Test
    fun `mrc ai 8005 parsed`() {
        val tail = "A".repeat(44)
        val code = "0104607809591454" + "21SERIAL1" + gs + "8005000199" + gs + "91EE07" + gs + "92" + tail
        val c = (parseMarkingCode(code) as MarkingParseResult.Parsed).code
        assertEquals("000199", c.mrcKopecks)
        assertEquals("SERIAL1", c.serial)
        assertEquals(MarkingCode.TailKind.LONG, c.tailKind)
    }

    @Test
    fun `gtin without tail warns but parses`() {
        val code = "0104607809591454" + "21ABC" + gs
        val c = (parseMarkingCode(code) as MarkingParseResult.Parsed).code
        assertEquals(MarkingCode.TailKind.NONE, c.tailKind)
        assertFalse(c.looksLikeMarkingCode)
        assertTrue(c.warnings.any { it.contains("криптохвост") })
    }

    @Test
    fun `bad gtin checksum warned`() {
        val tail = "A".repeat(44)
        val code = "0104607809591450" + "21X" + gs + "92" + tail // КЦ неверная
        val c = (parseMarkingCode(code) as MarkingParseResult.Parsed).code
        assertFalse(c.gtinChecksumOk)
        assertTrue(c.warnings.any { it.contains("контрольная") })
    }

    @Test
    fun `plain ean13 recognized`() {
        val r = parseMarkingCode("4606779608209")
        assertTrue(r is MarkingParseResult.PlainGtin)
        val p = r as MarkingParseResult.PlainGtin
        assertEquals("04606779608209", p.gtin14)
        assertEquals("EAN-13/GTIN-13", p.kind)
        assertTrue(p.checksumOk)
    }

    @Test
    fun `ean8 and upca recognized`() {
        assertTrue(parseMarkingCode("96385074") is MarkingParseResult.PlainGtin)
        assertTrue(parseMarkingCode("012345678905") is MarkingParseResult.PlainGtin)
    }

    @Test
    fun `url is unknown`() {
        val r = parseMarkingCode("https://честныйзнак.рф/bla")
        assertTrue(r is MarkingParseResult.Unknown)
    }

    @Test
    fun `symbology prefix stripped`() {
        val r = parseMarkingCode("]d2" + "0104602124002104" + "215i.7D(U" + gs + "9333kC")
        assertTrue(r is MarkingParseResult.Parsed)
    }

    @Test
    fun `lost gs separator serial eats tail gracefully`() {
        // GS потерян (копипаст): 21 «съедает» хвост — криптохвоста нет, но не падает.
        val r = parseMarkingCode("0104602124002104" + "215i.7D(U9333kC")
        assertTrue(r is MarkingParseResult.Parsed)
        val c = (r as MarkingParseResult.Parsed).code
        assertEquals(MarkingCode.TailKind.NONE, c.tailKind)
        assertTrue(c.warnings.isNotEmpty())
    }

    @Test
    fun `short input not marking`() {
        assertTrue(parseMarkingCode("01") is MarkingParseResult.Unknown)
        assertTrue(parseMarkingCode("") is MarkingParseResult.Unknown)
    }
}
