package ru.myfit.aichat

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import org.json.JSONArray
import org.json.JSONObject
import ru.myfit.inference.ChatEngine
import ru.myfit.inference.ChatMessage
import ru.myfit.inference.ChatRequest
import ru.myfit.inference.EngineEvent
import ru.myfit.inference.Role

/**
 * Контракт реестра инструментов ассистента для цикла генерации
 * (реализация — `ru.myfit.MyFitToolRegistry`, файл `app/MyFitToolRegistry.kt`,
 * стыкует родитель). Описания уходят в системный промпт и в `tools` движков,
 * которые их поддерживают; вызовы маршрутизируются в [execute].
 */
interface ChatToolSource {

    /** Массив `tools` (OpenAI function-calling); пустой — инструментов нет. */
    fun definitions(): JSONArray

    /**
     * Выполнить вызов и вернуть строку-результат (JSON). Исключений наружу не
     * даёт: ошибка оформляется русским JSON-сообщением (ТЗ §7.3).
     */
    suspend fun execute(name: String, argsJson: String): String

    /**
     * Требует ли инструмент подтверждения пользователя: [execute] возвращает
     * `{"status":"pending_confirmation",...}` и цикл ПРИОСТАНАВЛИВАЕТСЯ до
     * решения UI (ТЗ §7 «подтверждение записи в дневник»).
     */
    fun requiresConfirmation(name: String): Boolean = false
}

/** Шаги цикла, которые потребляет UI (лента, карточки инструментов, плашки). */
sealed interface ChatStep {
    /** Кусочек текста ответа модели (сырой поток, блоки инструментов внутри). */
    data class Delta(val text: String) : ChatStep

    /** Модель запросила инструмент (карточка «что спросила»). */
    data class ToolRequested(
        val id: String,
        val name: String,
        val argsJson: String,
    ) : ChatStep

    /** Инструмент отработал (карточка «что нашёл»). */
    data class ToolFinished(
        val name: String,
        val argsJson: String,
        val resultJson: String,
    ) : ChatStep

    /**
     * Инструмент требует подтверждения: [pendingJson] — черновик записи из
     * реестра; запись произойдёт только после решения UI (контракт
     * `onConfirmWrite` в ChatScreen). Поток после этого шага завершается.
     */
    data class AwaitingConfirmation(
        val toolName: String,
        val pendingJson: String,
    ) : ChatStep

    /** Раунд генерации закончен: [text] — текст без tool-блоков. */
    data class RoundText(val text: String) : ChatStep

    /** Ответ готов (суммарный текст последнего раунда, tool-блоки вырезаны). */
    data class Completed(val text: String) : ChatStep

    /** Ошибка: [code] — код InferenceError/цикла, [message] — русская строка. */
    data class Failed(
        val code: String,
        val message: String,
    ) : ChatStep
}

/**
 * Оркестратор цикла «модель → tool-вызовы → исполнить → продолжить»
 * (ТЗ §7.3), лимит [maxToolRounds] раундов, затем остановка с русской ошибкой.
 *
 * Два канала tool-вызовов:
 *  1) нативные `EngineEvent.ToolCall` (движок отдаёт — цикл исполняет);
 *  2) текстовый протокол [ChatPrompts.TOOL_FENCE] — блоки
 *     ```` ```tool {"name":...,"arguments":{...}} ``` ```` в ответе модели.
 * Текстовый канал нужен потому, что `ChatRequest`/:core:inference wire пока
 * НЕ переносит массив tools (модуль чужой, правка вне моей волны) — на любом
 * OpenAI-совместимом эндпоинте инструменты работают через промпт-протокол.
 *
 * Регулятор контекста [ChatContext] применяется ПЕРЕД каждым обращением к
 * движку (ТЗ §7.4), tool-результаты в историю кладутся урезанными
 * ([ChatContext.clampToolResult]).
 *
 * Подтверждаемые инструменты ([ChatToolSource.requiresConfirmation]): обычные
 * вызовы исполняются сразу, затем цикл отдаёт [ChatStep.AwaitingConfirmation]
 * и завершается — продолжение только через [continueAfterDecision] с итоговой
 * заметкой в истории (запись в БД делает вызывающий, не цикл).
 */
