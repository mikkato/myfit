package ru.myfit.sync

import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest

/**
 * DiskApi против fake-транспорта (§9): заголовок `Authorization: OAuth` (не
 * Bearer), URL-кодирование `app%3A%2F…`, двухшаговый upload (PUT без токена,
 * байт-в-байт), backoff 429/503 на виртуальном времени, 401 → refresh → один
 * повтор, ensureFolder 201/409 (Q1), download с токеном, 202 → поллинг операции.
 */
class DiskApiTest {

    private fun api(
        onUnauthorized: suspend () -> String = { "tok-new" },
        responder: (method: String, url: String, headers: Map<String, String>, body: ByteArray?) -> SyncResponse,
    ): Pair<DiskApi, FakeDiskTransport> {
        val transport = FakeDiskTransport(responder)
        return DiskApi(
            transport,
            tokenProvider = { "tok-old" },
            onUnauthorized = onUnauthorized,
            backoffBaseMs = 3_000L,
            pollDelayMs = 1_000L,
        ) to transport
    }

    @Test
    fun `заголовок OAuth (не Bearer) и URL-кодирование app%3A`() = runTest {
        val (disk, transport) = api { _, _, _, _ -> jsonResponse(Fixtures.listing()) }
        disk.list("app:/latest.json")
        val call = transport.calls.single()
        assertEquals("OAuth tok-old", call.headers["Authorization"])
        assertFalse("Bearer запрещён докой", call.headers.containsKey("Bearer"))
        assertTrue("app%3A%2Flatest.json в URL: ${call.url}", call.url.contains("path=app%3A%2Flatest.json"))
        assertTrue(call.url.startsWith("https://cloud-api.yandex.net/v1/disk/resources?"))
    }

    @Test
    fun `upload — GET upload overwrite=true затем PUT href байт-в-байт без токена`() = runTest {
        val bytes = "юникод-байты".toByteArray(Charsets.UTF_8)
        val (disk, transport) = api { method, url, _, _ ->
            when {
                method == "GET" && url.contains("/upload?") ->
                    jsonResponse(JSONObject().put("href", "https://uploader.yandex.net/put/123").put("method", "PUT"))
                method == "PUT" && url.startsWith("https://uploader") -> emptyResponse(201)
                else -> error("неожиданный вызов $method $url")
            }
        }
        disk.upload("app:/latest.json", bytes, overwrite = true)

        assertEquals(2, transport.calls.size)
        val get = transport.calls[0]
        assertTrue(get.url.contains("overwrite=true"))
        assertTrue(get.url.contains("path=app%3A%2Flatest.json"))
        assertEquals("OAuth tok-old", get.headers["Authorization"])

        val put = transport.calls[1]
        assertEquals("PUT", put.method)
        assertEquals("https://uploader.yandex.net/put/123", put.url)
        assertNull("на upload-href токен не вешается", put.headers["Authorization"])
        assertArraySha256Equal(bytes, put.body!!)
    }

    private fun assertArraySha256Equal(expected: ByteArray, actual: ByteArray) {
        fun sha(data: ByteArray) = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
        assertEquals(sha(expected), sha(actual))
    }

    @Test
    fun `backoff 429→503→200 — три попытки с ростом пауз (виртуальное время)`() = runTest {
        val pauses = mutableListOf<Long>()
        var attempt = 0
        val (disk, _) = api { _, _, _, _ ->
            pauses += testScheduler.currentTime
            when (++attempt) {
                1 -> emptyResponse(429)
                2 -> emptyResponse(503)
                else -> jsonResponse(Fixtures.listing())
            }
        }
        disk.list("app:/")
        assertEquals(3, pauses.size)
        assertEquals(3_000L, pauses[1] - pauses[0]) // 2^0 × 3 с
        assertEquals(6_000L, pauses[2] - pauses[1]) // 2^1 × 3 с
    }

    @Test
    fun `backoff исчерпан — русская ошибка про «слишком часто»`() = runTest {
        val (disk, transport) = api { _, _, _, _ -> emptyResponse(429) }
        var thrown: Throwable? = null
        try {
            disk.list("app:/")
        } catch (error: Throwable) {
            thrown = error
        }
        assertTrue("ожидался SyncDiskException, был $thrown", thrown is SyncDiskException)
        assertTrue(thrown!!.message!!.contains("слишком часто"))
        assertEquals(4, transport.calls.size) // 1 + 3 повтора
    }

