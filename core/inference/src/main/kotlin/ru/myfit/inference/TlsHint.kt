package ru.myfit.inference

/**
 * Расшифровка ошибок TLS для пользователя (порт TlsHint из MyAssist; тексты —
 * русские, ТЗ §7.3).
 *
 * Типичный случай: сервер отдаёт только листовой сертификат без промежуточного,
 * и desktop-клиенты это переживают (Windows кэширует intermediate), а Android —
 * нет: `CertPathValidatorException: Trust anchor for certification path not
 * found`. Сообщение должно называть причину и действие, а не текст исключения.
 */
object TlsHint {

    fun describe(error: Throwable): String {
        val text = buildString {
            append(error.message.orEmpty())
            append(' ')
            append(error.cause?.message.orEmpty())
        }.lowercase()
        return when {
            CHAIN_MARKERS.any { text.contains(it) } ->
                "Сертификат эндпоинта не принят: сервер не присылает промежуточный " +
                    "сертификат (неполная цепочка доверия). Попросите провайдера " +
                    "эндпоинта установить полный chain — листов сертификат вместе с " +
                    "промежуточным. До исправления используйте другой адрес эндпоинта."
            HOST_MARKERS.any { text.contains(it) } ->
                "Имя в сертификате эндпоинта не совпадает с адресом. Проверьте адрес: " +
                    "нужен тот, на который выпущен сертификат."
            else ->
                "Защищённое соединение не установлено: " +
                    (error.message ?: error.javaClass.simpleName) +
                    ". Проверьте адрес, дату и время на устройстве."
        }
    }

    private val CHAIN_MARKERS = listOf(
        "trust anchor", "certpath", "certification path", "pkix",
        "unable to get local issuer", "unable to find valid certification path",
    )

    private val HOST_MARKERS = listOf(
        "hostname", "no name matching", "no subject alternative", "peer certificate",
    )
}