class ChatToolLoop(
    private val engine: ChatEngine,
    private val tools: ChatToolSource? = null,
    private val maxToolRounds: Int = 4,
) {

    /** Прогнать цикл по ленте [history] (последнее сообщение — запрос пользователя). */
    fun run(history: List<ChatMessage>, systemPrompt: String): Flow<ChatStep> =
        runFrom(history.toMutableList(), systemPrompt)

    /**
     * Продолжить после решения пользователя по карточке подтверждения:
     * [decisionNote] — русская заметка об итоге («Запись подтверждена…» /
     * «отменена»), кладётся в историю как результат инструмента, цикл идёт дальше.
     */
    fun continueAfterDecision(
        history: List<ChatMessage>,
        systemPrompt: String,
        decisionNote: String,
    ): Flow<ChatStep> = runFrom(
        history.toMutableList().apply { add(ChatMessage(Role.TOOL, decisionNote)) },
        systemPrompt,
    )

    private fun runFrom(
        work: MutableList<ChatMessage>,
        systemPrompt: String,
    ): Flow<ChatStep> = flow {
        var rounds = 0
        while (true) {
            // Обязательный регулятор контекста перед каждым обращением (§7.4).
            val trimmed = ChatContext.trimHistory(
                history = work.toList(),
                systemPrompt = systemPrompt,
                currentTokens = 0,
                contextLimit = engine.contextLimit,
            )
            val text = StringBuilder()
            val nativeCalls = mutableListOf<EngineEvent.ToolCall>()
            var failure: ChatStep.Failed? = null

            engine.stream(
                ChatRequest(
                    messages = trimmed,
                    systemPrompt = systemPrompt,
                    maxTokens = ChatContext.outputBudget(engine.contextLimit),
                ),
            ).collect { event ->
                when (event) {
                    is EngineEvent.Token -> {
                        text.append(event.text)
                        emit(ChatStep.Delta(event.text))
                    }
                    is EngineEvent.ToolCall -> {
                        nativeCalls += event
                        emit(ChatStep.ToolRequested(event.id, event.name, event.argsJson))
                    }
                    is EngineEvent.Failed ->
                        failure = ChatStep.Failed(event.code, event.message)
                    is EngineEvent.Usage, is EngineEvent.Completed -> Unit
                }
            }

            if (failure != null) {
                emit(failure!!)
                return@flow
            }

            // Текстовый протокол: блоки ```tool {...}``` в ответе.
            val textCalls = extractToolCalls(text.toString())
                .mapIndexed { index, argsJson ->
                    ToolCallLite("txt-$rounds-$index", parseName(argsJson), argsJson, preEmitted = false)
                }
            val calls = nativeCalls.map {
                // Нативные вызовы уже показаны карточкой на стриме.
                ToolCallLite(it.id, it.name, it.argsJson, preEmitted = true)
            } + textCalls

            if (calls.isEmpty()) {
                emit(ChatStep.Completed(visibleText(text.toString())))
                return@flow
            }

            rounds++
            if (rounds > maxToolRounds) {
                emit(
                    ChatStep.Failed(
                        "TOOL_LIMIT",
                        "Слишком много обращений к инструментам подряд. " +
                            "Задайте вопрос короче или разбейте его на части.",
                    ),
                )
                return@flow
            }

            val settled = visibleText(text.toString())
            emit(ChatStep.RoundText(settled))
            if (settled.isNotBlank()) {
                work += ChatMessage(Role.ASSISTANT, settled)
            }

            // Обычные вызовы исполняем сразу; подтверждаемый — последним и с паузой.
            val (pending, regular) = calls.partition {
                tools?.requiresConfirmation(it.name) == true
            }
            for (call in regular) {
                if (!call.preEmitted) emit(ChatStep.ToolRequested(call.id, call.name, call.argsJson))
                val result = tools?.execute(call.name, call.argsJson)
                    ?: "{\"status\":\"error\",\"note\":\"Инструменты недоступны: " +
                    "чат работает без реестра myfit.\"}"
                emit(ChatStep.ToolFinished(call.name, call.argsJson, result))
                work += ChatMessage(
                    Role.TOOL,
                    ChatContext.clampToolResult("результат ${call.name}: $result"),
                )
            }
            if (pending.isNotEmpty()) {
                val call = pending.first()
                if (!call.preEmitted) emit(ChatStep.ToolRequested(call.id, call.name, call.argsJson))
                val draft = tools?.execute(call.name, call.argsJson)
                    ?: "{\"status\":\"error\",\"note\":\"Инструменты недоступны.\"}"
                emit(ChatStep.AwaitingConfirmation(call.name, draft))
                return@flow
            }
        }
    }

    /** Один tool-вызов из любого канала. */
    private data class ToolCallLite(
        val id: String,
        val name: String,
        val argsJson: String,
        /** Карточка «что спросила» уже показана на стриме (нативный канал). */
        val preEmitted: Boolean,
    )

    companion object {

        /**
         * Блок tool-вызова в тексте ответа: ```tool {json}```. Фигурные скобки
         * сбалансированы на глубину до 3 (arguments-объект вложен в вызов) —
         * ленивое `\{.*?\}` резало бы вложенный arguments по первому `}`.
         */
        private val NESTED_OBJECT =
            "\\{(?:[^{}]|\\{(?:[^{}]|\\{[^{}]*\\})*\\})*\\}"

        private val TOOL_BLOCK = Regex(
            "```" + ChatPrompts.TOOL_FENCE + "\\s*($NESTED_OBJECT)\\s*```",
            RegexOption.DOT_MATCHES_ALL,
        )

        /**
         * JSON-объекты вызовов из текстового протокола. Битый JSON блока
         * молча игнорируется (модель ошиблась форматом — цикл не падает).
         */
        fun extractToolCalls(text: String): List<String> =
            TOOL_BLOCK.findAll(text)
                .map { it.groupValues[1] }
                .filter { json -> runCatching { JSONObject(json).optString("name") }.getOrDefault("").isNotBlank() }
                .toList()

        /** Текст для ленты/истории: tool-блоки вырезаны, обрезано по краям. */
        fun visibleText(text: String): String =
            TOOL_BLOCK.replace(text, "").trim()

        private fun parseName(argsJson: String): String =
            runCatching { JSONObject(argsJson).optString("name") }.getOrDefault("tool")

        /** Аргументы вызова строкой для карточки UI (пустой объект — пустая строка). */
        fun argsForCard(argsJson: String): String =
            runCatching {
                val args = JSONObject(argsJson).optJSONObject("arguments")
                if (args == null || args.length() == 0) "" else args.toString()
            }.getOrDefault("")

        /**
         * Человекочитаемая строка результата для карточки «что нашёл»:
         * русские заметки реестра, иначе компактный JSON.
         */
        fun resultForCard(resultJson: String): String =
            runCatching {
                val obj = JSONObject(resultJson)
                obj.optString("note").ifBlank { resultJson }
            }.getOrDefault(resultJson)
    }
}
