package ru.myfit.inference

import java.io.ByteArrayInputStream
import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.CertPathValidator
import java.security.cert.PKIXParameters
import java.security.cert.TrustAnchor
import java.security.cert.X509Certificate
import java.util.Base64
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Дополнение цепочки сертификатов эндпоинта (порт CorporateTls из MyAssist).
 *
 * Проблема: сервер отдаёт только листовой сертификат без промежуточного, и
 * Android — в отличие от Windows, который сам подтягивает intermediate, —
 * отвечает `CertPathValidatorException: Trust anchor for certification path
 * not found`.
 *
 * Решение не отключает проверку: платформенный `TrustManager` работает как
 * обычно, а если он не нашёл промежуточное звено, цепочка дополняется известным
 * промежуточным сертификатом CA и проверяется **против корневых сертификатов,
 * которым доверяет система**. Подмены доверия или `ALLOW_ALL` здесь нет —
 * обходных TLS-флагов ТЗ §10 не вводит.
 */
object CorporateTls {

    @Volatile
    private var cached: SSLSocketFactory? = null

    /** Фабрика с дополнением цепочки; null — дополнение не установлено. */
    val socketFactory: SSLSocketFactory? get() = cached

    /** Установить промежуточные сертификаты из PEM (может быть несколько блоков). */
    fun installPem(pem: String): Boolean {
        val extra = parsePem(pem)
        if (extra.isEmpty()) return false
        cached = build(extra)
        return true
    }

    /** Установить уже разобранные сертификаты (для тестов и повторного использования). */
    fun install(extra: List<X509Certificate>) {
        if (extra.isEmpty()) return
        cached = build(extra)
    }

    fun parsePem(pem: String): List<X509Certificate> {
        val factory = CertificateFactory.getInstance("X.509")
        return PEM_BLOCK.findAll(pem).mapNotNull { match ->
            runCatching {
                val der = Base64.getMimeDecoder().decode(match.groupValues[1])
                factory.generateCertificate(ByteArrayInputStream(der)) as X509Certificate
            }.getOrNull()
        }.toList()
    }

    private fun build(extra: List<X509Certificate>): SSLSocketFactory? = runCatching {
        val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        factory.init(null as KeyStore?)
        val platform = factory.trustManagers.filterIsInstance<X509TrustManager>().firstOrNull()
            ?: return@runCatching null
        val context = SSLContext.getInstance("TLS")
        context.init(null, arrayOf<X509TrustManager>(CompletingTrustManager(platform, extra)), null)
        context.socketFactory
    }.getOrNull()

    /**
     * Сначала спрашиваем платформу; при «не найдено доверие» достраиваем цепочку
     * и проверяем её штатным PKIX-валидатором по системным корням.
     */
    private class CompletingTrustManager(
        private val delegate: X509TrustManager,
        private val extra: List<X509Certificate>,
    ) : X509TrustManager {

        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) =
            delegate.checkClientTrusted(chain, authType)

        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
            try {
                delegate.checkServerTrusted(chain, authType)
                return
            } catch (platform: CertificateException) {
                val completed = chain.toList() + extra.filter { candidate -> chain.none { it == candidate } }
                try {
                    val path = CertificateFactory.getInstance("X.509").generateCertPath(completed)
                    // Доверяем только корневым сертификатам системы: промежуточный
                    // из asset'а служит звеном цепочки, а не самостоятельным якорем.
                    val anchors = delegate.acceptedIssuers.map { TrustAnchor(it, null) }.toSet()
                    val params = PKIXParameters(anchors)
                    params.isRevocationEnabled = false
                    CertPathValidator.getInstance("PKIX").validate(path, params)
                } catch (invalid: Exception) {
                    // Цепочка не сходится к доверенному корню даже с дополнением:
                    // объясняем причину по-русски, соединение не открываем.
                    throw CertificateException(TlsHint.describe(platform), platform)
                }
            }
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> = delegate.acceptedIssuers
    }

    private val PEM_BLOCK =
        Regex("""-----BEGIN CERTIFICATE-----([\s\S]*?)-----END CERTIFICATE-----""")
}
