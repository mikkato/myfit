package ru.myfit.reports.render

/**
 * PDF-рендер отчётов (§3.2): чистая JVM-пагинация [paginate] (host-тестируется
 * на фейко-измерителе) + Android-отрисовка [render] (PdfDocument + StaticLayout,
 * A4 595×842 pt, поле 48 pt — единственная Android-зависимая часть модуля).
 * Ошибки рендера наружу не бросаются: возврат false, UI показывает русскую
 * строку «Не удалось создать PDF», экран живёт (§3.2 п.4).
 */
object PdfReportRenderer {

    /** Формат A4 в пунктах (заморожено §3.2). */
    const val PAGE_WIDTH_PT = 595f
    const val PAGE_HEIGHT_PT = 842f
    const val MARGIN_PT = 48f

    /** Кегли по §3.2 п.3 (pt): H1 18 bold, H2 15 bold, H3 13 bold, P/LI 11. */
    fun sizePt(block: DocBlock): Float = when (block) {
        is DocBlock.Heading -> when (block.level) {
            1 -> 18f
            2 -> 15f
            else -> 13f
        }
        is DocBlock.Paragraph -> 11f
        is DocBlock.ListItem -> 11f
    }

    fun bold(block: DocBlock): Boolean = block is DocBlock.Heading

    /** Текст блока для отрисовки (маркер «— » у LI, без inline-маркеров). */
    fun displayText(block: DocBlock): String = when (block) {
        is DocBlock.Heading -> block.text
        is DocBlock.Paragraph -> MarkdownDoc.plainText(block.text)
        is DocBlock.ListItem -> "— ${MarkdownDoc.plainText(block.text)}"
    }

    /** Отрисованная строка страницы: текст + кегль + жирность. */
    data class RenderLine(val text: String, val sizePt: Float, val bold: Boolean)

    /** Одна страница: строки с y-координатой baseline относительно верха блока. */
    data class PageSpec(val lines: List<RenderLine>)

    /**
     * Измеритель высоты отрисованного блока (инжектируется в хост-тестах;
     * Android-путь считает реальную высоту StaticLayout-строками).
     */
    fun interface BlockMeasurer {
        /** Высота блока [block] при ширине [contentWidthPt], pt (без межблочного отступа). */
        fun heightPt(block: DocBlock, contentWidthPt: Float): Float
    }

    /** Межблочный вертикальный отступ, pt. */
    const val BLOCK_GAP_PT = 8f

    /** Отступ перед заголовком (визуальная отбивка сверху), pt. */
    const val HEADING_GAP_PT = 14f

    /**
     * Чистая JVM-пагинация (host-тест A-3/§3.4): раскладывает блоки по
     * страницам высотой [pageHeightPt] (= A4 минус поля по умолчанию).
     * Правило «заголовки не в конце страницы»: заголовок ставится парой со
     * следующим блоком — если пара не влезает на текущую страницу, оба уходят
     * на следующую (на чистой странице встают вместе даже если выше страницы —
     * атомарная пара, иначе заголовок осиротеет).
     */
    fun paginate(
        blocks: List<DocBlock>,
        measurer: BlockMeasurer,
        pageHeightPt: Float = PAGE_HEIGHT_PT - 2 * MARGIN_PT,
    ): List<PageSpec> {
        val width = PAGE_WIDTH_PT - 2 * MARGIN_PT
        val pages = mutableListOf<PageSpec>()
        var current = mutableListOf<RenderLine>()
        var used = 0f

        fun addLine(block: DocBlock, gap: Float) {
            current += RenderLine(displayText(block), sizePt(block), bold(block))
            used += gap + measurer.heightPt(block, width)
        }

        fun flush() {
            if (current.isNotEmpty()) {
                pages += PageSpec(current.toList())
                current = mutableListOf()
                used = 0f
            }
        }

        var i = 0
        while (i < blocks.size) {
            val block = blocks[i]
            val next = blocks.getOrNull(i + 1)
            if (block is DocBlock.Heading && next != null) {
                // Пара «заголовок + следующий блок» держится вместе.
                val gap = if (current.isEmpty()) 0f else HEADING_GAP_PT
                val pairHeight = gap + measurer.heightPt(block, width) +
                    BLOCK_GAP_PT + measurer.heightPt(next, width)
                if (current.isNotEmpty() && used + pairHeight > pageHeightPt) flush()
                val freshGap = if (current.isEmpty()) 0f else HEADING_GAP_PT
                addLine(block, freshGap)
                addLine(next, BLOCK_GAP_PT)
                i += 2
                continue
            }
            val gap = if (current.isEmpty()) 0f else BLOCK_GAP_PT
            if (current.isNotEmpty() && used + gap + measurer.heightPt(block, width) > pageHeightPt) {
                flush()
                addLine(block, 0f)
            } else {
                addLine(block, gap)
            }
            i++
        }
        flush()
        if (pages.isEmpty()) pages += PageSpec(emptyList())
        return pages
    }
}

