package ru.myfit.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Проценты прогресса (ноль в делимом/делителе, граница завершения) и русские
 * подписи размеров (U+00A0-разделители) из [DownloadProgress]/[DownloadTexts].
 */
class DownloadProgressTest {

    private val nbsp = "\u00A0"

    @Test
    fun `проценты — округление вниз и потолок 100`() {
        assertEquals(0, DownloadProgress.Downloading(0L, 1000L).percent)
        assertEquals(42, DownloadProgress.Downloading(425L, 1000L).percent)
        assertEquals(100, DownloadProgress.Downloading(1000L, 1000L).percent)
        // завершение «за хвост» (сервер недодал Content-Length) — не больше 100
        assertEquals(100, DownloadProgress.Downloading(1500L, 1000L).percent)
    }

    @Test
    fun `нулевой или неизвестный итог — percent null, ноль не делим`() {
        assertNull(DownloadProgress.Downloading(500L, 0L).percent)
        assertNull(DownloadProgress.Downloading(500L, -1L).percent)
        assertNull(DownloadProgress.Downloading(0L, 0L).percent)
    }

    @Test
    fun `размеры по-русски — МБ с десятой, КБ ниже МиБ`() {
        assertEquals("5${nbsp}МБ", DownloadTexts.formatSizeRu(5L * 1024 * 1024))
        assertEquals("5,5${nbsp}МБ", DownloadTexts.formatSizeRu(5L * 1024 * 1024 + 512L * 1024))
        assertEquals("512${nbsp}КБ", DownloadTexts.formatSizeRu(512L * 1024))
        assertEquals("0${nbsp}КБ", DownloadTexts.formatSizeRu(0L))
        assertEquals("—", DownloadTexts.formatSizeRu(-1L))
    }

    @Test
    fun `тысячные разделители — неразрывный пробел`() {
        assertEquals("1${nbsp}048", DownloadTexts.formatIntRu(1048L))
        assertEquals("1${nbsp}000${nbsp}000", DownloadTexts.formatIntRu(1_000_000L))
        assertEquals("999", DownloadTexts.formatIntRu(999L))
        assertEquals("-1${nbsp}000", DownloadTexts.formatIntRu(-1000L))
    }

    @Test
    fun `подпись строки прогресса — все состояния`() {
        assertEquals("в очереди", DownloadTexts.progressLabel(DownloadProgress.Queued))
        // 2,1 МиБ из 5 МиБ = 41,99… % → вниз 41 (округление вниз, как в кольце)
        assertEquals(
            "2,1${nbsp}МБ${nbsp}из${nbsp}5${nbsp}МБ${nbsp}·${nbsp}41${nbsp}%",
            DownloadTexts.progressLabel(
                DownloadProgress.Downloading((2.1 * 1024 * 1024).toLong(), 5L * 1024 * 1024),
            ),
        )
        assertEquals(
            "1${nbsp}МБ${nbsp}·${nbsp}загрузка…",
            DownloadTexts.progressLabel(DownloadProgress.Downloading(1024L * 1024, -1L)),
        )
        assertEquals(
            "файл готов (5${nbsp}МБ)",
            DownloadTexts.progressLabel(
                DownloadProgress.Verified(DownloadedFile("/tmp/a.apk", 5L * 1024 * 1024)),
            ),
        )
        assertEquals("нет сети", DownloadTexts.progressLabel(DownloadProgress.Failed("нет сети")))
    }
}
