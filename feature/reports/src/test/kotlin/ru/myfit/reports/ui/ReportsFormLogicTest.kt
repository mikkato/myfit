package ru.myfit.reports.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.myfit.reports.ReportRange
import ru.myfit.reports.ReportTypeId
import ru.myfit.reports.SectionProgress
import ru.myfit.reports.SectionStatus
import java.time.Instant
import java.time.ZoneOffset

/**
 * Хост-тесты Волны 2 (без Android): валидация периода/промпта, маппинг
 * SectionProgress→строки UI, Fmt→(расширение, MIME §3/§4.2), имена файлов
 * §3.1, маппинг Markdown-AST→чанки предпросмотра.
 */
class ReportsFormLogicTest {

    // ── валидация периода ─────────────────────────────────────────────────────

    @Test
    fun `valid period passes`() {
        assertNull(ReportsFormLogic.periodError("2026-12-01", "2026-12-07"))
        assertNull(ReportsFormLogic.periodError("2026-12-05", "2026-12-05"))
    }

    @Test
    fun `from after to is rejected in russian`() {
        val err = ReportsFormLogic.periodError("2026-12-07", "2026-12-01")
        assertEquals("Начало периода позже конца.", err)
    }

    @Test
    fun `non-iso date is rejected`() {
        assertNotNull(ReportsFormLogic.periodError("07.12.2026", "2026-12-08"))
        assertNotNull(ReportsFormLogic.periodError("", "2026-12-08"))
        assertNotNull(ReportsFormLogic.periodError("2026-12-8", "2026-12-08"))
    }

    @Test
    fun `nonexistent date is rejected`() {
        val err = ReportsFormLogic.periodError("2026-02-30", "2026-12-08")
        assertNotNull(err)
        assertTrue(err!!.contains("не существует"))
    }

    @Test
    fun `week and month presets anchor at today key`() {
        assertEquals(
            ReportRange("2026-12-01", "2026-12-07"),
            ReportsFormLogic.presetRange(PeriodPreset.WEEK, "2026-12-07"),
        )
        assertEquals(
            ReportRange("2026-11-08", "2026-12-07"),
            ReportsFormLogic.presetRange(PeriodPreset.MONTH, "2026-12-07"),
        )
    }

    // ── custom_range промпт (Q-3: минимум 5, лимит 300) ──────────────────────

    @Test
    fun `short custom prompt rejected`() {
        assertNotNull(ReportsFormLogic.customPromptError("  ужи "))
        assertNotNull(ReportsFormLogic.customPromptError("abcd"))
    }

    @Test
    fun `five char custom prompt passes`() {
        assertNull(ReportsFormLogic.customPromptError(" разбери ужины ".trim()))
        assertNull(ReportsFormLogic.customPromptError("abcde"))
    }

    @Test
    fun `prompt capped at catalog limit`() {
        val long = "а".repeat(350)
        assertEquals(300, ReportsFormLogic.capCustomPrompt(long).length)
    }

    // ── прогресс секций → строки UI ───────────────────────────────────────────

    @Test
    fun `progress events map to russian rows in order`() {
        val rows = ReportsFormLogic.sectionRows(
            listOf(
                SectionProgress.Started("nutrition", "Питание"),
                SectionProgress.Streaming("nutrition", "Режим "),
                SectionProgress.Finished("nutrition", "Питание", SectionStatus.PROSE),
                SectionProgress.Started("weight", "Вес"),
            ),
        )
        assertEquals(2, rows.size)
        assertEquals("Готово", rows[0].statusLine)
        assertEquals(false, rows[0].failed)
        assertEquals("Идёт генерация…", rows[1].statusLine)
        assertEquals(true, rows[1].running)
    }

    @Test
    fun `failed section maps to no-ai row`() {
        val rows = ReportsFormLogic.sectionRows(
            listOf(
                SectionProgress.Started("steps", "Активность"),
                SectionProgress.Finished("steps", "Активность", SectionStatus.DRY),
            ),
        )
        assertEquals(1, rows.size)
        assertEquals("Без ИИ-анализа", rows[0].statusLine)
        assertTrue(rows[0].failed)
    }

    @Test
    fun `dry-only section without Started still gets a row`() {
        // Сухой прогон (budgetGate=false / ИИ нет): Finished приходят без Started.
        val rows = ReportsFormLogic.sectionRows(
            listOf(SectionProgress.Finished("conclusion", "Вывод", SectionStatus.DRY)),
        )
        assertEquals(1, rows.size)
        assertEquals("Вывод", rows[0].title)
        assertTrue(rows[0].failed)
    }

