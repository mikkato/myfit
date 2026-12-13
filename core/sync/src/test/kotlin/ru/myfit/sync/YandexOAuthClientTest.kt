package ru.myfit.sync

import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder

/**
 * OAuth-клиент против fake-транспорта (§9): сборка authorize-URL, обмен кода
 * c code_verifier без client_secret, ротация refresh, ошибки по-русски,
 * revoke без исключений.
 */
class YandexOAuthClientTest {

    private val clientId = "test-client-id"
    private val pending = PkcePending(
        codeVerifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk",
        state = "0123456789abcdef0123456789abcdef",
        startedAtMs = 1_000L,
    )

    private fun client(
        responder: (method: String, url: String, headers: Map<String, String>, body: ByteArray?) -> SyncResponse,
    ): Pair<YandexOAuthClient, FakeDiskTransport> {
        val transport = FakeDiskTransport(responder)
        return YandexOAuthClient(transport, clientId, nowMs = { 1_700_000_000_000L }) to transport
    }

    @Test
    fun `buildAuthUrl — все параметры и URL-кодирование redirect_uri`() {
        val (oauth, _) = client { _, _, _, _ -> emptyResponse(200) }
        val url = oauth.buildAuthUrl(pending, "device-uuid", "Пиксель 7")
        assertTrue(url.startsWith("https://oauth.yandex.ru/authorize?"))
        assertTrue(url.contains("response_type=code"))
        assertTrue(url.contains("client_id=$clientId"))
        // myfit://oauth → myfit%3A%2F%2Foauth
        assertTrue(url.contains("redirect_uri=myfit%3A%2F%2Foauth"))
        assertTrue(url.contains("state=${pending.state}"))
        assertTrue(url.contains("code_challenge=E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"))
        assertTrue(url.contains("code_challenge_method=S256"))
        assertTrue(url.contains("device_id=device-uuid"))
        // кириллица в device_name закодирована
        assertFalse(url.contains("Пиксель"))
        val decoded = URLDecoder.decode(url, "UTF-8")
        assertTrue(decoded.contains("device_name=Пиксель 7"))
    }

    @Test
    fun `exchangeCode — form-urlencoded с code_verifier и без client_secret`() = runTest {
        val (oauth, transport) = client { _, _, _, _ ->
            jsonResponse(Fixtures.token("at-1", "rt-1", expiresInSec = 3600))
        }
        val bundle = oauth.exchangeCode("код-123", "verifier-xyz")

        assertEquals(1, transport.calls.size)
        val call = transport.calls.single()
        assertEquals("POST", call.method)
        assertEquals("https://oauth.yandex.ru/token", call.url)
        assertEquals(
            "application/x-www-form-urlencoded",
            call.headers["Content-Type"],
        )
        val body = call.bodyText()
        assertTrue(body.contains("grant_type=authorization_code"))
        assertTrue(body.contains("code=%D0%BA%D0%BE%D0%B4-123"))
        assertTrue(body.contains("client_id=$clientId"))
        assertTrue(body.contains("code_verifier=verifier-xyz"))
        assertFalse("секрета публичного клиента в теле нет", body.contains("client_secret"))
        // expiresAtMs = now + expires_in*1000
        assertEquals("at-1", bundle.accessToken)
        assertEquals("rt-1", bundle.refreshToken)
        assertEquals(1_700_000_000_000L + 3_600_000L, bundle.expiresAtMs)
    }

    @Test
    fun `refresh — новая пара обеих строк (ротация)`() = runTest {
        val (oauth, transport) = client { _, _, _, _ ->
            jsonResponse(Fixtures.token("at-2", "rt-2"))
        }
        val bundle = oauth.refresh("rt-old")
        assertEquals("at-2", bundle.accessToken)
        assertEquals("rt-2", bundle.refreshToken)
        val body = transport.calls.single().bodyText()
        assertTrue(body.contains("grant_type=refresh_token"))
        assertTrue(body.contains("refresh_token=rt-old"))
        assertFalse(body.contains("client_secret"))
    }

    @Test
    fun `refresh 400 invalid_grant — SyncAuthException с русской фразой`() = runTest {
        val (oauth, _) = client { _, _, _, _ ->
            jsonResponse(
                JSONObject()
                    .put("error", "invalid_grant")
                    .put("error_description", "The refresh token is expired.")
                    .toString(),
                status = 400,
            )
        }
        val error = assertThrows(SyncAuthException::class.java) {
            kotlinx.coroutines.runBlocking { oauth.refresh("rt-dead") }
        }
        assertTrue("русская фраза: ${error.message}", error.message!!.contains("повторный вход"))
    }

    @Test
    fun `exchangeCode 401 unauthorized_client — SyncAuthException по-русски`() = runTest {
        val (oauth, _) = client { _, _, _, _ ->
            jsonResponse(
                JSONObject().put("error", "unauthorized_client").toString(),
                status = 401,
            )
        }
        val error = assertThrows(SyncAuthException::class.java) {
            kotlinx.coroutines.runBlocking { oauth.exchangeCode("c", "v") }
        }
        assertTrue(error.message!!.contains("вход"))
        assertTrue(error.message!!.contains("unauthorized_client"))
    }

    @Test
    fun `revoke — 200 true, 403 false без исключения (R4)`() = runTest {
        val (ok, okTransport) = client { _, _, _, _ -> emptyResponse(200) }
        assertTrue(ok.revoke("at-1"))
        assertEquals("https://oauth.yandex.ru/revoke_token", okTransport.calls.single().url)
        assertTrue(okTransport.calls.single().bodyText().contains("access_token=at-1"))

        val (denied, _) = client { _, _, _, _ -> emptyResponse(403) }
        assertFalse(denied.revoke("at-1"))

        val (thrower, _) = client { _, _, _, _ -> throw java.io.IOException("нет сети") }
        assertFalse("исключение транспорта не выпуск наружу", thrower.revoke("at-1"))
    }
}
