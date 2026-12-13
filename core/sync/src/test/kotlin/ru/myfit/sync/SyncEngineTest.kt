package ru.myfit.sync

import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder
import java.security.MessageDigest
import java.time.ZoneOffset

/**
 * SyncEngine против stateful-фейка Диска (§9): политика §6 — месячные снапы,
 * ротация 12, конфликт S-8 без единого upload, «Выгрузить своё» = overwrite,
 * planPull по exported_at, recordPulled фиксирует состояние.
 */
class SyncEngineTest {

    /** Диск в памяти: path → bytes. Отвечает на cloud-api-вызовы как живой. */
    private class FakeDiskState {
        val files = linkedMapOf<String, ByteArray>()
        val folders = mutableSetOf(DiskApi.APP_ROOT)
        val deleted = mutableListOf<String>()
        val uploads = mutableListOf<String>() // цели upload-ов по порядку

        private var pendingUpload: String? = null
        private var pendingDownload: ByteArray? = null

        private fun md5(bytes: ByteArray): String =
            MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }

        fun responder(method: String, url: String, headers: Map<String, String>, body: ByteArray?): SyncResponse {
            val decoded = URLDecoder.decode(url, "UTF-8")
            val path = Regex("path=([^&]+)").find(decoded)?.groupValues?.get(1)
            return when {
                method == "PUT" && url.startsWith("https://uploader") -> {
                    val target = pendingUpload ?: return emptyResponse(400)
                    files[target] = body!!
                    emptyResponse(201)
                }
                method == "PUT" && path != null -> {
                    folders += path
                    emptyResponse(201)
                }
                method == "GET" && url.contains("/upload?") -> {
                    pendingUpload = path
                    uploads.add(path!!) // цель видна тесту уже на шаге GET
                    jsonResponse(JSONObject().put("href", "https://uploader/x").put("method", "PUT"))
                }
                method == "GET" && url.contains("/download?") -> {
                    val bytes = files[path] ?: return emptyResponse(404)
                    pendingDownload = bytes
                    jsonResponse(JSONObject().put("href", "https://downloader/x"))
                }
                method == "GET" && url.startsWith("https://downloader") ->
                    SyncResponse(200, mapOf(), pendingDownload ?: ByteArray(0))
                method == "GET" && path != null -> listingOf(path)
                method == "DELETE" && path != null -> {
                    files.remove(path); deleted += path; emptyResponse(204)
                }
                else -> error("неожиданный вызов $method $url")
            }
        }

        private fun listingOf(path: String): SyncResponse {
            val prefix = if (path.endsWith("/")) path else "$path/"
            val items = org.json.JSONArray()
            files.keys.filter { it.startsWith(prefix) && !it.removePrefix(prefix).contains("/") }
                .forEach { file ->
                    items.put(
                        JSONObject()
                            .put("name", file.removePrefix(prefix))
                            .put("path", file)
                            .put("type", "file")
                            .put("size", files.getValue(file).size.toLong())
                            .put("md5", md5Of(files.getValue(file)))
                            .put("modified", "2026-12-13T10:00:00+0000"),
                    )
                }
            return jsonResponse(JSONObject().put("_embedded", JSONObject().put("items", items)))
        }

        private fun md5Of(bytes: ByteArray) = md5(bytes)

