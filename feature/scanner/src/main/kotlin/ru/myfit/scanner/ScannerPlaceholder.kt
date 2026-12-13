package ru.myfit.scanner

/**
 * Заглушка M1 (ТЗ §12/M2): сюда портируется 1:1 feature/scanner донора —
 * ScannerScreen (двухкадровое подтверждение, stop-frame, sweep, RESULT_HOLD_MS=900),
 * CodeAnalyzer (zxing-cpp), MarkingCodeParser (GS1 AI 01/21/8005/91/92/93,
 * криптохвост никогда не печатается), ScannerAccess (MyFitFlags.SCANNER_ENABLED).
 * CameraX без camera-video (ADR-003), кадр декодируется только на устройстве.
 */
object ScannerPlaceholder {
    const val MILESTONE = "M2"

    /** Флаг-гейт сканера (порт ScannerAccess.SCANNER_ENABLED донора). */
    const val SCANNER_ENABLED = false // включается на M2 вместе с портом

    /** Время показа стоп-кадра после подтверждения кода, мс (заморожено портом). */
    const val RESULT_HOLD_MS = 900L
}
