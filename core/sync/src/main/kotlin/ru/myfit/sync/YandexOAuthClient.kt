package ru.myfit.sync

import org.json.JSONObject
import java.net.URLEncoder

/**
 * Пара токенов + абсолютный момент истечения access-токена (epoch ms).
 * `expiresAtMs = now + expires_in*1000` на момент ответа (§2.2).
 */
data class TokenBundle(
    val accessToken: String,
    val refreshToken: String,
    val expiresAtMs: Long,
)

/** PKCE-параметры одного запуска авторизации (память + страховка в SyncKv, §4). */
data class PkcePending(val codeVerifier: String, val state: String, val startedAtMs: Long)

/**
 * OAuth публичного клиента Яндекса: authorization code + PKCE без client_secret
 * (research §1). form-urlencoded собирается вручную (паттерн проекта), JSON —
 * org.json. Транспорт — общий [DiskTransport] (host-тесты подставляют фейк).
 */
/**
 * Клиент Яндекса. clientId — поставщик, а не константа (правка 18.12): значение
 * может прийти из настроек приложения (ввёл свой OAuth-клиент), иначе —
 * BuildConfig.YANDEX_CLIENT_ID (§3). Провайдер дёргается на каждый запрос,
 * поэтому смена клиента в UI действует сразу.
 */
class YandexOAuthClient(
    private val transport: DiskTransport,
    private val clientId: () -> String,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    constructor(transport: DiskTransport, clientId: String,
                nowMs: () -> Long = System::currentTimeMillis) :
        this(transport, { clientId }, nowMs)

    /** GET https://oauth.yandex.ru/authorize — открывается ACTION_VIEW (S-2). */
    fun buildAuthUrl(pending: PkcePending, deviceId: String, deviceName: String): String =
        "$AUTHORIZE_URL?response_type=code" +
            "&client_id=" + enc(clientId()) +
            "&redirect_uri=" + enc(REDIRECT_URI) +
            "&state=" + enc(pending.state) +
            "&code_challenge=" + enc(Pkce.codeChallenge(pending.codeVerifier)) +
            "&code_challenge_method=S256" +
            "&device_id=" + enc(deviceId) +
            "&device_name=" + enc(deviceName)

    /**
     * POST /token, grant_type=authorization_code + code_verifier (секрета в теле
     * нет — PKCE-ослабление, research §1). Ошибки — [SyncAuthException] (русская
     * фраза; unauthorized_client и пр. — research §7 R1/R2).
     */
    suspend fun exchangeCode(code: String, codeVerifier: String): TokenBundle {
        val response = transport.request(
            method = "POST",
            url = TOKEN_URL,
            headers = FORM_HEADERS,
            body = formBody(
                "grant_type" to "authorization_code",
                "code" to code,
                "client_id" to clientId(),
                "code_verifier" to codeVerifier,
            ),
        )
        return parseTokenResponse(response, "Не удалось завершить вход в Yandex.Disk")
    }

    /**
     * grant_type=refresh_token; возвращает НОВУЮ пару (ротация: старый refresh
     * аннулируется выдачей — research §1.7). Отказ → SyncAuthException:
     * панель показывает «требуется повторный вход» (план Б R7, S-9).
     */
    suspend fun refresh(refreshToken: String): TokenBundle {
        val response = transport.request(
            method = "POST",
            url = TOKEN_URL,
            headers = FORM_HEADERS,
            body = formBody(
                "grant_type" to "refresh_token",
                "refresh_token" to refreshToken,
                "client_id" to clientId(),
            ),
        )
        return parseTokenResponse(response, "Сессия Яндекса истекла — нужен повторный вход")
    }

    /**
     * POST /revoke_token; false при ЛЮБОМ отказе (R4: revoke публичным клиентом
     * может не пройти) — исключений не бросает, вызывающий глушит (S-10).
     */
    suspend fun revoke(accessToken: String): Boolean {
        val response = runCatching {
            transport.request(
                method = "POST",
                url = REVOKE_URL,
                headers = FORM_HEADERS,
                body = formBody(
                    "access_token" to accessToken,
                    "client_id" to clientId(),
                ),
            )
        }.getOrNull()
        return response?.isSuccess == true
    }

    // ── внутреннее ───────────────────────────────────────────────────────────

    private fun parseTokenResponse(
        response: SyncResponse,
        fallback: String,
    ): TokenBundle {
        if (!response.isSuccess) {
            throw SyncAuthException(
                SyncJson.errorMessage(response.text(), fallback),
            )
        }
        val json = runCatching { JSONObject(response.text()) }.getOrNull()
            ?: throw SyncAuthException("$fallback (некорректный ответ Яндекса)")
        return SyncJson.tokenBundle(json, nowMs())
    }

    private fun formBody(vararg fields: Pair<String, String>): ByteArray =
        fields.joinToString("&") { (name, value) -> "${enc(name)}=${enc(value)}" }
            .toByteArray(Charsets.UTF_8)

    private fun enc(value: String): String =
        URLEncoder.encode(value, "UTF-8")

    companion object {
        const val AUTHORIZE_URL = "https://oauth.yandex.ru/authorize"
        const val TOKEN_URL = "https://oauth.yandex.ru/token"
        const val REVOKE_URL = "https://oauth.yandex.ru/revoke_token"
        const val VERIFICATION_CODE_URL = "https://oauth.yandex.ru/verification_code"
        const val REDIRECT_URI = "myfit://oauth"

        private val FORM_HEADERS = mapOf(
            "Content-Type" to "application/x-www-form-urlencoded",
            "Accept" to "application/json",
        )
    }
}