        /** Прямая порча latest.json «другим устройством» (для теста S-8). */
        fun sabotageLatest(json: String) {
            files[SyncEngine.LATEST_PATH] = json.toByteArray(Charsets.UTF_8)
        }
    }

    private class Harness(initialMonths: List<String> = emptyList()) {
        val state = FakeDiskState()
        val kv = FakeSyncKv()
        val secrets = FakeSyncSecretStore()
        val transport = FakeDiskTransport(state::responder)
        var clock = 1_700_000_000_000L // 2023-11-14T22:13:20Z — переопределяем в тестах

        init {
            initialMonths.forEach { month ->
                state.files["app:/monthly/$month.json"] = """{"exported_at":0}""".toByteArray()
            }
        }

        fun engine(): SyncEngine {
            val oauth = YandexOAuthClient(transport, "cid", nowMs = { clock })
            val tokens = TokenRepository(kv, secrets, oauth, nowMs = { clock })
            val disk = DiskApi(
                transport,
                tokenProvider = { "tok" },
                onUnauthorized = { "tok" },
                backoffBaseMs = 1L,
                pollDelayMs = 1L,
            )
            return SyncEngine(disk, tokens, kv, nowMs = { clock }, zone = ZoneOffset.UTC)
        }
    }

    /** exported_at 2026-12-13T10:00Z. */
    private val december = 1_797_156_000_000L
    private fun jsonDecember(offsetMs: Long = 0) = Fixtures.backupJson(december + offsetMs)

    @Test
    fun `push чистого пула — ensureFolder, latest и monthly-снап`() = runTest {
        val h = Harness()
        val outcome = h.engine().push(jsonDecember())
        assertEquals(PushOutcome.Uploaded, outcome)
        assertTrue(h.state.uploads.contains(SyncEngine.LATEST_PATH))
        assertTrue("месячный снап декабря", h.state.uploads.contains("app:/monthly/2026-12.json"))
        // фиксация состояния S-8
        val jsonBytes = jsonDecember().toByteArray(Charsets.UTF_8)
        assertEquals(
            MessageDigest.getInstance("MD5").digest(jsonBytes).joinToString("") { "%02x".format(it) },
            h.kv.strings[TokenRepository.KEY_LAST_PUSH_MD5],
        )
        assertEquals(december, h.kv.longs[TokenRepository.KEY_LAST_PUSH_EXPORTED_AT])
        assertEquals("push", h.kv.strings[TokenRepository.KEY_LAST_DIRECTION])
    }

    @Test
    fun `второй push того же снимка — md5 совпадает, повторный upload`() = runTest {
        val h = Harness()
        val engine = h.engine()
        engine.push(jsonDecember())
        val uploadsBefore = h.state.uploads.size
        assertEquals(PushOutcome.Uploaded, engine.push(jsonDecember()))
        assertTrue("latest перезаписан снова", h.state.uploads.size > uploadsBefore)
    }

    @Test
    fun `чужой md5 на Диске — Conflict, upload НЕ вызывался`() = runTest {
        val h = Harness()
        val engine = h.engine()
        engine.push(jsonDecember())
        // «другое устройство» положило свою копию
        h.state.sabotageLatest(Fixtures.backupJson(december + 5_000))
        val uploadsBefore = h.state.uploads.toList()

        val outcome = engine.push(jsonDecember(offsetMs = 9_000))
        assertTrue(outcome is PushOutcome.Conflict)
        assertEquals(uploadsBefore, h.state.uploads)
        assertEquals(
            h.kv.strings[TokenRepository.KEY_LAST_PUSH_MD5],
            (outcome as PushOutcome.Conflict).localKnownMd5,
        )
    }

    @Test
    fun `из конфликта — forceOverwrite («Выгрузить своё») выгружает`() = runTest {
        val h = Harness()
        val engine = h.engine()
        engine.push(jsonDecember())
        h.state.sabotageLatest(Fixtures.backupJson(december + 5_000))
        val mine = jsonDecember(offsetMs = 9_000)
        assertEquals(PushOutcome.Uploaded, engine.push(mine, forceOverwrite = true))
        assertEquals(
            mine.toByteArray(Charsets.UTF_8).toList(),
            h.state.files.getValue(SyncEngine.LATEST_PATH).toList(),
        )
    }

    @Test
    fun `первый push декабря пишет monthly-2026-12 ровно один раз`() = runTest {
        val h = Harness()
        val engine = h.engine()
        engine.push(jsonDecember())
        engine.push(jsonDecember(offsetMs = 1_000)) // тот же месяц — снап не трогаем
        assertEquals(1, h.state.uploads.count { it == "app:/monthly/2026-12.json" })
    }

    @Test
    fun `13-й снап — удаление самого старого (ротация 12, §6)`() = runTest {
        val months = (1..12).map { month -> "2025-%02d".format(month) }
        val h = Harness(initialMonths = months)
        h.engine().push(jsonDecember()) // 2026-12 — тринадцатый
        assertEquals(listOf("app:/monthly/2025-01.json"), h.state.deleted)
        assertTrue(h.state.files.containsKey("app:/monthly/2025-12.json"))
        assertTrue(h.state.files.containsKey("app:/monthly/2026-12.json"))
    }

    @Test
    fun `планPull — exported_at парсится, remoteNewerThanLocal по последней выгрузке`() = runTest {
        val h = Harness()
        val engine = h.engine()
        // Диск: копия свежее последней выгрузки
        h.state.files[SyncEngine.LATEST_PATH] = jsonDecember(offsetMs = 50_000).toByteArray()
        h.kv.putLong(TokenRepository.KEY_LAST_PUSH_EXPORTED_AT, december)
        val plan = engine.planPull()
        assertEquals(december + 50_000, plan.remoteExportedAtMs)
        assertTrue(plan.remoteNewerThanLocal)
        assertFalse("planPull не импортирует и не пишет last_sync (§2.4)",
            h.kv.longs.containsKey(TokenRepository.KEY_LAST_SYNC_AT))

        // копия старее последней выгрузки — флаг false (панель даст warn-плашку)
        h.kv.putLong(TokenRepository.KEY_LAST_PUSH_EXPORTED_AT, december + 100_000)
        assertFalse(engine.planPull().remoteNewerThanLocal)
    }

    @Test
    fun `recordPulled обновляет last-sync-at и направление`() = runTest {
        val h = Harness()
        h.clock = december
        h.engine().recordPulled(jsonDecember())
        assertEquals(december, h.kv.longs[TokenRepository.KEY_LAST_SYNC_AT])
        assertEquals("pull", h.kv.strings[TokenRepository.KEY_LAST_DIRECTION])
    }

    @Test
    fun `lastLocalSnapshot — exportedAt и md5 последней выгрузки`() = runTest {
        val h = Harness()
        assertEquals(0L to null, h.engine().lastLocalSnapshot())
        h.engine().push(jsonDecember())
        val (exportedAt, md5) = h.engine().lastLocalSnapshot()
        assertEquals(december, exportedAt)
        assertEquals(h.kv.strings[TokenRepository.KEY_LAST_PUSH_MD5], md5)
    }
}
