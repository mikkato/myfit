package ru.myfit.sync

import java.util.UUID

/**
 * Хранение токенов Яндекс OAuth в [SyncKv] (SettingsKv, ключи `yd_*`, §4) +
 * [SyncSecretStore] (прод — SecretCipher `enc:v1:`). Plaintext живёт только в
 * памяти; в хранилище — шифр. Урок донора P1-2: сбой decode НЕ затирает
 * шифротекст и НЕ отдаёт пустой токен как валидный.
 *
 * Refresh-политика (§4/S-9): access продлевается за 24 ч до истечения; Яндекс
 * ротирует refresh (старый аннулируется) — сохраняем ОБЕ новые строки
 * (research §1.7). План Б R7: отказ refresh → SyncAuthException(«повторный
 * вход») — одна ветка, панель показывает кнопку входа.
 */
class TokenRepository(
    private val kv: SyncKv,
    private val secrets: SyncSecretStore,
    private val oauth: YandexOAuthClient,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {

    /** device_id — UUID один раз на устройство (S §3); device_name пишет :app. */
    fun ensureDevice(): String {
        val existing = kv.getString(KEY_DEVICE_ID)
        if (!existing.isNullOrBlank()) return existing
        val generated = UUID.randomUUID().toString()
        kv.putString(KEY_DEVICE_ID, generated)
        return generated
    }

    fun deviceId(): String? = kv.getString(KEY_DEVICE_ID)

    fun deviceName(): String = kv.getString(KEY_DEVICE_NAME) ?: ""

    fun setDeviceName(name: String) = kv.putString(KEY_DEVICE_NAME, name)

    /**
     * Есть живой refresh-токен ИЛИ вставленный пользователем access-токен
     * (правка 19.12: «подключаюсь по сохранённому токену») → «авторизован».
     */
    fun isAuthorized(): Boolean =
        !decrypt(KEY_REFRESH_CIPHER).isNullOrBlank() || isExternalToken()

    /** Полная пара токенов в хранилище (после exchangeCode) — OAuth-режим. */
    fun saveTokens(bundle: TokenBundle) {
        storeToken(KEY_ACCESS_CIPHER, bundle.accessToken)
        storeToken(KEY_REFRESH_CIPHER, bundle.refreshToken)
        kv.putLong(KEY_EXPIRES_AT, bundle.expiresAtMs)
        kv.remove(KEY_TOKEN_SOURCE)
    }

    /**
     * Вставленный пользователем access-токен (implicit-флоу: скопировал
     * `access_token` из адресной строки). Refresh нет и не будет —
     * `ensureFreshToken` отдаёт его как есть, пока пользователь не введёт
     * другой способ входа. Хранится тем же шифром Keystore, что и OAuth-токены.
     */
    fun saveExternalToken(accessToken: String) {
        require(accessToken.isNotBlank()) { "Пустой токен" }
        storeToken(KEY_ACCESS_CIPHER, accessToken.trim())
        kv.remove(KEY_REFRESH_CIPHER)
        // «Вечный» маркер: у implicit-токена expires_in зависит от настроек
        // приложения Яндекса, точного срока мы не знаем — протухание ловим
        // боевым 401/403 от Диска.
        kv.putLong(KEY_EXPIRES_AT, Long.MAX_VALUE)
        kv.putString(KEY_TOKEN_SOURCE, SOURCE_EXTERNAL)
    }

    /** Токен вставлен вручную (не OAuth-граф)? */
    fun isExternalToken(): Boolean =
        kv.getString(KEY_TOKEN_SOURCE) == SOURCE_EXTERNAL &&
            !decrypt(KEY_ACCESS_CIPHER).isNullOrBlank()

    /**
     * Access-токен для DiskApi перед КАЖДЫМ вызовом: если `yd_expires_at - now
     * < 24 ч` → refresh() и сохранение НОВОЙ пары (ротация, research §1.7).
     * Нет токенов или отказ refresh → SyncAuthException(«повторный вход», S-9).
     */
    suspend fun ensureFreshToken(): String = ensureFreshToken(refreshOnExpiring = true)

    /**
     * Принудительный refresh после 401 от Диска (DiskApi.onUnauthorized):
     * старый refresh уже может быть аннулирован самим Яндексом — повторный
     * отказ означает «требуется повторный вход».
     */
    suspend fun forceRefresh(): String = ensureFreshToken(refreshOnExpiring = true, force = true)

    private suspend fun ensureFreshToken(
        refreshOnExpiring: Boolean,
        force: Boolean = false,
    ): String {
        val access = decrypt(KEY_ACCESS_CIPHER)
        val refresh = decrypt(KEY_REFRESH_CIPHER)
        // Вставленный вручную токен (19.12): refresh-графа нет — отдаём как есть;
        // протухание/неподходящий scope ловит DiskApi по 401/403.
        if (refresh.isNullOrBlank() && kv.getString(KEY_TOKEN_SOURCE) == SOURCE_EXTERNAL) {
            if (!access.isNullOrBlank()) return access
            throw SyncAuthException("Нужен повторный вход в Yandex.Disk")
        }
        if (refresh.isNullOrBlank()) {
            throw SyncAuthException("Нужен повторный вход в Yandex.Disk")
        }
        val expiresAt = kv.getLong(KEY_EXPIRES_AT, 0L)
        val needsRefresh = force ||
            access.isNullOrBlank() ||
            (refreshOnExpiring && expiresAt - nowMs() < REFRESH_AHEAD_MS)
        if (!needsRefresh) return access
        val bundle = try {
            oauth.refresh(refresh)
        } catch (error: SyncAuthException) {
            // План Б R7: чистим только access, refresh держим (вдруг разовый сбой);
            // состояние «требуется повторный вход» отдаёт фраза исключения.
            kv.remove(KEY_ACCESS_CIPHER)
            throw error
        }
        saveTokens(bundle) // обе строки новые — ротация (research §1.7)
        return bundle.accessToken
    }

    // ── PKCE-страховка возврата после смерти процесса (§4) ────────────────────

    fun savePkcePending(pending: PkcePending) {
        kv.putString(KEY_PKCE_VERIFIER, pending.codeVerifier)
        kv.putString(KEY_PKCE_STATE, pending.state)
        kv.putLong(KEY_PKCE_STARTED_AT, pending.startedAtMs)
    }

    /** null — страховки нет; code живёт 10 минут — просрочку ловит вызывающий по startedAtMs. */
    fun pkcePending(): PkcePending? {
        val verifier = kv.getString(KEY_PKCE_VERIFIER) ?: return null
        val state = kv.getString(KEY_PKCE_STATE) ?: return null
        return PkcePending(verifier, state, kv.getLong(KEY_PKCE_STARTED_AT, 0L))
    }

    fun clearPkcePending() {
        kv.remove(KEY_PKCE_VERIFIER)
        kv.remove(KEY_PKCE_STATE)
        kv.remove(KEY_PKCE_STARTED_AT)
    }

    // ── Выход (S-10) ──────────────────────────────────────────────────────────

    /**
     * Локальное удаление токенов (revoke пытается вызвать сам :app до этого и
     * глушит результат — R4). Удаляются ВСЕ `yd_*`, КРОМЕ
     * `yd_device_id`/`yd_device_name` (переиспользуются при следующем входе).
     * Файлы на Диске не трогаем.
     */
    fun logout() {
        listOf(
            KEY_ACCESS_CIPHER, KEY_REFRESH_CIPHER, KEY_EXPIRES_AT, KEY_TOKEN_SOURCE,
            KEY_PKCE_VERIFIER, KEY_PKCE_STATE, KEY_PKCE_STARTED_AT,
            KEY_LAST_PUSH_MD5, KEY_LAST_PUSH_EXPORTED_AT,
            KEY_LAST_SYNC_AT, KEY_LAST_DIRECTION,
        ).forEach { kv.remove(it) }
    }

    // ── внутреннее ───────────────────────────────────────────────────────────

    /**
     * Шифрование и запись токена. Сбой encode НЕ затирает прежний шифр (P1-2:
     * plaintext и пустоту не пишем никогда) — бросаем, вызов увидит ошибку.
     */
    private fun storeToken(key: String, plaintext: String) {
        val cipher = secrets.encode(plaintext)
            ?: throw SyncAuthException("Не удалось сохранить токен безопасно")
        kv.putString(key, cipher)
    }

    /**
     * Чтение секрета. Пустая строка при null-decode НИКОГДА не возвращается
     * как «валидный токен»: null наружу, шифротекст в хранилище цел (урок P1-2).
     */
    private fun decrypt(key: String): String? {
        val stored = kv.getString(key) ?: return null
        if (stored.isBlank()) return null
        return secrets.decode(stored)
    }

    companion object {
        /** Продление за 24 ч до истечения access (S-9). */
        const val REFRESH_AHEAD_MS = 24L * 60L * 60L * 1000L

        // Замороженный список ключей SettingsKv (§4).
        const val KEY_ACCESS_CIPHER = "yd_access_cipher"
        const val KEY_REFRESH_CIPHER = "yd_refresh_cipher"
        const val KEY_EXPIRES_AT = "yd_expires_at"
        const val KEY_DEVICE_ID = "yd_device_id"
        const val KEY_DEVICE_NAME = "yd_device_name"
        const val KEY_PKCE_VERIFIER = "yd_pkce_verifier"
        const val KEY_PKCE_STATE = "yd_pkce_state"
        const val KEY_PKCE_STARTED_AT = "yd_pkce_started_at"
        const val KEY_LAST_PUSH_MD5 = "yd_last_push_md5"
        const val KEY_LAST_PUSH_EXPORTED_AT = "yd_last_push_exported_at"
        const val KEY_LAST_SYNC_AT = "yd_last_sync_at"
        const val KEY_LAST_DIRECTION = "yd_last_direction"
        // Правка 19.12: источник токена (вставленный вручную vs OAuth-граф).
        const val KEY_TOKEN_SOURCE = "yd_token_source"
        const val SOURCE_EXTERNAL = "external"
    }
}
