package ru.myfit.reports.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Хост-тесты md-адаптера предпросмотра: inline-шрифты, списки, таблицы. */
class MdPreviewAdapterTest {

    @Test
    fun `bold and code inline spans`() {
        val spans = MdPreviewAdapter.parseInline("Вес **82,0 кг** и `ema7`")
        assertEquals(
            listOf(
                MdPreviewAdapter.StyledText("Вес "),
                MdPreviewAdapter.StyledText("82,0 кг", bold = true),
                MdPreviewAdapter.StyledText(" и "),
                MdPreviewAdapter.StyledText("ema7", code = true),
            ),
            spans,
        )
    }

    @Test
    fun `underscore italic only at word boundary keeps identifiers`() {
        assertEquals(
            listOf(MdPreviewAdapter.StyledText("food_entries, norms_daily")),
            MdPreviewAdapter.parseInline("food_entries, norms_daily"),
        )
        val em = MdPreviewAdapter.parseInline("_Раздел без ИИ-анализа_")
        assertEquals(1, em.size)
        assertTrue(em.single().italic)
        assertEquals("Раздел без ИИ-анализа", em.single().text)
    }

    @Test
    fun `headings bullets quotes map to blocks`() {
        val blocks = MdPreviewAdapter.parseBlocks(
            """
            ## Итог недели
            - **Дней** с дневником: 3
            * ещё пункт
            > цитата вывода
            """.trimIndent(),
        )
        assertEquals(4, blocks.size)
        assertTrue(blocks[0] is MdPreviewAdapter.PreviewBlock.Heading)
        assertEquals(2, (blocks[0] as MdPreviewAdapter.PreviewBlock.Heading).level)
        assertTrue(blocks[1] is MdPreviewAdapter.PreviewBlock.Bullet)
        assertTrue((blocks[1] as MdPreviewAdapter.PreviewBlock.Bullet).spans.any { it.bold })
        assertTrue(blocks[2] is MdPreviewAdapter.PreviewBlock.Bullet)
        assertTrue(blocks[3] is MdPreviewAdapter.PreviewBlock.Quote)
    }

    @Test
    fun `gfm table parses with header separator removed`() {
        val blocks = MdPreviewAdapter.parseBlocks(
            """
            | День | Ккал |
            |------|-----:|
            | 12.12 | **1800** |
            | 13.12 | 2100 |
            """.trimIndent(),
        )
        assertEquals(1, blocks.size)
        val table = blocks.single() as MdPreviewAdapter.PreviewBlock.Table
        assertEquals(3, table.cells.size) // шапка + 2 строки, разделитель удалён
        assertEquals("Ккал", table.cells[0][1].single().text)
        assertTrue(table.cells[1][1].single().bold)
    }

    @Test
    fun `text before and after table keeps order`() {
        val blocks = MdPreviewAdapter.parseBlocks(
            """
            Абзац про анализ.

            | Метрика | Значение |
            |---|---|
            | Вес | 82 кг |

            Вывод готов.
            """.trimIndent(),
        )
        // пустые строки-разделители блоков не создают: абзац + таблица + абзац
        assertEquals(3, blocks.size)
        assertTrue(blocks[0] is MdPreviewAdapter.PreviewBlock.Paragraph)
        assertTrue(blocks[1] is MdPreviewAdapter.PreviewBlock.Table)
        assertEquals(2, (blocks[1] as MdPreviewAdapter.PreviewBlock.Table).cells.size)
        assertTrue(blocks[2] is MdPreviewAdapter.PreviewBlock.Paragraph)
    }

    @Test
    fun `unclosed markers render as plain text`() {
        val spans = MdPreviewAdapter.parseInline("итог **вес")
        assertEquals("итог вес", spans.joinToString("") { it.text })
    }
}