    @Test
    fun `streaming keeps row running with char counter`() {
        val rows = ReportsFormLogic.sectionRows(
            listOf(
                SectionProgress.Started("nutrition", "Питание"),
                SectionProgress.Streaming("nutrition", "12345"),
            ),
        )
        assertEquals(1, rows.size)
        assertTrue(rows[0].running)
        assertTrue(rows[0].statusLine.contains("5 знаков"))
    }

    // ── формат экспорта → расширение/MIME (§3, §4.2 заморожено) ───────────────

    @Test
    fun `export formats carry frozen mime and extension`() {
        assertEquals("md", ReportExportFormat.MD.extension)
        assertEquals("text/markdown", ReportExportFormat.MD.mime)
        assertEquals("pdf", ReportExportFormat.PDF.extension)
        assertEquals("application/pdf", ReportExportFormat.PDF.mime)
        assertEquals("docx", ReportExportFormat.DOCX.extension)
        assertEquals(
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            ReportExportFormat.DOCX.mime,
        )
    }

    @Test
    fun `format labels are ascii short names`() {
        assertEquals("MD", ReportsFormLogic.formatLabel(ReportExportFormat.MD))
        assertEquals("PDF", ReportsFormLogic.formatLabel(ReportExportFormat.PDF))
        assertEquals("DOCX", ReportsFormLogic.formatLabel(ReportExportFormat.DOCX))
    }

    // ── имя файла (§3.1): myfit_<type>_<from>_<to>_<yyyyMMdd-HHmm>.<ext> ─────

    @Test
    fun `file name follows design contract, ascii only`() {
        // 2026-12-07T15:30 UTC.
        val ts = Instant.parse("2026-12-07T15:30:00Z").toEpochMilli()
        assertEquals(
            "myfit_weekly_progress_2026-12-01_2026-12-07_20261207-1530.md",
            ReportsFormLogic.fileName(
                ReportTypeId.WEEKLY_PROGRESS.id, "2026-12-01", "2026-12-07", ts,
                ReportExportFormat.MD, ZoneOffset.UTC,
            ),
        )
        assertEquals(
            "myfit_custom_range_2026-11-08_2026-12-07_20261207-1530.docx",
            ReportsFormLogic.fileName(
                ReportTypeId.CUSTOM_RANGE.id, "2026-11-08", "2026-12-07", ts,
                ReportExportFormat.DOCX, ZoneOffset.UTC,
            ),
        )
        val name = ReportsFormLogic.fileName(
            ReportTypeId.SLEEP_RECOVERY.id, "2026-12-01", "2026-12-07", ts,
            ReportExportFormat.PDF, ZoneOffset.UTC,
        )
        assertTrue(name.all { it.code < 128 })
    }

    // ── markdown-AST → чанки предпросмотра ────────────────────────────────────

    @Test
    fun `md fixture maps to heading-paragraph-list chunks`() {
        val md = """
            # Недельный обзор прогресса: 2026-12-01 — 2026-12-07

            - Период: 2026-12-01 — 2026-12-07
            - Источники данных: food_entries, weight_log

            ## Питание

            Дней с дневником: 7.

            Режим ровный.

            ## Вывод

            - первый вывод
            - второй вывод
        """.trimIndent()
        val chunks = ReportsFormLogic.toChunks(md)
        val h1 = chunks.filterIsInstance<ReportsFormLogic.ReportChunk.Heading>()
            .first { it.level == 1 }
        assertTrue(h1.text.startsWith("Недельный обзор прогресса"))
        assertEquals(
            listOf(1, 2, 2),
            chunks.filterIsInstance<ReportsFormLogic.ReportChunk.Heading>().map { it.level },
        )
        val lists = chunks.filterIsInstance<ReportsFormLogic.ReportChunk.ListItem>()
        assertEquals(4, lists.size)
        assertEquals("первый вывод", lists[2].text)
        assertTrue(
            chunks.filterIsInstance<ReportsFormLogic.ReportChunk.Paragraph>()
                .any { it.text == "Режим ровный." },
        )
    }

    @Test
    fun `empty md maps to no chunks`() {
        assertEquals(emptyList<Any>(), ReportsFormLogic.toChunks(""))
    }

    @Test
    fun `stripInline removes bold and word-boundary em markers`() {
        assertEquals("Вес", ReportsFormLogic.stripInline("**Вес**"))
        assertEquals("Раздел без ИИ-анализа", ReportsFormLogic.stripInline("_Раздел без ИИ-анализа_"))
    }

    @Test
    fun `stripInline keeps underscores inside identifiers`() {
        assertEquals(
            "food_entries, norms_daily, weight_log",
            ReportsFormLogic.stripInline("food_entries, norms_daily, weight_log"),
        )
    }
}
