package ru.myfit.inference

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn

/**
 * Движок пользовательского эндпоинта поверх единого клиента [RemoteChatClient]
 * (порт RemoteChatEngine из MyAssist; «Корпоративный» → «Эндпоинт» — myfit BYO-LLM).
 * Отдаёт те же события, что ожидает UI: фрагменты текста, метрики, завершение, ошибку.
 *
 * [origin]/[budgetGate] — проводка бюджета токенов в слой B клиента
 * (research token-budget §7.1); по умолчанию чат без гейта (провайдер гейта —
 * composition root :app, там же где навешан sink учёта).
 */
class RemoteChatEngine(
    private val config: EndpointConfig,
    private val reasoning: ReasoningMode = ReasoningMode.BALANCED,
    private val origin: String = AiOrigin.CHAT,
    private val budgetGate: BudgetGate? = null,
) : ChatEngine {

    override val id: String = "remote:${config.model}"

    // Адрес и ключ входят в ключ VM: иначе смена шлюза при той же модели не доходила
    // до чата — VM переиспользовалась со старым движком (урок донора P-4).
    override val vmKey: String =
        "remote:${config.model}@${config.baseUrl}#${config.apiKey.hashCode()}"
    override val title: String = "Эндпоинт · ${config.model}"
    override val kind: EngineKind = EngineKind.REMOTE
    // Единый запас из EndpointConfig (уроков донора C5: не дублировать 32_768).
    override val contextLimit: Int = config.contextWindow.takeIf { it > 0 }
        ?: EndpointConfig.DEFAULT_CONTEXT_WINDOW
    override val capabilities: EngineCapabilities = config.capabilities

    override fun stream(request: ChatRequest): Flow<EngineEvent> = channelFlow {
        val messages = buildList {
            request.systemPrompt?.takeIf { it.isNotBlank() }?.let { add(WireMessage.system(it)) }
            request.messages.forEach { message ->
                when (message.role) {
                    Role.SYSTEM -> add(WireMessage.system(message.content))
                    Role.ASSISTANT -> add(WireMessage.assistant(message.content))
                    Role.TOOL -> add(WireMessage.user(message.content))
                    else -> add(WireMessage.user(message.content))
                }
            }
        }
        val effectiveMode = request.reasoning.takeIf { it != ReasoningMode.BALANCED } ?: reasoning
        val effective = config.copy(
            temperature = request.temperature,
            maxTokens = request.maxTokens,
            reasoningEffort = effectiveMode.effort,
            // Скрытый reasoning у гибридных thinking-моделей съедает лимит;
            // вне «Глубокого» thinking выключаем — tool calling от этого не
            // деградирует (проверено донором на шлюзе), первый токен быстрее.
            enableThinking = effectiveMode == ReasoningMode.DEEP,
        )
        try {
            // channelFlow: фрагменты приходят из IO-диспетчера клиента,
            // поэтому отправляются через trySend, а не emit из чужого контекста.
            val outcome = RemoteChatClient(
                effective,
                origin = origin,
                budgetGate = budgetGate,
            ).chat(
                messages = messages,
                maxTokens = request.maxTokens,
                temperature = request.temperature,
                onDelta = { token -> trySend(EngineEvent.Token(token)) },
            )
            val generated = outcome.usage.completionTokens.takeIf { it > 0 } ?: 0
            val seconds = (outcome.elapsedMs / 1000.0).coerceAtLeast(0.001)
            if (outcome.ttftMs > 0) InferenceMetrics.recordTtft(outcome.ttftMs)
            if (generated > 0) {
                InferenceMetrics.recordGeneration(generated / seconds, generated)
            }
            // Урок донора F-5: потеря фрагмента из-за битого SSE видна в журнале
            // и в исходе (outcome.malformedChunks) — раньше чанки исчезали без следа.
            if (outcome.malformedChunks > 0) {
                MfLog.w(
                    "Inference",
                    "в ответе эндпоинта пропущено битых SSE-чанков: ${outcome.malformedChunks} — " +
                        "часть текста могла потеряться",
                )
            }
            send(
                EngineEvent.Usage(
                    promptTokens = outcome.usage.promptTokens,
                    completionTokens = generated,
                    elapsedMs = outcome.elapsedMs,
                    tokensPerSecond = if (generated > 0) generated / seconds else 0.0,
                ),
            )
            // Урок донора F-2: стрим кончился без finish_reason (чистый EOF) — это
            // усечённый ответ, а не успешный конец. PARTIAL ретраится политикой.
            if (outcome.finishReason.isBlank() && outcome.toolCalls.isEmpty()) {
                MfLog.w(
                    "Inference",
                    "стрим завершился без finish_reason: ${outcome.content.length} симв. — считаю усечением (PARTIAL)",
                )
                send(EngineEvent.Failed("PARTIAL", "Ответ модели оборвался до конца"))
            } else {
                send(
                    EngineEvent.Completed(
                        when {
                            outcome.finishReason.equals("length", true) -> FinishReason.LENGTH
                            else -> FinishReason.STOP
                        },
                    ),
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: InferenceError) {
            send(EngineEvent.Failed(error.code, error.userMessage))
        } catch (error: Exception) {
            send(EngineEvent.Failed("UNEXPECTED", error.message ?: "неизвестная ошибка"))
        }
    }.flowOn(Dispatchers.IO)
}
