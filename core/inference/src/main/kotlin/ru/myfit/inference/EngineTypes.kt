package ru.myfit.inference

/**
 * Движенковые типы чата — порт `core/model` донора
 * (Role/ChatMessage/ChatRequest/EngineEvent/EngineKind/FinishReason/ReasoningMode).
 *
 * ОТКЛОНЕНИЕ ОТ ДОНОРА: у донора эти типы живут в `:core:model`; в myfit
 * `:core:model` — доменные типы КБЖУ и не содержит движковых типов, а чужой
 * модуль я не трогаю. Типы портированы в `:core:inference` (владелец — этот
 * модуль); при необходимости переноса в `:core:model` — решение родителя.
 */

enum class Role { SYSTEM, USER, ASSISTANT, TOOL }

/** Причина завершения генерации. */
enum class FinishReason { STOP, LENGTH, CANCELLED, ERROR }

enum class EngineKind { LOCAL, REMOTE }

/**
 * Одно сообщение диалога (метрика контекста считается по [content]).
 *
 * v1.1 (ТЗ §4.12, правило C-MINOR): base64-изображения в истории не хранимся —
 * в [content] идёт текстовый placeholder («[фото этикетки]»/«[фото тела]»),
 * а [isImagePlaceholder] помечает сообщение: при trim'е такие сообщения
 * вырезаются раньше текста.
 */
data class ChatMessage(
    val role: Role,
    val content: String,
    val createdAt: Long = System.currentTimeMillis(),
    val isImagePlaceholder: Boolean = false,
)

/**
 * Режим размышления модели. Значение уходит в запрос как `reasoning_effort`
 * (OpenAI-совместимые шлюзы).
 */
enum class ReasoningMode(
    val id: String,
    val title: String,
    val hint: String,
    val effort: String,
) {
    FAST("fast", "Быстро", "без длинных рассуждений, минимальная задержка", "low"),
    BALANCED("balanced", "Стандарт", "обычный баланс скорости и качества", "medium"),
    // Шлюзы vLLM принимают low / medium / xhigh; "high" отклоняется.
    DEEP("deep", "Глубоко", "подробный разбор задачи, дольше", "xhigh"),
    ;

    companion object {
        fun byId(id: String?): ReasoningMode =
            entries.firstOrNull { it.id == id } ?: BALANCED
    }
}

/** Запрос генерации: лента + системный промпт + параметры. */
data class ChatRequest(
    val messages: List<ChatMessage>,
    val systemPrompt: String? = null,
    val temperature: Double = 0.3,
    val maxTokens: Int = 1024,
    /** Режим размышления: уходит в запрос как reasoning_effort. */
    val reasoning: ReasoningMode = ReasoningMode.BALANCED,
)

/** События потоковой генерации. */
sealed interface EngineEvent {
    data class Token(val text: String) : EngineEvent

    data class ToolCall(
        val id: String,
        val name: String,
        val argsJson: String,
    ) : EngineEvent

    data class Usage(
        val promptTokens: Int,
        val completionTokens: Int,
        val elapsedMs: Long = 0L,
        val tokensPerSecond: Double = 0.0,
    ) : EngineEvent

    data class Completed(val reason: FinishReason) : EngineEvent

    data class Failed(
        val code: String,
        val message: String,
    ) : EngineEvent
}
