package ru.myfit.reports.render

/**
 * Чистый JVM-парсер подмножества Markdown отчётов (§3.2): H1–H3, абзацы,
 * маркированные списки, жирный/курсив inline (`**...**`, `*...*`). Таблиц,
 * цитат и картинок в отчётах нет — ReportComposer их не печатает, конвертеры
 * их не поддерживают. Вход контролируется полностью (живой md генерирует сам
 * ReportComposer), поэтому парсер строгий, но без падений: незнакомое — абзац.
 */
sealed interface DocBlock {
    /** [marker] — исходный маркер списка ('-'/'•'), для LI-оформления. */
    data class Heading(val level: Int, val text: String) : DocBlock
    data class Paragraph(val text: String) : DocBlock
    data class ListItem(val text: String) : DocBlock
}

/** Inline-сегмент строки: обычный текст / жирный / курсив (для рендеров). */
sealed interface InlineSpan {
    data class Plain(val text: String) : InlineSpan
    data class Bold(val text: String) : InlineSpan
    data class Italic(val text: String) : InlineSpan
}

/** AST документа — вход DocxWriter и PdfReportRenderer. */
data class MarkdownDoc(val blocks: List<DocBlock>) {

    companion object {
        /** Разбор Markdown в AST (LF/CRLF-нечувствительно). */
        fun parse(md: String): MarkdownDoc {
            val lines = md.replace("\r\n", "\n").split('\n')
            val blocks = mutableListOf<DocBlock>()
            var paragraph = mutableListOf<String>()

            fun flushParagraph() {
                if (paragraph.isNotEmpty()) {
                    val text = paragraph.joinToString(" ").trim()
                    if (text.isNotEmpty()) blocks += DocBlock.Paragraph(text)
                    paragraph = mutableListOf()
                }
            }

            var i = 0
            while (i < lines.size) {
                val raw = lines[i]
                val line = raw.trimEnd()
                when {
                    line.isBlank() -> flushParagraph()
                    line.startsWith("### ") -> {
                        flushParagraph()
                        blocks += DocBlock.Heading(3, line.substring(4).trim())
                    }
                    line.startsWith("## ") -> {
                        flushParagraph()
                        blocks += DocBlock.Heading(2, line.substring(3).trim())
                    }
                    line.startsWith("# ") -> {
                        flushParagraph()
                        blocks += DocBlock.Heading(1, line.substring(2).trim())
                    }
                    line.startsWith("- ") || line.startsWith("* ") || line.startsWith("— ") -> {
                        flushParagraph()
                        blocks += DocBlock.ListItem(line.substring(2).trim())
                    }
                    ORDERED_ITEM.matches(line) -> {
                        // Нумерованный список: текст без счёта в абзац-элемент
                        // (§3.3: нумерация «текстом» — счётчик сохраняем в тексте).
                        flushParagraph()
                        val m = ORDERED_ITEM.matchEntire(line)!!
                        blocks += DocBlock.ListItem("${m.groupValues[1]}) ${m.groupValues[2]}")
                    }
                    else -> paragraph += line.trim()
                }
                i++
            }
            flushParagraph()
            return MarkdownDoc(blocks)
        }

        /** Разбор inline-разметки строки: `**жирный**`, `*курсив*`. */
        fun inline(text: String): List<InlineSpan> {
            val spans = mutableListOf<InlineSpan>()
            val plain = StringBuilder()

            fun flushPlain() {
                if (plain.isNotEmpty()) {
                    spans += InlineSpan.Plain(plain.toString())
                    plain.setLength(0)
                }
            }

            var i = 0
            while (i < text.length) {
                if (text.startsWith("**", i)) {
                    val end = text.indexOf("**", i + 2)
                    if (end > i + 2) {
                        flushPlain()
                        spans += InlineSpan.Bold(text.substring(i + 2, end))
                        i = end + 2
                        continue
                    }
                } else if (text[i] == '*' && !text.startsWith("**", i)) {
                    val end = text.indexOf('*', i + 1)
                    if (end > i + 1 && text[end - 1] != '*') {
                        flushPlain()
                        spans += InlineSpan.Italic(text.substring(i + 1, end))
                        i = end + 1
                        continue
                    }
                }
                plain.append(text[i])
                i++
            }
            flushPlain()
            return spans
        }

        /** Грубое удаление inline-маркеров (для отрисовки заголовков PDF). */
        fun plainText(text: String): String = inline(text).joinToString("") {
            when (it) {
                is InlineSpan.Plain -> it.text
                is InlineSpan.Bold -> it.text
                is InlineSpan.Italic -> it.text
            }
        }

        private val ORDERED_ITEM = Regex("""^(\d{1,3})[.)]\s+(.+)$""")
    }
}
