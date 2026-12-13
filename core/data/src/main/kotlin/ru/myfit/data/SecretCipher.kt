package ru.myfit.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Шифрование секретов через Android Keystore (AES/GCM) — порт SecretCipher из
 * MyAssist с замороженным ТЗ §10 изменением: шифротект несёт префикс `enc:v1:`
 * (отличает шифр от plaintext/легаси-значений в хранилище).
 *
 * Правила (ТЗ §10): ключ живёт в Keystore, в хранилище только шифр;
 * неудачное декодирование НЕ должно приводить к перезаписи значения —
 * [decode] возвращает null, вызывающий слой обязан сохранить оригинал.
 */
object SecretCipher {

    private const val KEY_ALIAS = "mf_master_key"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_LENGTH = 12

    const val PREFIX = "enc:v1:"

    private fun getKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        return generator.generateKey()
    }

    /** @return `enc:v1:<base64(iv||ciphertext)>` либо "" при пустом входе/null при сбое Keystore. */
    fun encode(plaintext: String): String? {
        if (plaintext.isEmpty()) return ""
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getKey())
            val encrypted = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
            val combined = cipher.iv + encrypted
            PREFIX + Base64.encodeToString(combined, Base64.NO_WRAP)
        } catch (error: Throwable) {
            Log.e("SecretCipher", "secret encrypt failed", error)
            null
        }
    }

    /**
     * Дешифровка. Значение без префикса `enc:v1:` считается plaintext (легаси/ручной
     * ввод) и возвращается как есть. Сбой дешифровки (потеря ключа Keystore,
     * порченый base64) → null: вызывающий код обязан сохранить исходное значение
     * и НИКОГДА не перезаписывать его пустотой (ТЗ §10).
     */
    fun decode(stored: String): String? {
        if (stored.isEmpty()) return ""
        if (!stored.startsWith(PREFIX)) return stored
        return try {
            val data = Base64.decode(stored.removePrefix(PREFIX), Base64.NO_WRAP)
            if (data.size <= IV_LENGTH) return null
            val iv = data.copyOfRange(0, IV_LENGTH)
            val ciphertext = data.copyOfRange(IV_LENGTH, data.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (error: Throwable) {
            // Пишем причину (без значений): иначе «испарение» кредов неотличимо
            // от никогда не заданного секрета (урок донора 20.11.2026).
            Log.w("SecretCipher", "decrypt failed: ${error.javaClass.simpleName}")
            null
        }
    }

    /** Маскирование для UI/логов (ТЗ §10): первые 4 символа + «…». */
    fun mask(plaintext: String): String =
        if (plaintext.length <= 4) "…" else plaintext.take(4) + "…"
}
