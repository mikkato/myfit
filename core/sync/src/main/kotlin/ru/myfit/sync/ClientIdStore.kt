package ru.myfit.sync

/**
 * OAuth-клиент, введённый пользователем (правка владельца 18.12): ClientID
 * приложения с oauth.yandex.ru/client/new хранится шифрованным (Keystore через
 * [SyncSecretStore], как токены) в [SyncKv] и имеет приоритет над
 * BuildConfig.YANDEX_CLIENT_ID. Секрет (Client Secret) НЕ запрашивается: граф —
 * authorization code + PKCE, публичный клиент секрета не имеет (см.
 * YandexOAuthClient).
 */
class ClientIdStore(
    private val kv: SyncKv,
    private val secrets: SyncSecretStore,
) {
    /** Сохранённый ClientID (расшифрованный); null — не вводили/повреждён. */
    fun clientId(): String? =
        kv.getString(KEY)?.let { secrets.decode(it) }?.takeIf { it.isNotBlank() }

    /** Маска для UI («…ab12»); null — клиент не задан. */
    fun masked(): String? = clientId()?.let { secrets.mask(it) }

    /**
     * Сохраняет ClientID (пустая строка = сброс к сборочному значению).
     * Возвращает true при успехе; шифр пишется только при успешном encode.
     */
    fun setClientId(plaintext: String): Boolean {
        val trimmed = plaintext.trim()
        if (trimmed.isEmpty()) {
            kv.remove(KEY)
            return true
        }
        val encoded = secrets.encode(trimmed) ?: return false
        kv.putString(KEY, encoded)
        return true
    }

    private companion object {
        const val KEY = "yd_client_id_cipher"
    }
}
