package ru.myfit.health.huawei

import org.json.JSONObject
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * Пара токенов личного облака Huawei + абсолютные моменты истечения (epoch ms).
 * `sessionHost` запоминается с момента входа: ротация ходит на тот же
 * контроллер, что выдал пару (GRS-группа аккаунта).
 */
data class HuaweiTokens(
    val accessToken: String,
    val refreshToken: String,
    val expiresAtMs: Long,
    val refreshExpiresAtMs: Long,
    val uid: String?,
    val siteId: Long?,
    val sessionHost: String,
) {
    val refreshDead: Boolean
        get() = refreshExpiresAtMs > 0 && System.currentTimeMillis() > refreshExpiresAtMs

    /** Ротируем заранее (slack 2 мин) или уже просрочен. */
    fun needsRotation(nowMs: Long): Boolean =
        refreshToken.isNotBlank() &&
            (refreshExpiresAtMs in 1..nowMs || nowMs > expiresAtMs - HuaweiConst.TOKEN_SLACK_MS)
}

/** PKCE-страховка одного запуска авторизации (переживает смерть процесса через KV). */
data class HuaweiPending(val codeVerifier: String, val state: String, val startedAtMs: Long)

/**
 * PKCE RFC 7636 (S256) — тот же чистый JDK-код, что Pkce в :core:sync
 * (state у Huawei короткий: 8 hex, как делает эталонный клиент).
 */
object HuaweiPkce {
    private const val UNRESERVED =
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"
    private val random = SecureRandom()

    fun newCodeVerifier(): String =
        String(CharArray(64) { UNRESERVED[random.nextInt(UNRESERVED.length)] })

    fun codeChallenge(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(verifier.toByteArray(Charsets.US_ASCII))
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
    }

    fun newState(): String {
        val bytes = ByteArray(4)
        random.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }
}

/**
 * OAuth + выдача токенов личного облака Huawei Health (эталон — спайк
 * ~/hw-re/spike/hwlib/client.py, проверен живьём на RU-аккаунте).
 *
 * Особенность протокола: redirect_uri «hms://redirect_url» — единственный,
 * зарегистрированный для клиента 10414141. Браузер/WebView на нём падает
 * («нет обработчика схемы»), но URL редиректа читается из shouldOverrideUrlLoading,
 * где мы и забираем code. state сверяется, PKCE S256 приложен (Huawei его
 * принимает, но НЕ требует — без verifier обмен тоже проходит; держим для
 * строгости и страховки возврата).
 */
