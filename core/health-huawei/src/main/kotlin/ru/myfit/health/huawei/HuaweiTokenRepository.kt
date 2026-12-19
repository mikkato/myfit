package ru.myfit.health.huawei

/**
 * Хранение токенов Huawei в [HuaweiKv] (ключи `hw_*`) + [HuaweiSecretStore]
 * (прод — SecretCipher `enc:v1:`). Plaintext живёт только в памяти; в
 * хранилище — шифр (урок P1-2: сбой decode не затирает шифр, пустой токен
 * наружу не отдаётся).
 */
class HuaweiTokenRepository(
    private val kv: HuaweiKv,
    private val secrets: HuaweiSecretStore,
) {

    fun isAuthorized(): Boolean = !decrypt(KEY_REFRESH_CIPHER).isNullOrBlank()

    /** Полная загрузка пары (null — входа нет или дешифрование село). */
    fun load(): HuaweiTokens? {
        val access = decrypt(KEY_ACCESS_CIPHER) ?: return null
        val refresh = decrypt(KEY_REFRESH_CIPHER) ?: return null
        return HuaweiTokens(
            accessToken = access,
            refreshToken = refresh,
            expiresAtMs = kv.getLong(KEY_EXPIRES_AT, 0L),
            refreshExpiresAtMs = kv.getLong(KEY_REFRESH_EXPIRES_AT, 0L),
            uid = kv.getString(KEY_UID),
            siteId = kv.getString(KEY_SITE_ID)?.toLongOrNull(),
            sessionHost = kv.getString(KEY_SESSION_HOST) ?: HuaweiConst.SESSION_HOSTS[0],
        )
    }

    /** Сохранение пары (после exchangeCode/refresh). Сбой encode бросаем — старый шифр цел. */
    fun save(tokens: HuaweiTokens) {
        store(KEY_ACCESS_CIPHER, tokens.accessToken)
        store(KEY_REFRESH_CIPHER, tokens.refreshToken)
        kv.putLong(KEY_EXPIRES_AT, tokens.expiresAtMs)
        kv.putLong(KEY_REFRESH_EXPIRES_AT, tokens.refreshExpiresAtMs)
        putOrNull(KEY_UID, tokens.uid)
        putOrNull(KEY_SITE_ID, tokens.siteId?.toString())
        kv.putString(KEY_SESSION_HOST, tokens.sessionHost)
    }

    /** PKCE-страховка возврата после смерти процесса (ключи hw_pkce_*). */
    fun savePending(pending: HuaweiPending) {
        kv.putString(KEY_PKCE_VERIFIER, pending.codeVerifier)
        kv.putString(KEY_PKCE_STATE, pending.state)
        kv.putLong(KEY_PKCE_STARTED_AT, pending.startedAtMs)
    }

    fun pending(): HuaweiPending? {
        val verifier = kv.getString(KEY_PKCE_VERIFIER) ?: return null
        val state = kv.getString(KEY_PKCE_STATE) ?: return null
        return HuaweiPending(verifier, state, kv.getLong(KEY_PKCE_STARTED_AT, 0L))
    }

    fun clearPending() {
        kv.remove(KEY_PKCE_VERIFIER)
        kv.remove(KEY_PKCE_STATE)
        kv.remove(KEY_PKCE_STARTED_AT)
    }

    /** Локальный выход: токены и pending; история импорта (`hw_last_*`) не трогаем. */
    fun logout() {
        listOf(
            KEY_ACCESS_CIPHER, KEY_REFRESH_CIPHER, KEY_EXPIRES_AT,
            KEY_REFRESH_EXPIRES_AT, KEY_UID, KEY_SITE_ID, KEY_SESSION_HOST,
        ).forEach { kv.remove(it) }
        clearPending()
    }

    // ── внутреннее ───────────────────────────────────────────────────────────

    private fun store(key: String, plaintext: String) {
        val cipher = secrets.encode(plaintext)
            ?: throw HuaweiAuthException("Не удалось сохранить токен Huawei безопасно")
        kv.putString(key, cipher)
    }

    private fun decrypt(key: String): String? {
        val stored = kv.getString(key) ?: return null
        if (stored.isBlank()) return null
        return secrets.decode(stored)
    }

    private fun putOrNull(key: String, value: String?) {
        if (value.isNullOrBlank()) kv.remove(key) else kv.putString(key, value)
    }

    companion object {
        const val KEY_ACCESS_CIPHER = "hw_access_cipher"
        const val KEY_REFRESH_CIPHER = "hw_refresh_cipher"
        const val KEY_EXPIRES_AT = "hw_expires_at"
        const val KEY_REFRESH_EXPIRES_AT = "hw_refresh_expires_at"
        const val KEY_UID = "hw_uid"
        const val KEY_SITE_ID = "hw_site_id"
        const val KEY_SESSION_HOST = "hw_session_host"
        const val KEY_PKCE_VERIFIER = "hw_pkce_verifier"
        const val KEY_PKCE_STATE = "hw_pkce_state"
        const val KEY_PKCE_STARTED_AT = "hw_pkce_started_at"
    }
}
