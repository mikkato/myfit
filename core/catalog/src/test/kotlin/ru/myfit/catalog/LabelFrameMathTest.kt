package ru.myfit.catalog

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Хост-тесты математики кадра §5.4 п.4b: план даунскейла (порог 1.5 МБ,
 * 1280 px), пропорции target-размера (только уменьшение), EXIF-ориентация
 * минимальным парсером APP1 (little/big-endian, отсутствие тега).
 */
class LabelFrameMathTest {

    @Test
    fun `heavy file gets 1280 downscale plan`() {
        val plan = LabelFrameMath.downscalePlan(LabelVisionClient.DOWNSCALE_TRIGGER_BYTES + 1)
        assertEquals(LabelVisionClient.JPEG_QUALITY, plan.quality)
        assertEquals(1280, plan.longestSidePx)
    }

    @Test
    fun `light file keeps its size`() {
        val plan = LabelFrameMath.downscalePlan(LabelVisionClient.DOWNSCALE_TRIGGER_BYTES)
        assertEquals(LabelVisionClient.JPEG_QUALITY, plan.quality)
        assertEquals(null, plan.longestSidePx)
    }

    @Test
    fun `landscape downscale keeps aspect`() {
        val (w, h) = LabelFrameMath.targetSize(4000, 3000, 1280)
        assertEquals(1280, w)
        assertEquals(960, h)
    }

    @Test
    fun `portrait downscale keeps aspect`() {
        val (w, h) = LabelFrameMath.targetSize(3024, 4032, 1280)
        assertEquals(960, w)
        assertEquals(1280, h)
    }

    @Test
    fun `small frame never upscaled`() {
        assertEquals(800 to 600, LabelFrameMath.targetSize(800, 600, 1280))
        assertEquals(800 to 600, LabelFrameMath.targetSize(800, 600, null))
    }

    @Test
    fun `extreme aspect never collapses below one pixel`() {
        val (w, h) = LabelFrameMath.targetSize(10000, 20, 1280)
        assertEquals(1280, w)
        // 20 × 0.128 = 2.56 → 3: пропорция сохраняется, «не менее 1» — нижняя граница.
        assertEquals(3, h)
    }

    // ── EXIF APP1: собираем минимальный JPEG вручную ─────────────────────────

    private fun jpegWithExif(littleEndian: Boolean, orientation: Int?): ByteArray {
        val payload = java.io.ByteArrayOutputStream()
        payload.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))
        if (orientation != null) {
            val tiff = java.io.ByteArrayOutputStream()
            fun u16v(value: Int) {
                if (littleEndian) {
                    tiff.write(value and 0xFF); tiff.write((value shr 8) and 0xFF)
                } else {
                    tiff.write((value shr 8) and 0xFF); tiff.write(value and 0xFF)
                }
            }
            fun u32v(value: Int) {
                if (littleEndian) {
                    tiff.write(value and 0xFF); tiff.write((value shr 8) and 0xFF)
                    tiff.write((value shr 16) and 0xFF); tiff.write((value shr 24) and 0xFF)
                } else {
                    tiff.write((value shr 24) and 0xFF); tiff.write((value shr 16) and 0xFF)
                    tiff.write((value shr 8) and 0xFF); tiff.write(value and 0xFF)
                }
            }
            tiff.write(if (littleEndian) "II".toByteArray() else "MM".toByteArray())
            u16v(42)
            u32v(8) // IFD0 сразу за заголовком
            u16v(1) // одна запись
            u16v(0x0112) // тег Orientation
            u16v(3)    // SHORT
            u32v(1)    // счётчик
            u16v(orientation)
            // no-op: раньше была бессмысленная запись 0 байт
            u32v(0) // следующий IFD — нет
            val exifBody = "Exif\u0000\u0000".toByteArray() + tiff.toByteArray()
            val segmentLength = exifBody.size + 2
            payload.write(byteArrayOf(0xFF.toByte(), 0xE1.toByte()), 0, 2)
            payload.write(byteArrayOf(((segmentLength shr 8) and 0xFF).toByte()), 0, 1)
            payload.write(byteArrayOf((segmentLength and 0xFF).toByte()), 0, 1)
            payload.write(exifBody)
        }
        // SOS + EOI — парсер должен остановиться на SOS без паники.
        payload.write(byteArrayOf(0xFF.toByte(), 0xDA.toByte(), 0x00, 0x02))
        payload.write(byteArrayOf(0xFF.toByte(), 0xD9.toByte()))
        return payload.toByteArray()
    }

    @Test
    fun `exif little endian rotate 90`() {
        assertEquals(90, LabelFrameMath.exifOrientationDegrees(jpegWithExif(littleEndian = true, orientation = 6)))
    }

    @Test
    fun `exif big endian rotate 270`() {
        assertEquals(270, LabelFrameMath.exifOrientationDegrees(jpegWithExif(littleEndian = false, orientation = 8)))
    }

    @Test
    fun `exif rotate 180`() {
        assertEquals(180, LabelFrameMath.exifOrientationDegrees(jpegWithExif(littleEndian = true, orientation = 3)))
    }

    @Test
    fun `exif normal orientation is zero`() {
        assertEquals(0, LabelFrameMath.exifOrientationDegrees(jpegWithExif(littleEndian = true, orientation = 1)))
    }

    @Test
    fun `jpeg without exif is zero`() {
        assertEquals(0, LabelFrameMath.exifOrientationDegrees(jpegWithExif(littleEndian = true, orientation = null)))
    }

    @Test
    fun `non jpeg input is zero`() {
        assertEquals(0, LabelFrameMath.exifOrientationDegrees(byteArrayOf(1, 2, 3, 4, 5)))
        assertEquals(0, LabelFrameMath.exifOrientationDegrees(ByteArray(0)))
    }
}
