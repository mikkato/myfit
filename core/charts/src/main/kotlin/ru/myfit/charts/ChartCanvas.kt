package ru.myfit.charts

/**
 * Интерфейс рисовальщика (CHARTS-DESIGN §7, заморожен; C-3): один набор
 * примитивов на экранный `DrawScopePainter` (backend #1) и будущий
 * `AndroidCanvasPainter` (backend #2, wave-2). Чистый Kotlin — ни одного
 * импорта Android/Compose.
 *
 * Координаты — пиксели области рисования (x вправо, y вниз). Цвета — ARGB Int
 * (роли палитры конвертирует вызывающий слой). Текст рисует только вызывающий
 * слой: на экране — `Text` поверх Canvas, в PNG — StaticLayout-путь
 * PdfReportRenderer; реализация на DrawScope обязана делать [text] no-op.
 */
interface ChartCanvas {
    fun line(x1: Float, y1: Float, x2: Float, y2: Float, widthPx: Float, colorArgb: Int, dash: FloatArray? = null)
    fun path(points: List<Pair<Float, Float>>, widthPx: Float, colorArgb: Int, dash: FloatArray? = null)
    fun filledRect(x: Float, y: Float, w: Float, h: Float, colorArgb: Int, cornerPx: Float = 0f)
    fun filledCircle(cx: Float, cy: Float, rPx: Float, colorArgb: Int)
    fun arc(cx: Float, cy: Float, rPx: Float, startDeg: Float, sweepDeg: Float, widthPx: Float, colorArgb: Int)
    fun hatchRect(x: Float, y: Float, w: Float, h: Float, colorArgb: Int)   // NULL-стадия/дыра
    fun text(s: String, x: Float, y: Float, sizePx: Float, colorArgb: Int)  // DrawScope: no-op
}
