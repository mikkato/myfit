package ru.myfit.scanner

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Порт CodeAnalyzerTest из MyAssist (ТЗ §3.2: тесты переносятся вместе с кодом). */
class CodeAnalyzerTest {

    @Test
    fun `format labels map ru names`() {
        assertEquals("QR", formatLabel(ZxFormat.QR_CODE))
        assertEquals("DataMatrix", formatLabel(ZxFormat.DATA_MATRIX))
        assertEquals("Code128", formatLabel(ZxFormat.CODE_128))
        assertEquals("EAN-13", formatLabel(ZxFormat.EAN_13))
        assertEquals("PDF417", formatLabel(ZxFormat.PDF_417))
        assertEquals("Micro QR", formatLabel(ZxFormat.MICRO_QR_CODE))
        assertEquals("rMQR", formatLabel(ZxFormat.RMQR_CODE))
    }

    @Test
    fun `annotation has format and text`() {
        val hit = ScanHit("https://example.com", "QR", Rect(0f, 0f, 1f, 1f))
        assertEquals("Штрихкод QR: https://example.com", scanAnnotation(hit))
    }

    @Test
    fun `norm box maps pixels to unit rect`() {
        val box = normBox(
            xs = listOf(100f, 300f, 300f, 100f),
            ys = listOf(50f, 50f, 150f, 150f),
            w = 1000, h = 500,
        )
        assertEquals(0.1f, box.left, 1e-4f)
        assertEquals(0.1f, box.top, 1e-4f)
        assertEquals(0.3f, box.right, 1e-4f)
        assertEquals(0.3f, box.bottom, 1e-4f)
    }

    @Test
    fun `norm box clamps out_of_frame points`() {
        val box = normBox(listOf(-10f, 1100f), listOf(-5f, 600f), 1000, 500)
        assertEquals(0f, box.left, 1e-6f)
        assertEquals(1f, box.right, 1e-6f)
        assertEquals(0f, box.top, 1e-6f)
        assertEquals(1f, box.bottom, 1e-6f)
    }

    @Test
    fun `frame box to preview is identity for equal aspects`() {
        val box = Rect(0.2f, 0.3f, 0.6f, 0.8f)
        val out = frameBoxToPreviewRect(box, 4f / 3f, 4f / 3f)
        assertEquals(box.left, out.left, 1e-5f)
        assertEquals(box.top, out.top, 1e-5f)
        assertEquals(box.right, out.right, 1e-5f)
        assertEquals(box.bottom, out.bottom, 1e-5f)
    }

    @Test
    fun `frame box to preview crops width on tall portrait view`() {
        // Портрет: кадр 480x640 (fa=0.75) на экране 1080x2400 (va=0.45):
        // scaleW = 0.6 < 1 → кадр «шире» вьюпорта относительно аспекта —
        // кроп по горизонтали (x сжимается к центру в 1/0.6), высота 1:1.
        val out = frameBoxToPreviewRect(Rect(0.25f, 0.3f, 0.75f, 0.6f), 0.75f, 0.45f)
        assertEquals(0.5f + (0.25f - 0.5f) / 0.6f, out.left, 1e-4f)
        assertEquals(0.5f + (0.75f - 0.5f) / 0.6f, out.right, 1e-4f)
        assertEquals(0.3f, out.top, 1e-4f)
        assertEquals(0.6f, out.bottom, 1e-4f)
    }

    @Test
    fun `frame box to preview compresses height when frame taller than view`() {
        // scaleW = va/fa = 1/0.75 > 1 → кроп сверху/снизу: y сжимается к
        // центру в scaleW раз, ширина 1:1.
        val out = frameBoxToPreviewRect(Rect(0.2f, 0.4f, 0.5f, 0.8f), 0.75f, 1.0f)
        assertEquals(0.2f, out.left, 1e-4f)
        assertEquals(0.5f, out.right, 1e-4f)
        assertEquals(0.5f + (0.4f - 0.5f) * (1f / 0.75f), out.top, 1e-4f)
        assertEquals(0.5f + (0.8f - 0.5f) * (1f / 0.75f), out.bottom, 1e-4f)
    }

    @Test
    fun `scanner format set covers TZ formats`() {
        assertTrue(scannerFormats.containsAll(setOf(
            ZxFormat.QR_CODE, ZxFormat.DATA_MATRIX, ZxFormat.PDF_417,
            ZxFormat.CODE_128, ZxFormat.EAN_13, ZxFormat.UPC_E,
        )))
    }

    @Test
    fun `scanner access gate mirrors permission`() {
        assertTrue(scannerAccessGranted(true))
        assertFalse(scannerAccessGranted(false))
    }
}
