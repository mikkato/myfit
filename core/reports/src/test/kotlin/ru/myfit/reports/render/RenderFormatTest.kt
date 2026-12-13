package ru.myfit.reports.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

/**
 * MarkdownDoc.parse golden: H1–H3, абзацы, списки, inline-маркеры (§3.2, A-3).
 */
class MarkdownDocTest {

    @Test
    fun `parse headings paragraphs and lists`() {
        val md = """
            # Заголовок первый
            
            Абзац один с **жирным** и *курсивом*.
            Продолжение того же абзаца.
            
            ## Второй уровень
            
            - пункт один
            - пункт **два**
            
            ### Третий
            
            1) нумерованный пункт
        """.trimIndent()
        val doc = MarkdownDoc.parse(md)
        assertEquals(
            listOf(
                DocBlock.Heading(1, "Заголовок первый"),
                DocBlock.Paragraph("Абзац один с **жирным** и *курсивом*. Продолжение того же абзаца."),
                DocBlock.Heading(2, "Второй уровень"),
                DocBlock.ListItem("пункт один"),
                DocBlock.ListItem("пункт **два**"),
                DocBlock.Heading(3, "Третий"),
                DocBlock.ListItem("1) нумерованный пункт"),
            ),
            doc.blocks,
        )
    }

    @Test
    fun `inline spans bold italic plain`() {
        val spans = MarkdownDoc.inline("обычный **жирный** и *курсив*")
        assertEquals(
            listOf(
                InlineSpan.Plain("обычный "),
                InlineSpan.Bold("жирный"),
                InlineSpan.Plain(" и "),
                InlineSpan.Italic("курсив"),
            ),
            spans,
        )
    }

    @Test
    fun `plainText strips markers`() {
        assertEquals("жирный и курсив", MarkdownDoc.plainText("**жирный** и *курсив*"))
    }

    @Test
    fun `crlf tolerated and empty doc empty`() {
        assertEquals(1, MarkdownDoc.parse("# Раз\r\n").blocks.size)
        assertTrue(MarkdownDoc.parse("").blocks.isEmpty())
    }
}

/**
 * DocxWriter (§3.3, A-3): ровно 5 записей, фиксированный порядок, XML читается,
 * кириллица UTF-8, стили Heading1–3, экранирование.
 */
class DocxWriterTest {

    private val doc = MarkdownDoc.parse(
        """
        # Недельный обзор
        
        ## Питание
        
        - Средние калории: 2 067 ккал
        - Белок <важен> & "жир" тоже
        
        ## Вывод
        
        Режим **ровный**, продолжай в том же духе.
        """.trimIndent(),
    )

    private fun entries(bytes: ByteArray): List<Pair<String, String>> {
        val result = mutableListOf<Pair<String, String>>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val text = zip.readBytes().toString(Charsets.UTF_8)
                result += entry.name to text
                zip.closeEntry()
            }
        }
        return result
    }

    @Test
    fun `package has exactly five entries in fixed order`() {
        val names = entries(DocxWriter.write(doc)).map { it.first }
        assertEquals(
            listOf(
                "[Content_Types].xml",
                "_rels/.rels",
                "word/_rels/document.xml.rels",
                "word/styles.xml",
                "word/document.xml",
            ),
            names,
        )
    }

    @Test
    fun `content types and rels declare main part and styles`() {
        val parts = entries(DocxWriter.write(doc)).toMap()
        assertTrue(parts.getValue("[Content_Types].xml").contains("wordprocessingml.document.main+xml"))
        assertTrue(parts.getValue("[Content_Types].xml").contains("/word/styles.xml"))
        assertTrue(parts.getValue("_rels/.rels").contains("officeDocument"))
        assertTrue(parts.getValue("_rels/.rels").contains("word/document.xml"))
        assertTrue(parts.getValue("word/_rels/document.xml.rels").contains("rIdStyles"))
    }

    @Test
    fun `document has headings with styles and cyrillic survives utf8`() {
        val documentXml = entries(DocxWriter.write(doc)).toMap().getValue("word/document.xml")
        assertTrue(documentXml.startsWith("<?xml version=\"1.0\" encoding=\"UTF-8\""))
        assertTrue(documentXml.contains("<w:pStyle w:val=\"Heading1\"/>"))
        assertTrue(documentXml.contains("<w:pStyle w:val=\"Heading2\"/>"))
        assertTrue(documentXml.contains("Недельный обзор"))
        assertTrue(documentXml.contains("Средние калории: 2 067 ккал"))
        // LI — абзац с текстовым маркером «— » (numbering.xml не заводим).
        assertTrue(documentXml.contains("— Средние калории"))
        // Спецсимволы экранированы.
        assertTrue(documentXml.contains("&lt;важен&gt;"))
        assertTrue(documentXml.contains("&amp;"))
        // Жирный — отдельный run с <w:b/>.
        assertTrue(documentXml.contains("<w:rPr><w:b/></w:rPr>"))
    }

    @Test
    fun `styles define docDefaults and heading sizes`() {
        val styles = entries(DocxWriter.write(doc)).toMap().getValue("word/styles.xml")
        assertTrue(styles.contains("Calibri"))
        assertTrue(styles.contains("w:styleId=\"Normal\""))
        assertTrue(styles.contains("w:styleId=\"Heading1\""))
        assertTrue(styles.contains("w:val=\"28\""))
        assertTrue(styles.contains("w:val=\"25\""))
        assertTrue(styles.contains("w:val=\"23\""))
    }

    @Test
    fun `escape covers xml specials`() {
        assertEquals("&lt;a&gt; &amp; &quot;b&quot; &apos;c&apos;", DocxWriter.escape("<a> & \"b\" 'c'"))
        assertFalse(DocxWriter.escape("кириллица").contains("&"))
    }
}
