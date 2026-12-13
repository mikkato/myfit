package ru.myfit.sync

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * TokenRepository (§9): шифр `enc:v1:` в хранилище и plaintext нигде; refresh
 * ровно при `expires_at - now < 24ч` (фейк nowMs); ротация refresh; null-decode
 * не затирает шифр (урок P1-2); logout снимает токены, device остаётся.
 */
class TokenRepositoryTest {

    private val now = 1_700_000_000_000L
    private val day = 24L * 60L * 60L * 1000L

    private class Harness(
        var clock: Long = 1_700_000_000_000L,
        var refreshFails: Boolean = false,
    ) {
        val kv = FakeSyncKv()
        val secrets = FakeSyncSecretStore()
        val transport = FakeDiskTransport { _, _, _, _ ->
            if (refreshFails) {
                jsonResponse("""{"error":"invalid_grant"}""", status = 400)
            } else {
                jsonResponse(Fixtures.token("at-new", "rt-new", expiresInSec = 90 * 24 * 3600))
            }
        }
        val oauth = YandexOAuthClient(transport, "cid", nowMs = { clock })
        val repo = TokenRepository(kv, secrets, oauth, nowMs = { clock })
    }

    private fun Harness.seed(access: String, refresh: String, expiresInMs: Long) {
        repo.saveTokens(TokenBundle(access, refresh, clock + expiresInMs))
    }

    @Test
    fun `токены лежат шифром enc-v1, plaintext не светится ни в одном ключе`() {
        val h = Harness()
        h.seed("secret-access", "secret-refresh", expiresInMs = 10 * day)
        val accessCipher = h.kv.strings.getValue(TokenRepository.KEY_ACCESS_CIPHER)
        val refreshCipher = h.kv.strings.getValue(TokenRepository.KEY_REFRESH_CIPHER)
        assertTrue(accessCipher.startsWith("enc:v1:"))
        assertTrue(refreshCipher.startsWith("enc:v1:"))
        (h.kv.strings.values + h.kv.strings.keys).forEach { stored ->
            assertFalse("plaintext в $stored", stored.contains("secret-access"))
            assertFalse("plaintext в $stored", stored.contains("secret-refresh"))
        }
        assertEquals("secret-access", h.secrets.decode(accessCipher))
    }

    @Test
    fun `refresh срабатывает ровно при expires-at minus now меньше 24ч`() = runTest {
        // 24ч + 1 мс запаса — ещё живо, сети нет
        val fresh = Harness()
        fresh.seed("at", "rt", expiresInMs = day + 60_000L)
        assertEquals("at", fresh.repo.ensureFreshToken())
        assertEquals(0, fresh.transport.calls.size)

        // меньше 24 ч до истечения → refresh и сохранение НОВОЙ пары
        val expiring = Harness()
        expiring.seed("at", "rt", expiresInMs = day - 60_000L)
        assertEquals("at-new", expiring.repo.ensureFreshToken())
        assertEquals(1, expiring.transport.calls.size)
        assertEquals("at-new", expiring.secrets.decode(expiring.kv.strings.getValue(TokenRepository.KEY_ACCESS_CIPHER)))
        // Новый refresh ПЕРЕЗАПИСАЛ старый (ротация, research §1.7)
        assertEquals("rt-new", expiring.secrets.decode(expiring.kv.strings.getValue(TokenRepository.KEY_REFRESH_CIPHER)))
        assertEquals(
            fresh.clock + 90 * 24 * 3600_000L,
            expiring.kv.longs.getValue(TokenRepository.KEY_EXPIRES_AT),
        )
    }

    @Test
    fun `decode-fail не затирает шифр и не выдаёт пустой токен (P1-2)`(): Unit = runTest {
        val h = Harness()
        h.seed("at", "rt", expiresInMs = 100 * day) // запас есть, но decode сломан
        h.secrets.decodeFails = true
        // ensureFreshToken не может прочитать refresh → «повторный вход», шифры целы
        assertThrows(SyncAuthException::class.java) {
            kotlinx.coroutines.runBlocking { h.repo.ensureFreshToken() }
        }
        assertNotNull(h.kv.strings[TokenRepository.KEY_ACCESS_CIPHER])
        assertNotNull(h.kv.strings[TokenRepository.KEY_REFRESH_CIPHER])
        // isAuthorized при бое decode — да; при бое decode — «нет токена», но не crash
        h.secrets.decodeFails = false
        assertTrue(h.repo.isAuthorized())
        h.secrets.decodeFails = true
        assertFalse(h.repo.isAuthorized())
    }

    @Test
    fun `отказ refresh чистит access, держит refresh, русская фраза (план Б R7)`() = runTest {
        val h = Harness(refreshFails = true)
        h.seed("at", "rt", expiresInMs = day - 60_000L) // < 24ч → нужен refresh
        val error = assertThrows(SyncAuthException::class.java) {
            kotlinx.coroutines.runBlocking { h.repo.ensureFreshToken() }
        }
        assertTrue(error.message!!.contains("повторный вход"))
        assertNull(h.kv.strings[TokenRepository.KEY_ACCESS_CIPHER])
        assertNotNull("refresh-шифр сохранён — разберёмся при повторном входе",
            h.kv.strings[TokenRepository.KEY_REFRESH_CIPHER])
    }

    @Test
    fun `ensureDevice идемпотентен, logout снимает токены, device остаётся (S-10)`() {
        val h = Harness()
        val device = h.repo.ensureDevice()
        assertTrue(Regex("[0-9a-f-]{36}").matches(device))
        assertEquals(device, h.repo.ensureDevice())
        h.repo.setDeviceName("Пиксель 7")
        h.seed("at", "rt", expiresInMs = 10 * day)
        h.kv.putString(TokenRepository.KEY_LAST_PUSH_MD5, "md5")
        h.kv.putString(TokenRepository.KEY_PKCE_STATE, "state")

        h.repo.logout()

        assertNull(h.kv.strings[TokenRepository.KEY_ACCESS_CIPHER])
        assertNull(h.kv.strings[TokenRepository.KEY_REFRESH_CIPHER])
        assertFalse(h.kv.longs.containsKey(TokenRepository.KEY_EXPIRES_AT))
        assertFalse(h.kv.strings.containsKey(TokenRepository.KEY_LAST_PUSH_MD5))
        assertFalse(h.kv.strings.containsKey(TokenRepository.KEY_PKCE_STATE))
        // device_id/device_name переиспользуются при следующем входе (§4)
        assertEquals(device, h.repo.deviceId())
        assertEquals("Пиксель 7", h.repo.deviceName())
        assertFalse(h.repo.isAuthorized())
    }

    @Test
    fun `pkce-страховка сохраняется и читается`() {
        val h = Harness()
        assertNull(h.repo.pkcePending())
        val pending = PkcePending("v-1", "s-1", startedAtMs = h.clock)
        h.repo.savePkcePending(pending)
        assertEquals(pending, h.repo.pkcePending())
        h.repo.clearPkcePending()
        assertNull(h.repo.pkcePending())
    }
}
