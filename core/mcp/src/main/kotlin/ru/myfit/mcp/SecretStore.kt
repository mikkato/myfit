package ru.myfit.mcp

import ru.myfit.data.SecretCipher

/**
 * Абстракция шифрования секретов (ТЗ §10): прод-реализация — [AndroidSecretStore]
 * поверх `SecretCipher` из `:core:data` (Android Keystore, префикс `enc:v1:`);
 * host-тесты подставляют фейк — `android.util.Base64`/KeyStore на JVM недоступны.
 *
 * ОТКЛОНЕНИЕ ОТ ДОНОРА: донор шифровал напрямую через SecretCipher и хранил в
 * SharedPreferences; myfit — таблица + интерфейс, чтобы репозиторий тестировался
 * на хосте с фейковым шифром. Дублирует контракт из `ru.myfit.inference`:
 * модули намеренно не связаны (mcp не зависит от inference).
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
    override fun encode(plaintext: String): String? = SecretCipher.encode(plaintext)
    override fun decode(stored: String): String? = SecretCipher.decode(stored)

    /** SecretCipher.mask — чистый Kotlin, безопасен и на JVM (первые 4 + «…»). */
    override fun mask(plaintext: String): String = SecretCipher.mask(plaintext)
}
