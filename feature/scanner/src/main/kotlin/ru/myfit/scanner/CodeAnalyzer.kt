package ru.myfit.scanner

import androidx.compose.ui.geometry.Rect
import zxingcpp.BarcodeReader

/**
 * Результат декода одного кадра: текст + человекочитаемый формат +
 * нормализованный (0..1) ограничивающий бокс кода в системе превью.
 * Порт 1:1 CodeAnalyzer.kt из MyAssist feature/scanner (ТЗ §3.2, ADR-003).
 */
data class ScanHit(
    val text: String,
    val formatLabel: String,
    val box: Rect,
)

/** Аннотация для поля чата: «Штрихкод QR: <текст>».
 *
 * Коды маркировки ЧЗ (GS1 DataMatrix с AI 01) разбираются офлайн-парсером:
 * в аннотацию попадают GTIN, серийный, тип криптохвоста и итог контрольной
 * суммы — модель получает расшифрованный КИ, а не сырую строку с
 * GS-разделителями. Криптохвост в аннотацию не выносится: коды
 * идентификации ГИС МТ накапливанию и пересылке не подлежат, для модели
 * важны GTIN/серийный.
 */
fun scanAnnotation(hit: ScanHit): String {
    val parsed = parseMarkingCode(hit.text)
    if (parsed is MarkingParseResult.Parsed) {
        val c = parsed.code
        if (c.looksLikeMarkingCode) {
            val parts = mutableListOf(
                "Код маркировки ЧЗ (${hit.formatLabel})",
                "GTIN ${c.gtin}" + if (c.gtinChecksumOk) " (КЦ верна)" else " (КЦ НЕ верна)",
            )
            c.serial?.let { parts += "серийный $it" }
            c.keyId?.let { parts += "ключ ЦП $it" }
            parts += when (c.tailKind) {
                MarkingCode.TailKind.LONG -> "криптохвост длинный"
                MarkingCode.TailKind.SHORT -> "криптохвост короткий"
                MarkingCode.TailKind.NONE -> "криптохвост отсутствует"
            }
            // Сам криптохвост не печатаем (см. докстринг), только его наличие выше.
            val warn = if (c.warnings.isNotEmpty()) " | " + c.warnings.joinToString("; ") else ""
            return parts.joinToString(", ") + warn
        }
    }
    return "Штрихкод ${hit.formatLabel}: ${hit.text}"
}

typealias ZxFormat = BarcodeReader.Format

fun formatLabel(format: ZxFormat): String = when (format) {
    ZxFormat.QR_CODE -> "QR"
    ZxFormat.MICRO_QR_CODE -> "Micro QR"
    ZxFormat.RMQR_CODE -> "rMQR"
    ZxFormat.AZTEC, ZxFormat.AZTEC_CODE -> "Aztec"
    ZxFormat.DATA_MATRIX -> "DataMatrix"
    ZxFormat.PDF_417, ZxFormat.COMPACT_PDF_417, ZxFormat.MICRO_PDF_417 -> "PDF417"
    ZxFormat.CODE_128 -> "Code128"
    ZxFormat.CODE_39, ZxFormat.CODE_39_STD, ZxFormat.CODE_39_EXT -> "Code39"
    ZxFormat.CODE_93 -> "Code93"
    ZxFormat.CODABAR -> "Codabar"
    ZxFormat.ITF, ZxFormat.ITF_14 -> "ITF"
    ZxFormat.EAN_8 -> "EAN-8"
    ZxFormat.EAN_13 -> "EAN-13"
    ZxFormat.UPC_A -> "UPC-A"
    ZxFormat.UPC_E -> "UPC-E"
    ZxFormat.DATA_BAR_EXP, ZxFormat.DATA_BAR, ZxFormat.DATA_BAR_OMNI -> "DataBar"
    else -> format.name
}

/** Форматы из ТЗ: QR-семейство + промышленные 2D + витринные/складские 1D. */
internal val scannerFormats = setOf(
    ZxFormat.QR_CODE, ZxFormat.MICRO_QR_CODE, ZxFormat.RMQR_CODE,
    ZxFormat.DATA_MATRIX, ZxFormat.AZTEC, ZxFormat.PDF_417,
    ZxFormat.CODE_128, ZxFormat.CODE_39, ZxFormat.CODE_93,
    ZxFormat.CODABAR, ZxFormat.ITF,
    ZxFormat.EAN_8, ZxFormat.EAN_13, ZxFormat.UPC_A, ZxFormat.UPC_E,
)

private val reader by lazy {
    BarcodeReader(
        BarcodeReader.Options(
            formats = scannerFormats,
            tryHarder = true,
            tryRotate = true,
            tryDownscale = true,
        ),
    )
}

