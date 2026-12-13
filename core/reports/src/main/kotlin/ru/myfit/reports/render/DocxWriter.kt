package ru.myfit.reports.render

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Минимальный самописный OOXML-writer (§3.3): Zip ровно из 5 записей,
 * фиксированный порядок, UTF-8 с декларацией, кириллица — обычным текстом.
 * Таблиц/картинок нет (MarkdownDoc это гарантирует); нумерация LI — текстом
 * (numbering.xml не заводим, заморожено). Тестируется на хосте unzip-ом.
 */
object DocxWriter {

    /** Конвертер AST → байты .docx (OOXML-пакет). */
    fun write(doc: MarkdownDoc): ByteArray {
        val out = ByteArrayOutputStream()
        // ZipOutputStream пишет записи в вызываемом порядке — порядок детерминирован.
        ZipOutputStream(out.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry("[Content_Types].xml"))
            zip.write(CONTENT_TYPES.toByteArray(Charsets.UTF_8))
            zip.closeEntry()

            zip.putNextEntry(ZipEntry("_rels/.rels"))
            zip.write(ROOT_RELS.toByteArray(Charsets.UTF_8))
            zip.closeEntry()

            zip.putNextEntry(ZipEntry("word/_rels/document.xml.rels"))
            zip.write(DOC_RELS.toByteArray(Charsets.UTF_8))
            zip.closeEntry()

            zip.putNextEntry(ZipEntry("word/styles.xml"))
            zip.write(STYLES.toByteArray(Charsets.UTF_8))
            zip.closeEntry()

            zip.putNextEntry(ZipEntry("word/document.xml"))
            zip.write(documentXml(doc).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        return out.toByteArray()
    }

    /** word/document.xml из AST: H1–H3 → стили HeadingN, P → Normal, LI → «— …». */
    internal fun documentXml(doc: MarkdownDoc): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n")
        append("<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">")
        append("<w:body>")
        doc.blocks.forEach { block ->
            when (block) {
                is DocBlock.Heading -> paragraph(style = "Heading${block.level.coerceIn(1, 3)}", text = block.text)
                is DocBlock.Paragraph -> paragraph(style = "Normal", text = block.text)
                is DocBlock.ListItem -> paragraph(style = "Normal", text = "— ${block.text}")
            }
        }
        append("<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/>" +
            "<w:pgMar w:top=\"1362\" w:right=\"1362\" w:bottom=\"1362\" w:left=\"1362\"/></w:sectPr>")
        append("</w:body></w:document>")
    }

    /** Абзац: pStyle + runs (жирный `**…**` — отдельный run с <w:b/>). */
    private fun StringBuilder.paragraph(style: String, text: String) {
        append("<w:p><w:pPr><w:pStyle w:val=\"$style\"/></w:pPr>")
        MarkdownDoc.inline(text).forEach { span ->
            when (span) {
                is InlineSpan.Bold ->
                    append("<w:r><w:rPr><w:b/></w:rPr><w:t xml:space=\"preserve\">")
                        .append(escape(span.text)).append("</w:t></w:r>")
                is InlineSpan.Italic ->
                    append("<w:r><w:rPr><w:i/></w:rPr><w:t xml:space=\"preserve\">")
                        .append(escape(span.text)).append("</w:t></w:r>")
                is InlineSpan.Plain ->
                    append("<w:r><w:t xml:space=\"preserve\">")
                        .append(escape(span.text)).append("</w:t></w:r>")
            }
        }
        append("</w:p>")
    }

    /** XML-спецсимволы экранируются всегда (§3.3). */
    internal fun escape(s: String): String = buildString(s.length) {
        s.forEach { c ->
            when (c) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                else -> append(c)
            }
        }
    }

    // ── константы пакета (§3.3) ───────────────────────────────────────────────

    internal const val CONTENT_TYPES =
        "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n" +
            "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
            "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
            "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
            "<Override PartName=\"/word/document.xml\" " +
            "ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>" +
            "<Override PartName=\"/word/styles.xml\" " +
            "ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml\"/>" +
            "</Types>"

    internal const val ROOT_RELS =
        "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n" +
            "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
            "<Relationship Id=\"rId1\" " +
            "Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" " +
            "Target=\"word/document.xml\"/>" +
            "</Relationships>"

    internal const val DOC_RELS =
        "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n" +
            "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
            "<Relationship Id=\"rIdStyles\" " +
            "Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" " +
            "Target=\"styles.xml\"/>" +
            "</Relationships>"

    /** docDefaults (Calibri fallback, 22 half-pt) + Normal + Heading1/2/3 (§3.3). */
    internal val STYLES: String =
        "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n" +
            "<w:styles xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">" +
            "<w:docDefaults><w:rPrDefault><w:rPr>" +
            "<w:rFonts w:ascii=\"Calibri\" w:hAnsi=\"Calibri\" w:cs=\"Calibri\"/>" +
            "<w:sz w:val=\"22\"/><w:szCs w:val=\"22\"/>" +
            "</w:rPr></w:rPrDefault></w:docDefaults>" +
            styleNormal("Normal", "Normal", bold = false, sizeHalfPt = null) +
            styleNormal("Heading1", "Heading 1", bold = true, sizeHalfPt = 28) +
            styleNormal("Heading2", "Heading 2", bold = true, sizeHalfPt = 25) +
            styleNormal("Heading3", "Heading 3", bold = true, sizeHalfPt = 23) +
            "</w:styles>"

    private fun styleNormal(styleId: String, name: String, bold: Boolean, sizeHalfPt: Int?): String =
        "<w:style w:type=\"paragraph\" w:default=\"${if (styleId == "Normal") "1" else "0"}\" w:styleId=\"$styleId\">" +
            "<w:name w:val=\"$name\"/>" +
            (if (bold) "<w:rPr><w:b/><w:sz w:val=\"$sizeHalfPt\"/><w:szCs w:val=\"$sizeHalfPt\"/></w:rPr>" else "") +
            "</w:style>"
}
