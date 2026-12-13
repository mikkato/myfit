package ru.myfit.sync

/**
 * Двойник SettingsKv (core/data/.../SettingsKv.kt) и SecretStore
 * (core/mcp/.../SecretStore.kt) — «свой тип на модуль» (S-13): :core:sync не
 * зависит от Android-классов. Прод-адаптеры строит :app (AppContainer),
 * host-тесты — Map/Base64-фейки (§9).
 */
interface SyncKv {
    fun getString(key: String, default: String? = null): String?
    fun putString(key: String, value: String?)
    fun getLong(key: String, default: Long = 0L): Long
    fun putLong(key: String, value: Long)
    fun remove(key: String)
}

/**
 * Абстракция шифрования секретов (ТЗ §10): прод — делегат
 * `ru.myfit.data.SecretCipher` (AES/GCM, Keystore, префикс `enc:v1:`).
 * Контракт повторяет core/mcp/.../SecretStore.kt.
 */
interface SyncSecretStore {
    /** Шифр с префиксом `enc:v1:`; null — шифрование не удалось (не перезаписывать!). */
    fun encode(plaintext: String): String?

    /** null — сбой дешифрования: вызывающий обязан сохранить оригинал (урок P1-2). */
    fun decode(stored: String): String?

    /** Маска для UI/логов: первые 4 символа + «…». */
    fun mask(plaintext: String): String
}
