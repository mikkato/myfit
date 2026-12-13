package ru.myfit.reports

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ReportComposer golden-md (шапка тип/период/дата/источники + секции + dry)
 * и замена прозы при rewriteSection.
 */
class ReportComposerTest {

    private val brief = DataBrief(
        meta = BriefMeta(
            type = ReportTypeId.WEEKLY_PROGRESS,
            fromDay = "2026-12-07",
            toDay = "2026-12-13",
            createdAtMs = 0L,
            sources = listOf("food_entries", "weight_log"),
        ),
        sections = listOf(
            BriefSection("week_summary", "Итог недели", "- Дней с дневником питания: 3"),
            BriefSection("nutrition", "Питание", "- Средние калории: 2 067 ккал", prose = true),
            BriefSection("sleep", "Сон за период", "Данных о сне за период нет.", noData = true),
        ),
    )

    @Test
    fun `owner name prints line when set and hides when null`() {
        val withName = brief.copy(meta = brief.meta.copy(ownerName = "Михаил"))
        assertTrue(ReportComposer.compose(withName, emptyMap(), dry = false)
            .contains("- Владелец: Михаил"))
        assertFalse(ReportComposer.compose(brief, emptyMap(), dry = false)
            .contains("- Владелец:"))
    }

    @Test
    fun `compose golden header and sections`() {
        val md = ReportComposer.compose(brief, mapOf("nutrition" to "Ровный режим питания."), dry = false)
        val lines = md.lines()
        assertEquals("# Недельный обзор прогресса: 2026-12-07 — 2026-12-13", lines[0])
        assertTrue(md.contains("- Период: 2026-12-07 — 2026-12-13"))
        assertTrue(md.contains("- Дата сборки: "))
        assertTrue(md.contains("- Источники данных: food_entries, weight_log"))
        assertFalse("dry-строка не должна появляться", md.contains(ReportComposer.DRY_HEADER_LINE))
        assertTrue(md.contains("## Итог недели"))
        assertTrue(md.contains("## Питание"))
        assertTrue(md.contains("Ровный режим питания."))
        // noData-секция печатается как есть, без плашки (прозы не просили).
        assertTrue(md.contains("Данных о сне за период нет."))
        val sleepIndex = md.indexOf("## Сон за период")
        assertFalse(md.substring(sleepIndex).contains(ReportComposer.NO_AI_MARK))
    }

    @Test
    fun `prose section without prose gets no-ai mark`() {
        val md = ReportComposer.compose(brief, proseById = emptyMap(), dry = false)
        assertTrue(md.contains(ReportComposer.NO_AI_MARK))
    }

    @Test
    fun `dry compose marks header and keeps all data`() {
        val md = ReportComposer.composeDry(brief)
        assertTrue(md.contains("- ${ReportComposer.DRY_HEADER_LINE}"))
        assertTrue(md.contains("- Средние калории: 2 067 ккал"))
        assertTrue(md.contains(ReportComposer.NO_AI_MARK))
    }

    @Test
    fun `replaceSectionProse swaps only target section`() {
        val md = ReportComposer.compose(brief, mapOf("nutrition" to "Старый анализ."), dry = false)
        val rewritten = ReportComposer.replaceSectionProse(md, "Питание", "Новый анализ.")
        assertTrue(rewritten.contains("Новый анализ."))
        assertFalse(rewritten.contains("Старый анализ."))
        // Соседние секции не тронуты.
        assertTrue(rewritten.contains("## Итог недели"))
        assertTrue(rewritten.contains("- Дней с дневником питания: 3"))
        assertTrue(rewritten.contains("## Сон за период"))
        // DataLines секции сохранены.
        assertTrue(rewritten.contains("- Средние калории: 2 067 ккал"))
    }

    @Test
    fun `replaceSectionProse unknown title returns md unchanged`() {
        val md = ReportComposer.composeDry(brief)
        assertEquals(md, ReportComposer.replaceSectionProse(md, "Нет такой секции", "текст"))
    }

    @Test
    fun `fmt golden formats`() {
        assertEquals("1 234,5", Fmt.num(1234.5, 1))
        assertEquals("8 000", Fmt.int(8000))
        assertEquals("79,3 кг", Fmt.kg(79.3125))
        assertEquals("2 067 ккал", Fmt.kcal(2066.6666))
        assertEquals("7 532 шаг.", Fmt.steps(7532))
        assertEquals("4,1 км", Fmt.kmFromMeters(4123.0))
        assertEquals("25 %", Fmt.percent(30.0, 120.0))
        assertEquals("-1,2", Fmt.num(-1.2, 1))
    }

    @Test
    fun `range presets and custom prompt cap`() {
        val range = ReportRange.week("2026-12-13")
        assertEquals("2026-12-07", range.fromDay)
        assertEquals("2026-12-13", range.toDay)
        assertEquals("2026-11-14", ReportRange.month("2026-12-13").fromDay)
        val spec = ReportSpec(
            ReportTypeId.CUSTOM_RANGE, range,
            customPrompt = "А" + "x".repeat(400),
        )
        assertEquals(ReportCatalog.MAX_CUSTOM_PROMPT_CHARS, spec.customPromptCapped!!.length)
    }
}
