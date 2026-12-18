package ru.myfit.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ClientIdStore (правка 18.12): шифр в KV, чистого текста нет; пустой ввод —
 * сброс; битый шифр → null (не падаем). Фейки — общие для модуля (§9).
 */
class ClientIdStoreTest {

    private class B64Secrets : SyncSecretStore {
        override fun encode(plaintext: String): String? =
            "enc:v1:" + java.util.Base64.getEncoder()
                .encodeToString(plaintext.toByteArray(Charsets.UTF_8))

        override fun decode(stored: String): String? {
            if (!stored.startsWith("enc:v1:")) return null
            return runCatching {
                String(java.util.Base64.getDecoder().decode(stored.removePrefix("enc:v1:")),
                    Charsets.UTF_8)
            }.getOrNull()
        }

        override fun mask(plaintext: String): String = "…" + plaintext.takeLast(4)
    }

    private fun store() = ClientIdStore(FakeSyncKv(), B64Secrets())

    @Test
    fun `save read mask roundtrip`() {
        val s = store()
        assertTrue(s.setClientId("  cid-1234567890  "))
        assertEquals("cid-1234567890", s.clientId())
        assertEquals("…7890", s.masked())
    }

    @Test
    fun `empty input clears`() {
        val s = store()
        s.setClientId("cid-a")
        assertTrue(s.setClientId("   "))
        assertNull(s.clientId())
        assertNull(s.masked())
    }

    @Test
    fun `corrupt value decodes to null without crash`() {
        val kv = FakeSyncKv()
        kv.putString("yd_client_id_cipher", "не-шифр-вовсе")
        val s = ClientIdStore(kv, B64Secrets())
        assertNull(s.clientId())
        assertFalse(s.masked() != null)
    }
}