class HuaweiAuthClient(
    private val transport: HuaweiTransport,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {

    /** Страница входа/согласия для WebView. */
    fun buildAuthUrl(pending: HuaweiPending): String =
        HuaweiConst.OAUTH_AUTHORIZE +
            "?client_id=" + enc(HuaweiConst.HMS_APP_ID) +
            "&response_type=code" +
            "&access_type=offline" +
            "&display=touch" +
            "&scope=" + enc(HuaweiConst.SCOPES) +
            "&redirect_uri=" + enc(HuaweiConst.REDIRECT_URI) +
            "&state=" + enc(pending.state) +
            "&code_challenge=" + enc(HuaweiPkce.codeChallenge(pending.codeVerifier)) +
            "&code_challenge_method=S256" +
            "&lang=ru" +
            "&prompt=consent"

    /**
     * Code из URL редиректа (`hms://redirect_url?code=...&state=...`); null —
     * это не редирект возврата или state не совпал (защита от подмены).
     */
    fun codeFromRedirect(redirectUrl: String, expectedState: String): String? {
        if (!redirectUrl.startsWith(HuaweiConst.REDIRECT_URI)) return null
        val query = redirectUrl.substringAfter('?', "")
        val params = query.split('&').mapNotNull { pair ->
            pair.substringBefore('=').let { k ->
                k to java.net.URLDecoder.decode(pair.substringAfter('=', ""), "UTF-8")
            }
        }.toMap()
        if (params["state"] != expectedState) return null
        return params["code"]?.takeIf { it.isNotBlank() }
    }

    /**
     * Обмен одноразового code на пару токенов (POST obtain, тело
     * {authorizationCode, appId}). Ответ несёт uid/siteId — они становятся
     * x-huid/siteId всех data-запросов. 20010004 при сохранённом uid — ретрай
     * без x-huid (uid мог остаться от прежнего входа); при обмене uid нет.
     */
    suspend fun exchangeCode(code: String, sessionHost: String): HuaweiTokens {
        val body = JSONObject()
            .put("authorizationCode", code)
            .put("appId", HuaweiConst.HMS_APP_ID)
            .toString()
        val response = transport.post(
            "$sessionHost${HuaweiConst.OBTAIN_PATH}", sessionHeaders(null), body,
        )
        val json = parseJson(response, "Не удалось завершить вход в Huawei Health")
        ensureOk(json, "Не удалось завершить вход в Huawei Health")
        return applyTokenAnswer(json, null, null, sessionHost, nowMs())
    }

    /**
     * Ротация access-токена (POST refresh). Живой спайк показал: refresh
     * возвращается ТОТ ЖЕ — срок его 180 суток считается от входа и не
     * сдвигается; новый accessTokenExpireTime — epoch-миллисекунды (строка тоже
     * может быть числом).
     */
    suspend fun refresh(tokens: HuaweiTokens): HuaweiTokens {
        if (tokens.refreshDead) {
            throw HuaweiAuthException("Сессия Huawei истекла — нужен повторный вход")
        }
        val body = JSONObject()
            .put("refreshToken", tokens.refreshToken)
            .put("appId", HuaweiConst.HMS_APP_ID)
            .toString()
        var response = transport.post(
            "${tokens.sessionHost}${HuaweiConst.REFRESH_PATH}",
            sessionHeaders(tokens.uid), body,
        )
        var json = parseJson(response, "Не удалось продлить сессию Huawei")
        if (resultCode(json) == HuaweiConst.BAD_HUID_CODE.toLong() && tokens.uid != null) {
            // x-huid от прежнего входа — повторяем без него и забываем uid.
            response = transport.post(
                "${tokens.sessionHost}${HuaweiConst.REFRESH_PATH}",
                sessionHeaders(null), body,
            )
            json = parseJson(response, "Не удалось продлить сессию Huawei")
            return applyTokenAnswer(json, null, tokens.siteId, tokens.sessionHost, nowMs())
        }
        ensureOk(json, "Не удалось продлить сессию Huawei")
        return applyTokenAnswer(json, tokens.uid, tokens.siteId, tokens.sessionHost, nowMs())
    }

    // ── внутреннее ───────────────────────────────────────────────────────────

    /** Заголовки session-эндпоинтов (ThirdPartyHttpUtils.getHeader). */
    private fun sessionHeaders(uid: String?): Map<String, String> = buildMap {
        put("x-ts", nowMs().toString())
        put("x-version", HuaweiConst.APP_VERSION)
        if (!uid.isNullOrBlank()) put("x-huid", uid)
    }

    private fun applyTokenAnswer(
        json: JSONObject,
        uid: String?,
        siteId: Long?,
        sessionHost: String,
        nowMs: Long,
    ): HuaweiTokens {
        val access = json.optString("accessToken").takeIf { it.isNotBlank() }
            ?: throw HuaweiAuthException("Huawei не выдал токен — повторите вход")
        val refresh = json.optString("refreshToken").takeIf { it.isNotBlank() }
            ?: throw HuaweiAuthException("Huawei не выдал refresh-токен — повторите вход")
        val expireMs = json.optLongOr("accessTokenExpireTime", 0L)
        return HuaweiTokens(
            accessToken = access,
            refreshToken = refresh,
            expiresAtMs = if (expireMs > 0) expireMs else nowMs + 30 * 60_000,
            refreshExpiresAtMs = nowMs + HuaweiConst.REFRESH_TTL_MS,
            uid = json.optString("uid").takeIf { it.isNotBlank() } ?: uid,
            siteId = if (json.has("siteId")) json.optLongOr("siteId", 0L) else siteId,
            sessionHost = sessionHost,
        )
    }

    private fun parseJson(response: HuaweiResponse, fallback: String): JSONObject =
        runCatching { JSONObject(response.body) }.getOrNull()
            ?: throw HuaweiAuthException("$fallback (ответ облака не разобран)")

    internal companion object {
        /** resultCode/resultCodeDesc в любом из облачных форматов ответа. */
        fun resultCode(json: JSONObject): Long? {
            for (key in arrayOf("resultCode", "code", "retCode")) {
                if (json.has(key) && !json.isNull(key)) {
                    return json.optLongOr(key, 0L)
                }
            }
            return null
        }

        fun resultDesc(json: JSONObject): String {
            for (key in arrayOf("resultDesc", "errorMsg", "message", "errorDesc")) {
                json.optString(key).takeIf { it.isNotBlank() }?.let { return it }
            }
            return ""
        }

        fun ensureOk(json: JSONObject, fallback: String) {
            val code = resultCode(json) ?: return
            if (code == 0L) return
            val desc = resultDesc(json)
            if (code in HuaweiConst.FATAL_CODES) {
                throw HuaweiAuthException(
                    "$fallback: требуется повторный вход" +
                        (if (desc.isNotBlank()) " ($desc)" else ""),
                )
            }
            throw HuaweiCloudException("$fallback (код $code${if (desc.isNotBlank()) ": $desc" else ""})")
        }

        fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

        /** Поле может прийти строкой ("1796...") или числом — приводим к Long. */
        fun JSONObject.optLongOr(key: String, default: Long): Long {
            val raw = opt(key) ?: return default
            return when (raw) {
                is Number -> raw.toLong()
                is String -> raw.trim().toLongOrNull() ?: default
                else -> default
            }
        }
    }
}
