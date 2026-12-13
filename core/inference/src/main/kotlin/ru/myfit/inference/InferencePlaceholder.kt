package ru.myfit.inference

/**
 * Заглушка M1 (ТЗ §12/M5): порт 1:1 core/inference донора (EndpointConfig,
 * EndpointUrl, HttpTransport на HttpURLConnection, ChatEngine, ConnectionProbe,
 * ModelCatalog, ModelInfo) с заменой ru.myassist → ru.myfit и ma_ping → mf_ping.
 */
object InferencePlaceholder {
    const val MILESTONE = "M5"

    /** Замороженный дефолт контекста (донор EndpointConfig.DEFAULT_CONTEXT_WINDOW). */
    const val DEFAULT_CONTEXT_WINDOW = 32_768
}
