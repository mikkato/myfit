package ru.myfit.mcp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

/**
 * Чтение тела ответа MCP ограничено до прочтения (паттерн HttpTransport):
 * злой/сломанный сервер не должен выкачать память через readText() без потолка.
 */
class BoundedReadTest {

    @Test
    fun `тело в пределах лимита читается целиком`() {
        val payload = "данные".repeat(100).toByteArray(Charsets.UTF_8)
        val text = readBoundedText(payload.inputStream(), 8L * 1024 * 1024)
        assertEquals("данные".repeat(100), text)
    }

    @Test
    fun `переполнение бросает ошибку сразу, без накопления`() {
        val huge = ByteArray(64 * 1024 * 3) // 192 КиБ при лимите 128 КиБ
        val error = assertThrows(IllegalStateException::class.java) {
            readBoundedText(ByteArrayInputStream(huge), 128L * 1024)
        }
        assertTrue("текст про размер: " + error.message, error.message!!.contains("больше"))
    }

    @Test
    fun `ровно лимит — не переполнение`() {
        val exact = ByteArray(1024) { 'a'.code.toByte() }
        assertEquals(1024, readBoundedText(exact.inputStream(), 1024L).length)
    }

    @Test
    fun `лимит тела — 8 МиБ (контракт ТЗ)`() {
        assertEquals(8L * 1024 * 1024, HttpMcpTransport.MAX_RESPONSE_BYTES)
    }
}
