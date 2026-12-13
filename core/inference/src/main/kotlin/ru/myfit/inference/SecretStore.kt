package ru.myfit.inference

/**
 * Абстракция шифрования секретов (ТЗ §10): прод-реализация — [AndroidSecretStore]
 * поверх `SecretCipher` из `:core:data` (Android Keystore, префикс `enc:v1:`);
 * host-тесты подставляют фейк — `android.util.Base64`/KeyStore на JVM недоступны.
 *
 * Общий контракт для репозиториев эндпоинтов (LLM api key) и MCP-токенов.
 */
interface SecretStore {
    /** Шифр с префиксом `enc:v1:`; null — шифрование не удалось (не перезаписывать!). */
    fun encode(plaintext: String): String?

    /** null — сбой дешифрования: вызывающий обязан сохранить оригинал (ТЗ §10). */
    fun decode(stored: String): String?

    /** Маска для UI/логов/toString: первые 4 символа + «…». */
    fun mask(plaintext: String): String
}

/** Прод-реализация: Android Keystore через SecretCipher (`enc:v1:`). */
object AndroidSecretStore : SecretStore {
    override fun encode(plaintext: String): String? =
        ru.myfit.data.SecretCipher.encode(plaintext)

    override fun decode(stored: String): String? =
        ru.myfit.data.SecretCipher.decode(stored)

    /** SecretCipher.mask — чистый Kotlin, безопасен и на JVM (первые 4 + «…»). */
    override fun mask(plaintext: String): String =
        ru.myfit.data.SecretCipher.mask(plaintext)
}
