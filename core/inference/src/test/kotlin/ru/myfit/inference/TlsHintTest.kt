package ru.myfit.inference

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.security.cert.CertPathValidatorException

/**
 * Тексты ошибок TLS: пользователь должен видеть причину и действие.
 * Проверяется на реальных формулировках Android/Conscrypt (порт донора).
 */
class TlsHintTest {

    @Test
    fun `неполная цепочка объясняется как проблема эндпоинта`() {
        val error = IOException(
            "java.security.cert.CertPathValidatorException: Trust anchor for " +
                "certification path not found.",
        )
        val text = TlsHint.describe(error)
        assertTrue(text, text.contains("промежуточный"))
        assertTrue(text, text.contains("chain"))
        assertTrue("нет технического текста исключения", !text.contains("Trust anchor"))
    }

    @Test
    fun `причина внутри CertPathValidatorException тоже распознаётся`() {
        val cause = CertPathValidatorException("Trust anchor for certification path not found")
        val error = IOException("handshake failed", cause)
        assertTrue(TlsHint.describe(error).contains("промежуточный"))
    }

    @Test
    fun `несовпадение имени объясняется отдельно`() {
        val error = IOException("Hostname cloud.example.invalid not verified: no subject alternative DNS name")
        val text = TlsHint.describe(error)
        assertTrue(text, text.contains("не совпадает"))
    }

    @Test
    fun `прочие сбои TLS дают общий совет`() {
        val error = IOException("Connection closed by peer")
        val text = TlsHint.describe(error)
        assertTrue(text, text.contains("Проверьте адрес"))
    }
}
