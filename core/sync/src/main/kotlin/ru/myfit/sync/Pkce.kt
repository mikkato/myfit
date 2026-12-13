package ru.myfit.sync

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * PKCE (RFC 7636) для публичного клиента Яндекса (research §1: обмен кода без
 * client_secret обязателен с code_verifier). Чистый JDK: MessageDigest SHA-256 +
 * Base64 URL without padding — новых зависимостей нет.
 */
object Pkce {

    private const val VERIFIER_LENGTH = 64 // RFC 7636 §4.1: 43..128, берём 64
    private const val STATE_HEX_CHARS = 32 // Яндекс: state < 1024 символов

    /** Символы unreserved из RFC 7636 §4.1. */
    private const val UNRESERVED =
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"

    private val random = SecureRandom()

    /** code_verifier: 64 символа [A-Za-z0-9-._~]. */
    fun newCodeVerifier(): String {
        val chars = CharArray(VERIFIER_LENGTH)
        for (i in chars.indices) {
            chars[i] = UNRESERVED[random.nextInt(UNRESERVED.length)]
        }
        return String(chars)
    }

    /** BASE64URL(SHA-256(verifier)) без «=» (RFC 7636 §4.2, метод S256). */
    fun codeChallenge(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(verifier.toByteArray(Charsets.US_ASCII))
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
    }

    /** state: 32 hex-символа (< 1024 по доку Яндекса), уникален на запуск. */
    fun newState(): String {
        val bytes = ByteArray(STATE_HEX_CHARS / 2)
        random.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
