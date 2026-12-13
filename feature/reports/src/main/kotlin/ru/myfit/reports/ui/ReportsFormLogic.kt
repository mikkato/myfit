package ru.myfit.reports.ui

import ru.myfit.reports.ReportCatalog
import ru.myfit.reports.ReportRange
import ru.myfit.reports.SectionProgress
import ru.myfit.reports.SectionStatus
import ru.myfit.reports.render.DocBlock
import ru.myfit.reports.render.MarkdownDoc
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Чистая логика формы «Отчётов» (Волна 2): валидация периода/промпта, маппинг
 * событий прогресса секций в строки UI, маппинг формата экспорта в расширение и
 * MIME (§3/§4.2 REPORTS-DESIGN), генерация имён файлов (§3.1), маппинг
 * Markdown-AST в чанки предпросмотра. Никакого Android/Compose — хост-тесты.
 */
object ReportsFormLogic {

    /** Формат ГГГГ-ММ-ДД (тот же строгий ISO-паттерн, что дата рождения в анкете). */
    private val ISO_DATE = Regex("""^\d{4}-\d{2}-\d{2}$""")

    /** Русская ошибка валидации ISO-даты формы (null — дата корректна). */
    fun dateError(raw: String, fieldName: String): String? {
        val s = raw.trim()
        if (s.isEmpty()) return "Укажите $fieldName в формате ГГГГ-ММ-ДД."
        if (!ISO_DATE.matches(s)) return "$fieldName: дата в формате ГГГГ-ММ-ДД."
        // LocalDate.parse ловит несуществующие даты («2026-02-30») — русская строка.
        return runCatching { LocalDate.parse(s) }
            .exceptionOrNull()
            ?.let { "$fieldName: такой даты не существует." }
    }

    /** Русская строка ошибки периода (null — период корректен). */
    fun periodError(fromRaw: String, toRaw: String): String? {
        val from = fromRaw.trim()
        val to = toRaw.trim()
        dateError(from, "начало периода")?.let { return it }
        dateError(to, "конец периода")?.let { return it }
        if (from > to) return "Начало периода позже конца."
        return null
    }

    /** Период пресета «Неделя»/«Месяц» от сегодня-ключа (сутки 04:00, §2.2).
     *  Для CUSTOM возвращает узкий диапазон-заготовку — форма перезапишет его
     *  введёнными датами (валидация [periodError]). */
    fun presetRange(preset: PeriodPreset, todayKey: String): ReportRange = when (preset) {
        PeriodPreset.WEEK -> ReportRange.week(todayKey)
        PeriodPreset.MONTH -> ReportRange.month(todayKey)
        PeriodPreset.CUSTOM -> ReportRange(todayKey, todayKey)
    }

    /** Русская ошибка пользовательского промпта custom_range (Q-3: минимум 5). */
    fun customPromptError(prompt: String): String? {
        val trimmed = prompt.trim()
        return when {
            trimmed.length < ReportCatalog.MIN_CUSTOM_PROMPT_CHARS ->
                "Опишите, что анализировать, — минимум " +
                    "${ReportCatalog.MIN_CUSTOM_PROMPT_CHARS} символов."
            else -> null
        }
    }

    /** Обрезка промпта по лимиту каталога с сохранением возможности дособрать. */
    fun capCustomPrompt(prompt: String): String =
        prompt.trim().take(ReportCatalog.MAX_CUSTOM_PROMPT_CHARS)

    // ── прогресс секций ───────────────────────────────────────────────────────

    /** Строка-ряд стримера секций (ReportProgressView). */
    data class SectionRowUi(
        val sectionId: String,
        val title: String,
        /** Русская строка статуса: «Идёт генерация…» / «Готово» / «Без ИИ-анализа». */
        val statusLine: String,
        /** Секция отдалась dry (плашка «без ИИ-анализа», §2/§7.1). */
        val failed: Boolean,
        val running: Boolean,
    )

    const val RUNNING_LABEL = "Идёт генерация…"
    const val DONE_LABEL = "Готово"
    const val NO_AI_LABEL = "Без ИИ-анализа"

