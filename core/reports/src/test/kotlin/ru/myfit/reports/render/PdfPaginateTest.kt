package ru.myfit.reports.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Пагинация PDF на фейко-измерителе (§3.4, хост): перенос страниц, заголовки
 * не осиротевают в конце страницы (пара «заголовок + блок» держится вместе).
 */
class PdfPaginateTest {

    /** Измеритель: фиксированная высота каждого блока, pt. */
    private fun fixedMeasurer(height: Float) = PdfReportRenderer.BlockMeasurer { _, _ -> height }

    private fun blocks(count: Int) = (1..count).map { DocBlock.Paragraph("абзац $it") }

    @Test
    fun `fits one page when short`() {
        val pages = PdfReportRenderer.paginate(blocks(3), fixedMeasurer(10f), pageHeightPt = 100f)
        assertEquals(1, pages.size)
        assertEquals(3, pages.first().lines.size)
    }

    @Test
    fun `splits pages on overflow`() {
        // 100 pt на страницу, блок 30 + зазор 8: помещаются ровно 2 блока
        // (30+8+30=68; третий дал бы 106) → 3 страницы для 5 блоков.
        val pages = PdfReportRenderer.paginate(blocks(5), fixedMeasurer(30f), pageHeightPt = 100f)
        assertEquals(3, pages.size)
        assertEquals(2, pages.first().lines.size)
        assertEquals(2, pages[1].lines.size)
        assertEquals(1, pages[2].lines.size)
    }

    @Test
    fun `heading never last line of page`() {
        // Страница 100: абзац 40 (used=40), заголовок 10 + следующий 40 не влезают
        // (40+14+10+8+40 > 100) → пара уходит на вторую страницу.
        val blocks = listOf(
            DocBlock.Paragraph("первый"),
            DocBlock.Heading(2, "заголовок внизу"),
            DocBlock.Paragraph("после заголовка"),
        )
        val pages = PdfReportRenderer.paginate(blocks, fixedMeasurer(40f), pageHeightPt = 100f)
        assertTrue(pages.size >= 2)
        pages.forEach { page ->
            val last = page.lines.last()
            assertTrue(
                "заголовок осиротел в конце страницы: ${page.lines.map { it.text }}",
                !(last.bold && last.text == "заголовок внизу"),
            )
        }
        // На второй странице заголовок идёт не последним.
        val second = pages[1]
        assertEquals("заголовок внизу", second.lines.first().text)
        assertEquals(2, second.lines.size)
    }

    @Test
    fun `oversized pair still atomic on fresh page`() {
        // Заголовок+блок влезают только вдвоём ценой переполнения — пара всё
        // равно едет вместе (иначе заголовок один на странице).
        val blocks = listOf(
            DocBlock.Paragraph("заполнитель"),
            DocBlock.Heading(1, "большой заголовок"),
            DocBlock.Paragraph("огромный блок"),
        )
        val measurer = PdfReportRenderer.BlockMeasurer { block, _ ->
            if (block is DocBlock.Paragraph && block.text == "огромный блок") 90f else 10f
        }
        val pages = PdfReportRenderer.paginate(blocks, measurer, pageHeightPt = 100f)
        val headingPage = pages.first { page -> page.lines.any { it.text == "большой заголовок" } }
        // Заголовок и огромный блок едут одной страницей: заголовок не один.
        assertEquals(2, headingPage.lines.size)
        assertEquals("большой заголовок", headingPage.lines.first().text)
        assertEquals("огромный блок", headingPage.lines.last().text)
    }

    @Test
    fun `empty doc single empty page`() {
        val pages = PdfReportRenderer.paginate(emptyList(), fixedMeasurer(10f))
        assertEquals(1, pages.size)
        assertTrue(pages.first().lines.isEmpty())
    }

    @Test
    fun `line carries size and marker for list items`() {
        val doc = MarkdownDoc.parse("### Заголовок три\n\n- пункт")
        val pages = PdfReportRenderer.paginate(doc.blocks, fixedMeasurer(10f))
        val lines = pages.first().lines
        assertEquals(13f, lines[0].sizePt)   // H3 = 13 pt (§3.2)
        assertEquals(18f, PdfReportRenderer.sizePt(DocBlock.Heading(1, "х")))
        assertEquals(15f, PdfReportRenderer.sizePt(DocBlock.Heading(2, "х")))
        assertEquals(11f, PdfReportRenderer.sizePt(DocBlock.Paragraph("х")))
        assertEquals("— пункт", lines[1].text) // маркер LI «— »
        assertTrue(lines[0].bold)
        assertTrue(!lines[1].bold)
    }
}
