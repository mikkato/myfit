package ru.myfit.catalog

import kotlinx.coroutines.CancellationException
import ru.myfit.inference.EndpointConfig
import ru.myfit.inference.InferenceError
import ru.myfit.inference.RemoteChatClient
import ru.myfit.inference.WireMessage

/**
 * Текст → состав: один json_mode-запрос на LLM-эндпоинт пользователя
 * (функция владельца 15.12). Транспорт — тот же путь, что
 * [RemoteChatLabelTransport] (§5.4): extraction-запрос одноразовый, через
 * [RemoteChatClient] напрямую, temp=0, responseFormatJson.
 *
 * 1 основная попытка + 1 повтор с напоминанием при полном провале парсинга
 * (прецедент [LabelVisionClient], без picture-recompress — текста это не касается).
 */
class CompositionGuessClient(
    private val config: EndpointConfig,
    private val transport: CompositionGuessTransport = RemoteChatGuessTransport(config),
) {

    /** Итог: Ok/Reject из разбора либо сетевая/конфигурационная ошибка. */
    suspend fun guess(name: String): GuessFlow {
        if (!config.configured) {
            return GuessFlow.Failure(LabelVisionClient.ENDPOINT_NOT_CONFIGURED_RU)
        }
        var reminder: String? = null
        var attemptsLeft = 2
        while (true) {
            if (attemptsLeft <= 0) {
                return GuessFlow.Failure(FAILED_RU)
            }
            attemptsLeft--
            val prompt = CompositionGuess.userPrompt(name) +
                (reminder?.let { "\n\n$it" } ?: "")
            val sent = when (
                val r = transport.ask(prompt)
            ) {
                is GuessSend.Error -> return GuessFlow.Failure(r.messageRu)
                is GuessSend.Answer -> r.text
            }
            when (val outcome = CompositionGuess.parse(sent)) {
                is CompositionGuess.Outcome.Ok -> return GuessFlow.Guessed(outcome)
                is CompositionGuess.Outcome.Reject -> {
                    if (outcome.retryable && reminder == null) {
                        reminder = CompositionGuess.REFINE_REMINDER_RU
                        continue
                    }
                    return GuessFlow.Guessed(outcome)
                }
            }
        }
    }

    companion object {
        const val FAILED_RU = "Оценка состава не получилась — проверьте соединение и повторите"
    }
}

/** Итог работы клиента: сетевой/конфигурационный отказ — отдельно от итога разбора. */
sealed interface GuessFlow {
    data class Guessed(val outcome: CompositionGuess.Outcome) : GuessFlow
    data class Failure(val reasonRu: String) : GuessFlow
}

/** Результат одного обращения (шов для хост-фейков, прецедент LabelVisionSend). */
sealed interface GuessSend {
    data class Answer(val text: String) : GuessSend
    data class Error(val status: Int, val messageRu: String) : GuessSend
}

/** Шов транспорта: один extraction-запрос по тексту. */
interface CompositionGuessTransport {
    suspend fun ask(userPrompt: String): GuessSend
}

/** Боевой транспорт поверх [RemoteChatClient] (учёт токенов — в клиенте, origin=chat). */
class RemoteChatGuessTransport(private val config: EndpointConfig) : CompositionGuessTransport {
    override suspend fun ask(userPrompt: String): GuessSend =
        try {
            val outcome = RemoteChatClient(config).chat(
                messages = listOf(
                    WireMessage.system(CompositionGuess.SYSTEM_PROMPT_RU),
                    WireMessage.user(userPrompt),
                ),
                maxTokens = RESPONSE_MAX_TOKENS,
                temperature = CompositionGuess.TEMPERATURE,
                responseFormatJson = true,
            )
            GuessSend.Answer(outcome.content)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: InferenceError.Server) {
            GuessSend.Error(error.status, "Эндпоинт ответил ошибкой ${error.status}")
        } catch (error: InferenceError) {
            GuessSend.Error(0, error.userMessage)
        }

    companion object {
        /** Extraction-ответ короткий: schema-объект, не простыня. */
        const val RESPONSE_MAX_TOKENS = 512
    }
}
