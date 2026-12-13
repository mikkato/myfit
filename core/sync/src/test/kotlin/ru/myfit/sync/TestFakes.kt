package ru.myfit.sync

import org.json.JSONObject

/**
 * Общие фейки §9 (по образцу FakeTransport McpClientProtocolTest.kt:18 и
 * FakeSecretStore McpRepositoryTest.kt:43): транспорт-лямбда пишет вызовы и
 * отвечает фикстурами cloud-api/OAuth; SyncKv — Map; SecretStore — java.util.Base64
 * с префиксом `enc:v1:`. Ни одного реального сокета.
 */

/** Записывает каждый вызов; responder решает ответ по (method, url). */
class FakeDiskTransport(
    val responder: (method: String, url: String, headers: Map<String, String>, body: ByteArray?) -> SyncResponse,
) : DiskTransport {

    data class Call(
        val method: String,
        val url: String,
        val headers: Map<String, String>,
        val body: ByteArray?,
    ) {
        fun bodyText(): String = body?.toString(Charsets.UTF_8) ?: ""
    }

    val calls = mutableListOf<Call>()

    override suspend fun request(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: ByteArray?,
    ): SyncResponse {
        calls += Call(method, url, headers, body)
        return responder(method, url, headers, body)
    }

    fun urls(): List<String> = calls.map { "${it.method} ${it.url}" }
}

fun jsonResponse(json: JSONObject, status: Int = 200): SyncResponse =
    SyncResponse(status, mapOf("Content-Type" to "application/json"), json.toString().toByteArray())

fun jsonResponse(raw: String, status: Int = 200): SyncResponse =
    SyncResponse(status, mapOf("Content-Type" to "application/json"), raw.toByteArray())

fun emptyResponse(status: Int): SyncResponse = SyncResponse(status, mapOf(), ByteArray(0))

/** Map-двойник SyncKv (SettingsKv). */
class FakeSyncKv : SyncKv {
    val strings = mutableMapOf<String, String>()
    val longs = mutableMapOf<String, Long>()

    override fun getString(key: String, default: String?): String? = strings[key] ?: default
    override fun putString(key: String, value: String?) {
        if (value == null) strings.remove(key) else strings[key] = value
    }

    override fun getLong(key: String, default: Long): Long = longs[key] ?: default
    override fun putLong(key: String, value: Long) {
        longs[key] = value
    }

    override fun remove(key: String) {
        strings.remove(key)
        longs.remove(key)
    }
}

/** Фейк SecretCipher: `enc:v1:` + base64 (java.util); decodeFails — сбой Keystore (P1-2). */
class FakeSyncSecretStore(
    var encodeFails: Boolean = false,
    var decodeFails: Boolean = false,
) : SyncSecretStore {

    override fun encode(plaintext: String): String? {
        if (encodeFails) return null
        return "enc:v1:" + java.util.Base64.getEncoder()
            .encodeToString(plaintext.toByteArray(Charsets.UTF_8))
    }

    override fun decode(stored: String): String? {
        if (!stored.startsWith("enc:v1:")) return stored
        if (decodeFails) return null
        return runCatching {
            String(java.util.Base64.getDecoder().decode(stored.removePrefix("enc:v1:")), Charsets.UTF_8)
        }.getOrNull()
    }

    override fun mask(plaintext: String): String =
        if (plaintext.length <= 4) "…" else plaintext.take(4) + "…"
}

/** Фикстуры cloud-api/OAuth (формы — research §2). */
object Fixtures {

    fun file(name: String, md5: String?, size: Long = 10L) = JSONObject()
        .put("name", name)
        .put("path", "app:/$name")
        .put("type", "file")
        .put("size", size)
        .apply { if (md5 != null) put("md5", md5) }
        .put("modified", "2026-12-13T10:00:00+0000")

    fun folder(name: String, path: String) = JSONObject()
        .put("name", name)
        .put("path", path)
        .put("type", "dir")
        .put("size", 0L)

    fun listing(vararg items: JSONObject) = JSONObject().put(
        "_embedded", JSONObject().put("items", org.json.JSONArray(items.toList())),
    )

    fun token(access: String, refresh: String, expiresInSec: Long = 3600) = JSONObject()
        .put("access_token", access)
        .put("refresh_token", refresh)
        .put("token_type", "bearer")
        .put("expires_in", expiresInSec)

    fun backupJson(exportedAtMs: Long) =
        """{"format":"myfit-backup","version":1,"exported_at":$exportedAtMs,"profiles":[]}"""
}
