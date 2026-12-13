package ru.myfit.inference

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Разбор промежуточного сертификата эндпоинта (порт CorporateTlsTest):
 * файл лежит в asset'ах приложения — здесь проверяется сам разбор PEM.
 */
class CorporateTlsTest {

    private val pem = """
        -----BEGIN CERTIFICATE-----
        MIIFfDCCA2SgAwIBAgIRAIRDWIEh21qyhJn/roBnC6QwDQYJKoZIhvcNAQELBQAw
        -----END CERTIFICATE-----
    """.trimIndent()

    @Test
    fun `битый PEM не даёт сертификатов и не падает`() {
        assertTrue(CorporateTls.parsePem("не сертификат").isEmpty())
        assertTrue(CorporateTls.parsePem(pem).isEmpty())
    }

    @Test
    fun `пустой ввод безопасен`() {
        assertTrue(CorporateTls.parsePem("").isEmpty())
        assertEquals(0, CorporateTls.parsePem("-----BEGIN CERTIFICATE----- -----END CERTIFICATE-----").size)
    }
}