    @Test
    fun `401 → один refresh → повтор с новым токеном, второй 401 — повторный вход`() = runTest {
        var refreshes = 0
        val (disk, transport) = api(
            responder = { _, _, headers, _ ->
                if (headers["Authorization"] == "OAuth tok-new") {
                    jsonResponse(Fixtures.listing())
                } else {
                    emptyResponse(401)
                }
            },
            onUnauthorized = { refreshes++; "tok-new" },
        )
        disk.list("app:/")
        assertEquals(1, refreshes)
        assertEquals(2, transport.calls.size)
        assertEquals("OAuth tok-old", transport.calls[0].headers["Authorization"])
        assertEquals("OAuth tok-new", transport.calls[1].headers["Authorization"])

        // Упорный 401 даже после refresh — SyncAuthException, повторов нет
        val (stubborn, stubbornTransport) = api(responder = { _, _, _, _ -> emptyResponse(401) })
        var thrown: Throwable? = null
        try {
            stubborn.list("app:/")
        } catch (error: Throwable) {
            thrown = error
        }
        assertTrue("ожидался SyncAuthException, был $thrown", thrown is SyncAuthException)
        assertTrue(thrown!!.message!!.contains("повторный вход"))
        assertEquals(2, stubbornTransport.calls.size)
    }

    @Test
    fun `ensureFolder — 201 и 409 оба успех (Q1-страховка)`() = runTest {
        val (ok, okTransport) = api { _, _, _, _ -> emptyResponse(201) }
        ok.ensureFolder()
        assertEquals("PUT", okTransport.calls.single().method)
        assertTrue(okTransport.calls.single().url.contains("path=app%3A"))

        val (exists, _) = api { _, _, _, _ -> emptyResponse(409) }
        exists.ensureFolder() // не бросает
    }

    @Test
    fun `download — GET download за path затем GET href С токеном`() = runTest {
        val payload = """{"format":"myfit-backup"}""".toByteArray()
        val (disk, transport) = api { method, url, headers, _ ->
            when {
                method == "GET" && url.contains("/download?") ->
                    jsonResponse(JSONObject().put("href", "https://downloader.yandex.net/get/9"))
                method == "GET" && url.startsWith("https://downloader") -> {
                    assertEquals("OAuth tok-old", headers["Authorization"])
                    SyncResponse(200, mapOf(), payload)
                }
                else -> error("неожиданный вызов $method $url")
            }
        }
        assertEquals(payload.toList(), disk.download("app:/latest.json").toList())
        assertEquals(2, transport.calls.size)
    }

    @Test
    fun `delete 202 → поллинг операции processing→success`() = runTest {
        var polls = 0
        val (disk, transport) = api { method, url, _, _ ->
            when {
                method == "DELETE" -> jsonResponse(
                    JSONObject().put(
                        "operation",
                        JSONObject().put("href", "https://cloud-api.yandex.net/v1/disk/operations?id=op1"),
                    ),
                    status = 202,
                )
                url.contains("/operations") -> {
                    polls++
                    jsonResponse(JSONObject().put("status", if (polls < 3) "processing" else "success"))
                }
                else -> error("неожиданный вызов $method $url")
            }
        }
        disk.delete("app:/monthly/2025-01.json")
        assertEquals(3, polls)
        assertEquals("DELETE", transport.calls.first().method)
    }

    @Test
    fun `delete 404 — уже нет (успех), meta 404 — null`() = runTest {
        val (disk, _) = api { _, _, _, _ -> emptyResponse(404) }
        disk.delete("app:/нет-такого.json")
        assertNull(disk.meta("app:/нет-такого.json"))
    }

    @Test
    fun `meta читает файл, upload 413 — русская деградация с message`() = runTest {
        val (disk, _) = api { method, url, _, _ ->
            when {
                method == "GET" && !url.contains("/upload") -> jsonResponse(Fixtures.file("latest.json", "abc"))
                else -> jsonResponse(
                    JSONObject().put("message", "File is too big").toString(),
                    status = 413,
                )
            }
        }
        val item = disk.meta("app:/latest.json")!!
        assertEquals("latest.json", item.name)
        assertEquals("abc", item.md5)
        assertFalse(item.isFolder)

        var thrown: Throwable? = null
        try {
            disk.upload("app:/latest.json", ByteArray(1))
        } catch (error: Throwable) {
            thrown = error
        }
        assertTrue("ожидался SyncDiskException, был $thrown", thrown is SyncDiskException)
        assertTrue(thrown!!.message!!.contains("Яндекс Диск не дал адрес для загрузки"))
        assertTrue("message Яндекса в скобках", thrown!!.message!!.contains("File is too big"))
    }
}