/**
 * Android-отрисовка PDF (§3.2 п.2) — единственная Android-зависимая часть
 * модуля, изолирована от pure-JVM [PdfReportRenderer] отдельным объектом,
 * чтобы хост-тесты пагинации грузили только чистый код. Кегли/тексты берёт из
 * PdfReportRenderer; разбивку по страницам считает ту же пагинацию по реальной
 * высоте строк (измеритель — StaticLayout).
 */
object PdfAndroidRenderer {

    /**
     * Рендер [doc] в [out]. Возвращает false при любом сбое (диск, OOM
     * длинного отчёта) — наружу исключения нет, UI печатает «Не удалось
     * создать PDF» (§3.2 п.4). Кириллица: StaticLayout рисует через системный
     * Roboto, PdfDocument-канвас принимает любой текст drawText-пути (§3.2 п.3).
     */
    fun render(doc: MarkdownDoc, out: java.io.OutputStream): Boolean = try {
        val width = (PdfReportRenderer.PAGE_WIDTH_PT - 2 * PdfReportRenderer.MARGIN_PT).toInt()
        val measurer = PdfReportRenderer.BlockMeasurer { block, contentWidth ->
            layoutFor(PdfReportRenderer.displayText(block), PdfReportRenderer.sizePt(block),
                PdfReportRenderer.bold(block), width).height.toFloat()
        }
        val pages = PdfReportRenderer.paginate(doc.blocks, measurer)
        val document = android.graphics.pdf.PdfDocument()
        try {
            pages.forEachIndexed { index, page ->
                val pageInfo = android.graphics.pdf.PdfDocument.PageInfo.Builder(
                    PdfReportRenderer.PAGE_WIDTH_PT.toInt(),
                    PdfReportRenderer.PAGE_HEIGHT_PT.toInt(),
                    index + 1,
                ).create()
                val pdfPage = document.startPage(pageInfo)
                val canvas = pdfPage.canvas
                var y = PdfReportRenderer.MARGIN_PT
                page.lines.forEach { line ->
                    val layout = layoutFor(line.text, line.sizePt, line.bold, width)
                    canvas.save()
                    canvas.translate(PdfReportRenderer.MARGIN_PT, y)
                    layout.draw(canvas)
                    canvas.restore()
                    y += layout.height.toFloat() + PdfReportRenderer.BLOCK_GAP_PT
                }
                document.finishPage(pdfPage)
            }
            document.writeTo(out)
            true
        } finally {
            runCatching { document.close() }
        }
    } catch (error: Throwable) {
        ru.myfit.inference.MfLog.w("Reports", "рендер PDF не удался: ${error.message}", error)
        false
    }

    private fun layoutFor(text: String, sizePt: Float, bold: Boolean, widthPx: Int): android.text.StaticLayout {
        val paint = android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            typeface = android.graphics.Typeface.create("sans-serif",
                if (bold) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
            textSize = sizePt
        }
        return android.text.StaticLayout.Builder
            .obtain(text, 0, text.length, paint, widthPx)
            .setLineSpacing(1f, 1.15f)
            .build()
    }
}
