package ru.myfit.inference

import kotlin.math.roundToLong

/**
 * Один учтённый обмен с моделью: токены и объём текста в байтах (порт ModelUsage).
 *
 * `promptTokens`/`completionTokens` берутся из `usage` ответа, когда эндпоинт их
 * возвращает; иначе — оценка по эвристике 3,2 знака на токен (тот же коэффициент,
 * что оценщик контекста ChatContext) и флаги `*Estimated` подняты. Байты — реальный
 * размер тела запроса и ответа на проводе, оценка их не касается.
 */
data class ModelUsageSample(
    val promptTokens: Long = 0L,
    val completionTokens: Long = 0L,
    val requestBytes: Long = 0L,
    val responseBytes: Long = 0L,
    val promptEstimated: Boolean = false,
    val completionEstimated: Boolean = false,
)

/** Оценка токенов для ответов, где эндпоинт не вернул `usage` (~3.2 char/token, ТЗ §7.4). */
object UsageEstimate {
    /** ~3–3,5 знака на токен у современных BPE; берём 3,2. */
    const val CHARS_PER_TOKEN = 3.2

    fun tokens(text: String): Long =
        if (text.isBlank()) 0L else (text.length / CHARS_PER_TOKEN).roundToLong()

    /** Оценка в токенах с целочисленным результатом (метрика/бюджет контекста). */
    fun estimate(text: String): Int {
        if (text.isEmpty()) return 0
        return kotlin.math.ceil(text.length / CHARS_PER_TOKEN).toInt() + 1
    }
}

/**
 * Приёмник обращений к модели. Пишет `RemoteChatClient` на каждом успешном
 * обмене; приёмник навешивает приложение (персистентный накопитель).
 * Исключения приёмника наружу не выпускаются: учёт не должен ронять чат.
 */
object ModelUsageRecorder {

    fun interface Sink {
        fun record(sample: ModelUsageSample)
    }

    @Volatile
    private var sink: Sink? = null

    fun attach(sink: Sink?) {
        this.sink = sink
    }

    fun record(sample: ModelUsageSample) {
        runCatching { sink?.record(sample) }
    }

    /**
     * Семпл из исхода обращения: usage эндпоинта важнее оценки; при нуле в usage —
     * оценка по тексту сообщений (входящие) и ответа (исходящие).
     */
    fun sampleOf(
        outcome: ChatOutcome,
        messages: List<WireMessage>,
        requestBytes: Long,
        responseBytes: Long,
    ): ModelUsageSample {
        val promptFromApi = outcome.usage.promptTokens.toLong()
        val completionFromApi = outcome.usage.completionTokens.toLong()
        val promptEstimated = promptFromApi <= 0L
        val completionEstimated = completionFromApi <= 0L
        val promptTokens = if (promptEstimated) {
            messages.sumOf { message ->
                UsageEstimate.tokens(message.content.orEmpty()) +
                    message.toolCalls?.toString().orEmpty().let { UsageEstimate.tokens(it) } +
                    // data-URI картинок тоже уходят по проводу и жрут контекст.
                    message.imageDataUrls.sumOf { UsageEstimate.tokens(it) }
            }
        } else {
            promptFromApi
        }
        val completionTokens = if (completionEstimated) {
            UsageEstimate.tokens(outcome.content) +
                outcome.toolCalls.sumOf { UsageEstimate.tokens(it.arguments) }
        } else {
            completionFromApi
        }
        return ModelUsageSample(
            promptTokens = promptTokens,
            completionTokens = completionTokens,
            requestBytes = requestBytes,
            responseBytes = responseBytes,
            promptEstimated = promptEstimated,
            completionEstimated = completionEstimated,
        )
    }
}
