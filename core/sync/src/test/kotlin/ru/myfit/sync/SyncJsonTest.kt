package ru.myfit.sync

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Парсеры cloud-api/OAuth (§9): фикстуры `_embedded.items` (файл/папка/файл без
 * md5), upload-href, статус операции, token-ответ, error-ответ Яндекса
 * `{"message":…}` → русская деградация.
 */
class SyncJsonTest {

    @Test
    fun `листинг — файл, папка и файл без md5`() {
        val listing = Fixtures.listing(
            Fixtures.file("latest.json", md5 = "d41d8cd98f00b204e9800998ecf8427e"),
            Fixtures.folder("monthly", "app:/monthly"),
            JSONObject()
                .put("name", "без-хэша.bin")
                .put("path", "app:/без-хашa.bin")
                .put("type", "file")
                .put("size", 3L), // ни md5, ни modified
        )
        val items = SyncJson.diskItems(listing)
        assertEquals(3, items.size)

        val file = items.first { it.name == "latest.json" }
        assertFalse(file.isFolder)
        assertEquals("d41d8cd98f00b204e9800998ecf8427e", file.md5)
        assertEquals("2026-12-13T10:00:00+0000", file.modified)

        val folder = items.first { it.name == "monthly" }
        assertTrue(folder.isFolder)
        assertNull(folder.md5)

        val hashless = items.first { it.name == "без-хэша.bin" }
        assertNull("md5 отсутствует → null, не пустая строка", hashless.md5)
        assertNull(hashless.modified)
    }

    @Test
    fun `листинг без _embedded — пустой список, а не падение`() {
        assertEquals(emptyList<DiskItem>(), SyncJson.diskItems(JSONObject()))
    }

    @Test
    fun `upload-href и download-href читаются, пустой — null`() {
        assertEquals(
            "https://uploader.yandex.net/up/1",
            SyncJson.href(JSONObject().put("href", "https://uploader.yandex.net/up/1").put("method", "PUT")),
        )
        assertNull(SyncJson.href(JSONObject()))
    }

    @Test
    fun `статус операции — success true, failed false, processing null`() {
        assertEquals(true, SyncJson.operationStatus(JSONObject().put("status", "success")))
        assertEquals(false, SyncJson.operationStatus(JSONObject().put("status", "failed")))
        assertEquals(null, SyncJson.operationStatus(JSONObject().put("status", "processing")))
        assertEquals(null, SyncJson.operationStatus(JSONObject()))
    }

    @Test
    fun `token-ответ — пара и expiresAtMs = now плюс expires_in секунд`() {
        val bundle = SyncJson.tokenBundle(
            JSONObject().put("access_token", "a").put("refresh_token", "r").put("expires_in", 60),
            nowMs = 1_000L,
        )
        assertEquals("a", bundle.accessToken)
        assertEquals("r", bundle.refreshToken)
        assertEquals(61_000L, bundle.expiresAtMs)
    }

    @Test
    fun `token-ответ без токена — SyncAuthException по-русски`() {
        val error = assertThrows(SyncAuthException::class.java) {
            SyncJson.tokenBundle(JSONObject().put("token_type", "bearer"), nowMs = 0L)
        }
        assertTrue(error.message!!.contains("войти"))
    }

    @Test
    fun `error-ответ Яндекса — message в русскую деградацию`() {
        val message = SyncJson.errorMessage(
            """{"message":"Resource with such path is not found."}""",
            fallback = "Файл не найден на Яндекс Диске",
        )
        assertTrue(message.startsWith("Файл не найден на Яндекс Диске"))
        assertTrue(message.contains("Resource with such path is not found."))

        val oauthStyle = SyncJson.errorMessage(
            """{"error":"invalid_grant","error_description":"expired"}""",
            fallback = "Сессия истекла",
        )
        assertTrue(oauthStyle.contains("expired"))

        // тело не JSON / пустое — чистый fallback без скобок
        assertEquals("Файл не найден", SyncJson.errorMessage("<html>502</html>", "Файл не найден"))
        assertEquals("Файл не найден", SyncJson.errorMessage(null, "Файл не найден"))
        assertEquals("Файл не найден", SyncJson.errorMessage("   ", "Файл не найден"))
    }
}
