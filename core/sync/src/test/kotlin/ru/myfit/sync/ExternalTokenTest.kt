package ru.myfit.sync

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Вставленный вручную токен (правка владельца 19.12 «подключаюсь по
 * сохранённому токену», требование «не вводить без теста»):
 * TokenRepository.saveExternalToken / isAuthorized / ensureFreshToken без
 * сети, совместимость с OAuth-графом, logout; DiskApi.probeToken — боевая
 * проверка вставленного токена по кодам ответов cloud-api. Фейки — общие §9.
 */
class ExternalTokenTest {

    private fun repo() = TokenRepository(
        FakeSyncKv(), FakeSyncSecretStore(),
        YandexOAuthClient(FakeDiskTransport { _, _, _, _ -> jsonResponse("{}", 500) }, "cid"),
    )

    @Test
    fun `saveExternalToken делает авторизованным без refresh и без сети`() = runTest {
        val r = repo()
        assertFalse(r.isAuthorized())
        r.saveExternalToken("  tok-pasted  ")
        assertTrue(r.isAuthorized())
        assertTrue(r.isExternalToken())
        // ensureFreshToken обязан вернуть вставку, НЕ дёргая oauth-транспорт
        // (фейк выше ответил бы 500 → SyncAuthException).
        assertEquals("tok-pasted", r.ensureFreshToken())
    }

    @Test
    fun `вставка чистит refresh-слой и не отдаёт plaintext в kv`() {
        val kv = FakeSyncKv()
        val secrets = FakeSyncSecretStore()
        val r = TokenRepository(kv, secrets,
            YandexOAuthClient(FakeDiskTransport { _, _, _, _ -> jsonResponse("{}", 500) }, "cid"))
        r.saveTokens(TokenBundle("at-oauth", "rt-oauth", expiresAtMs = Long.MAX_VALUE))
        r.saveExternalToken("tok-pasted")
        assertFalse(kv.strings.containsKey(TokenRepository.KEY_REFRESH_CIPHER))
        assertFalse(kv.strings.values.any { it.contains("tok-pasted") })
        // Следующий OAuth-обмен (saveTokens) снимает external-флаг.
        r.saveTokens(TokenBundle("at-2", "rt-2", Long.MAX_VALUE))
        assertFalse(r.isExternalToken())
    }

    @Test
    fun `logout снимает и external-токен`() = runTest {
        val r = repo()
        r.saveExternalToken("tok-x")
        r.logout()
        assertFalse(r.isAuthorized())
        assertFalse(r.isExternalToken())
    }

    @Test
    fun `probeToken принимает 200 и 404 и различает 401-403-5xx`() = runTest {
        suspend fun probe(status: Int) = DiskApi.probeToken(
            FakeDiskTransport { _, _, _, _ -> emptyResponse(status) },
            "tok",
        )
        assertNull("папка есть — токен живой", probe(200))
        assertNull("папки ещё нет — токен всё равно живой", probe(404))
        assertTrue(probe(401)!!.contains("не принял"))
        assertTrue(probe(403)!!.contains("не подходит"))
        assertTrue(probe(503)!!.contains("позже"))
    }

    @Test
    fun `probeToken шлёт OAuth-заголовок сtrimmed токеном на resources app`() = runTest {
        val transport = FakeDiskTransport { _, _, _, _ -> emptyResponse(200) }
        assertNull(DiskApi.probeToken(transport, "  tok-1  "))
        val call = transport.calls.single()
        assertEquals("GET", call.method)
        assertTrue(call.url.startsWith("https://cloud-api.yandex.net/v1/disk/resources?path=app"))
        assertEquals("OAuth tok-1", call.headers["Authorization"])
    }
}