/**
 * Декод кадра ImageProxy (ADR-003: zxing-cpp). Вызывать с фонового потока.
 * Пустой список — кода нет. Официальный wrapper применяет rotationDegrees
 * ImageProxy до декода, поэтому позиции результатов нормализуем по размерам
 * ПОВЁРНУТОГО (отображаемого) кадра — они совпадают с превью PreviewView.
 */
fun decodeImageProxy(proxy: androidx.camera.core.ImageProxy): List<ScanHit> {
    val results = try {
        reader.read(proxy)
    } catch (e: RuntimeException) {
        // zxing-cpp кидает RuntimeException на битых буферах — кадр пропускаем.
        emptyList()
    }
    val rot = ((proxy.imageInfo.rotationDegrees % 360) + 360) % 360
    val displayW = if (rot == 90 || rot == 270) proxy.height else proxy.width
    val displayH = if (rot == 90 || rot == 270) proxy.width else proxy.height
    return results.mapNotNull { r -> toHit(r, displayW, displayH) }
}

fun decodeBitmap(bitmap: android.graphics.Bitmap): List<ScanHit> {
    val results = try {
        reader.read(bitmap)
    } catch (e: RuntimeException) {
        emptyList()
    }
    return results.mapNotNull { r -> toHit(r, bitmap.width, bitmap.height) }
}

internal fun toHit(r: BarcodeReader.Result, displayW: Int, displayH: Int): ScanHit? {
    val text = r.text?.takeIf { it.isNotBlank() } ?: return null
    val pts = listOfNotNull(
        r.position?.topLeft, r.position?.topRight,
        r.position?.bottomRight, r.position?.bottomLeft,
    )
    val box = if (pts.isEmpty() || displayW <= 0 || displayH <= 0) {
        Rect(0.3f, 0.3f, 0.7f, 0.7f)
    } else {
        normBox(pts.map { it.x.toFloat() }, pts.map { it.y.toFloat() }, displayW, displayH)
    }
    return ScanHit(text = text, formatLabel = formatLabel(r.format), box = box)
}

/** Минимальный бокс точек пикселей → нормализованный Rect 0..1. */
internal fun normBox(xs: List<Float>, ys: List<Float>, w: Int, h: Int): Rect {
    val x0 = (xs.min() / w).coerceIn(0f, 1f)
    val x1 = (xs.max() / w).coerceIn(0f, 1f)
    val y0 = (ys.min() / h).coerceIn(0f, 1f)
    val y1 = (ys.max() / h).coerceIn(0f, 1f)
    return Rect(x0, y0, maxOf(x0, x1), maxOf(y0, y1))
}

/**
 * Перепроецирование нормализованного бокса из системы повёрнутого
 * analysis-кадра (aspect = frameAspect) в нормализованные координаты
 * превью PreviewView c ScaleType.FILL_CENTER (aspect = viewAspect).
 *
 * FILL_CENTER масштабирует кадр uniform-масштабом s = max(viewW/frameW,
 * viewH/frameH) и центрирует, лишнее обрезая. В нормализованных координатах
 * это означает: по «узкой» оси координаты сжимаются в s-раз относительно
 * центра 0.5 (кроп), по «широкой» — переходят 1:1. При равных аспектах
 * отображение тождественно. Без этого пересчёта (4:3-кадр на вытянутом
 * экране) бокс систематически смещён/растянут, и смещение меняется вместе с
 * позицией кода — выглядит как дрожь прицела при движениях телефона.
 */
internal fun frameBoxToPreviewRect(
    box: Rect,
    frameAspect: Float,
    viewAspect: Float,
): Rect {
    if (frameAspect <= 0f || viewAspect <= 0f) return box
    val scaleW = viewAspect / frameAspect
    val cx = (box.left + box.right) / 2f
    val cy = (box.top + box.bottom) / 2f
    val halfW = box.width / 2f
    val halfH = box.height / 2f
    if (scaleW >= 1f) {
        // Кадр «выше» вьюпорта относительно аспекта: uniform-масштаб задан
        // высотой → кроп сверху/снизу, ширина 1:1, высота сжата к центру.
        return Rect(cx - halfW, 0.5f + (cy - 0.5f - halfH) * scaleW,
            cx + halfW, 0.5f + (cy - 0.5f + halfH) * scaleW)
    }
    // Кадр «шире» вьюпорта: кроп по горизонтали, высота 1:1.
    val s = 1f / scaleW
    return Rect(0.5f + (cx - halfW - 0.5f) * s, cy - halfH,
        0.5f + (cx + halfW - 0.5f) * s, cy + halfH)
}
