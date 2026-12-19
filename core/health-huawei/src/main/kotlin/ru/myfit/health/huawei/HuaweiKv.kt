package ru.myfit.health.huawei

/**
 * Двойник SyncKv/SyncSecretStore (паттерн «свой тип на модуль», S-13):
 * :core:health-huawei не зависит от Android-классов. Прод-адаптеры строит
 * :app (AppContainer поверх SettingsKv/SecretCipher), host-тесты — Map-фейки.
 */
interface HuaweiKv {
    fun getString(key: String, default: String? = null): String?
    fun putString(key: String, value: String?)
    fun getLong(key: String, default: Long = 0L): Long
    fun putLong(key: String, value: Long)
    fun remove(key: String)
}

/** Абстракция шифрования секретов (прод — SecretCipher `enc:v1:`, Keystore). */
interface HuaweiSecretStore {
    /** Шифр с префиксом `enc:v1:`; null — шифрование не удалось (не перезаписывать!). */
    fun encode(plaintext: String): String?

    /** null — сбой дешифрования: вызывающий обязан сохранить оригинал (урок P1-2). */
    fun decode(stored: String): String?
}