    /** Редукция потока [SectionProgress] в ряды UI (Started→Streaming→Finished;
     *  сухие секции приходят сразу Finished без Started — ряд создаётся тогда). */
    fun sectionRows(events: List<SectionProgress>): List<SectionRowUi> {
        val order = LinkedHashMap<String, SectionRowUi>()
        for (e in events) {
            when (e) {
                is SectionProgress.Started ->
                    order[e.sectionId] = SectionRowUi(
                        sectionId = e.sectionId, title = e.title,
                        statusLine = RUNNING_LABEL, failed = false, running = true,
                    )
                is SectionProgress.Streaming -> order[e.sectionId]?.let { row ->
                    order[e.sectionId] = row.copy(
                        statusLine = "$RUNNING_LABEL ${e.text.length} знаков",
                    )
                }
                is SectionProgress.Finished -> order[e.sectionId] = SectionRowUi(
                    sectionId = e.sectionId,
                    title = e.title,
                    statusLine = if (e.status == SectionStatus.PROSE) DONE_LABEL else NO_AI_LABEL,
                    failed = e.status != SectionStatus.PROSE,
                    running = false,
                )
            }
        }
        return order.values.toList()
    }

    // ── экспорт: формат → расширение/MIME (§3, §4.2) ─────────────────────────

    /** Русская метка формата для кнопок предпросмотра. */
    fun formatLabel(format: ReportExportFormat): String = when (format) {
        ReportExportFormat.MD -> "MD"
        ReportExportFormat.PDF -> "PDF"
        ReportExportFormat.DOCX -> "DOCX"
    }

    /**
     * Имя файла экспорта (§3.1, заморожено): `myfit_<type>_<from>_<to>_<yyyyMMdd-HHmm>.<ext>`.
     * Имя полностью ASCII: тип — стабильный id каталога (§1), транслитерация
     * не нужна (решение Волны 2: кириллицы в именах файлов нет).
     */
    fun fileName(
        typeId: String,
        fromDay: String,
        toDay: String,
        createdAtMs: Long,
        format: ReportExportFormat,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String {
        val stamp = LocalDateTime.ofInstant(Instant.ofEpochMilli(createdAtMs), zone)
            .format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmm"))
        return "myfit_${typeId}_${fromDay}_${toDay}_$stamp.${format.extension}"
    }

    // ── предпросмотр: Markdown-AST → чанки Compose ────────────────────────────

    /** Чанк предпросмотра — примитивный маппинг AST [MarkdownDoc] (публичный). */
    sealed interface ReportChunk {
        /** level 1..3 — заголовок (MfText titleLarge/titleMedium/bodyLarge). */
        data class Heading(val level: Int, val text: String) : ReportChunk
        data class Paragraph(val text: String) : ReportChunk
        data class ListItem(val text: String) : ReportChunk
    }

    /** Разбор md отчёта в чанки (AST ядра публичный — свой парсер не нужен). */
    fun toChunks(md: String): List<ReportChunk> =
        MarkdownDoc.parse(md).blocks.map { block ->
            when (block) {
                is DocBlock.Heading -> ReportChunk.Heading(block.level, stripInline(block.text))
                is DocBlock.Paragraph -> ReportChunk.Paragraph(stripInline(block.text))
                is DocBlock.ListItem -> ReportChunk.ListItem(stripInline(block.text))
            }
        }

    /**
     * Чистка inline-Markdown для превью: AST ядра — блочный, `**bold**`/`_em_`
     * доходят сырыми маркерами (найдено EMU-приёмкой). Курсив/жирный в превью
     * не рендерим — только снимаем маркеры, текст остаётся.
     */
    fun stripInline(text: String): String {
        var s = text.replace("**", "")
        // Курсив _..._ — только когда подчёркивания на границе слова: иначе
        // чиним превью, но ломаем identifiers вроде food_entries (источники в отчёте).
        s = WORD_EM.replace(s, "$1")
        return s
    }
}

/** `_текст_` на границе слова/строки (кириллица+латиница+цифра считаются словом). */
private val WORD_EM = Regex("(?<![\\wА-Яа-яЁё])_([^_\\n]+)_(?![\\wА-Яа-яЁё])")

/** Пресеты периода формы (кроме «Произвольный» — там два поля даты). */
enum class PeriodPreset { WEEK, MONTH, CUSTOM }

/** Формат вывода (§3/§4.2): расширение + MIME заморожены контрактом. */
enum class ReportExportFormat(val extension: String, val mime: String) {
    MD("md", "text/markdown"),
    PDF("pdf", "application/pdf"),
    DOCX(
        "docx",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    ),
}
