package ru.myfit.reports.ui

/**
 * Адаптер markdown → блоки предпросмотра для просмотрщика отчётов (просьба
 * владельца 13.12.2026: корректный рендер выдачи ИИ — шрифты, списки, таблицы).
 *
 * Блочный AST ядра ([ru.myfit.reports.render.MarkdownDoc]) не знает inline-
 * форматирования и GFM-таблиц, а ИИ-проза их активно выдаёт (`**вес**`,
 * `_курсив_`, `` `код` ``, таблицы `| … |`). Поэтому просмотрщик разбирает md
 * сам, узким безопасным подмножеством: заголовки #..###, абзацы, маркеры
 * `-`/`*`/`—`, кавычки-цитаты `>`, GFM-таблицы (строка `|…|` + разделитель
 * `|---|`), inline `**жирный**` / `*курсив*` / `_курсив_` / `` `код` ``.
 * Чистый Kotlin без Android — хост-тесты.
 */
object MdPreviewAdapter {

    /** Inline-фрагмент: текст + флаги оформления. */
    data class StyledText(val text: String, val bold: Boolean = false, val italic: Boolean = false, val code: Boolean = false)

    sealed interface PreviewBlock {
        data class Heading(val level: Int, val spans: List<StyledText>) : PreviewBlock
        data class Paragraph(val spans: List<StyledText>) : PreviewBlock
        data class Bullet(val spans: List<StyledText>) : PreviewBlock
        data class Quote(val spans: List<StyledText>) : PreviewBlock
        /** GFM-таблица: cells[row][col] (строка разделителей удалена). */
        data class Table(val cells: List<List<List<StyledText>>>) : PreviewBlock
    }

    /** Разбор всего md в блоки. Пустые строки-разделители не создают блоков. */
    fun parseBlocks(md: String): List<PreviewBlock> {
        val blocks = mutableListOf<PreviewBlock>()
        val lines = md.replace("\r\n", "\n").split('\n')
        var i = 0
        while (i < lines.size) {
            val line = lines[i].trim()
            when {
                line.isEmpty() -> i++
                isTableHeader(lines, i) -> {
                    val rows = mutableListOf<List<List<StyledText>>>()
                    while (i < lines.size && looksLikeTableRow(lines[i].trim())) {
                        val cells = lines[i].trim().trim('|').split('|')
                        rows += cells.map { parseInline(it.trim()) }
                        i++
                    }
                    // строка 1 — шапка; строка 2 (|---|) удаляем
                    val cleaned = rows.filterIndexed { idx, r ->
                        !(idx == 1 && r.isNotEmpty() && r.all { cell ->
                            val plain = cell.joinToString("") { it.text }
                            plain.isNotEmpty() && plain.all { c -> c == '-' || c == ':' || c == ' ' }
                        })
                    }
                    blocks += PreviewBlock.Table(cleaned)
                }
                line.startsWith("#") -> {
                    val level = line.takeWhile { it == '#' }.length.coerceIn(1, 3)
                    blocks += PreviewBlock.Heading(level, parseInline(line.drop(level).trim()))
                    i++
                }
                line.startsWith(">") -> {
                    blocks += PreviewBlock.Quote(parseInline(line.drop(1).trim()))
                    i++
                }
                line.startsWith("- ") || line.startsWith("* ") || line.startsWith("— ") -> {
                    blocks += PreviewBlock.Bullet(parseInline(line.drop(2).trim()))
                    i++
                }
                else -> {
                    blocks += PreviewBlock.Paragraph(parseInline(line))
                    i++
                }
            }
        }
        return blocks
    }

    private fun isTableHeader(lines: List<String>, i: Int): Boolean =
        looksLikeTableRow(lines[i].trim()) && i + 1 < lines.size &&
            lines[i + 1].trim().let { l ->
                looksLikeTableRow(l) && l.trim('|').all { c -> c == '-' || c == ':' || c == '|' || c == ' ' } &&
                    l.contains('-')
            }

    private fun looksLikeTableRow(s: String): Boolean =
        s.startsWith("|") && s.endsWith("|") && s.length > 2

    /**
     * Inline-разбор: `**bold**`, `*em*`, `_em_` (только на границе слова —
     * identifiers `food_entries` не рвём), `` `code` ``. Незакрытые маркеры —
     * обычный текст.
     */
    fun parseInline(text: String): List<StyledText> {
        val out = mutableListOf<StyledText>()
        val buf = StringBuilder()
        var bold = false
        var italic = false
        var code = false
        var i = 0
        fun flush() {
            if (buf.isEmpty()) return
            out += StyledText(buf.toString(), bold, italic, code)
            buf.setLength(0)
        }
        fun isWordChar(c: Char): Boolean = c.isLetterOrDigit() || c == '_' ||
            (c in 'А'..'я') || c == 'Ё' || c == 'ё'
        while (i < text.length) {
            val c = text[i]
            when {
                text.startsWith("**", i) -> { flush(); bold = !bold; i += 2 }
                c == '`' -> { flush(); code = !code; i++ }
                c == '*' && !(i + 1 < text.length && text[i + 1] == '*') -> {
                    flush(); italic = !italic; i++
                }
                c == '_' && !isWordChar(text.getOrNull(i - 1) ?: ' ') &&
                    isWordChar(text.getOrNull(i + 1) ?: ' ') -> {
                    // курсив начинается только на границе слова
                    flush(); italic = !italic; i++
                }
                c == '_' && italic && !isWordChar(text.getOrNull(i + 1) ?: ' ') -> {
                    flush(); italic = false; i++
                }
                else -> { buf.append(c); i++ }
            }
        }
        flush()
        return if (out.isEmpty()) listOf(StyledText("")) else out
    }
}
