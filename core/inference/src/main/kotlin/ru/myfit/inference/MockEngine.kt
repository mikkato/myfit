package ru.myfit.inference

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

/**
 * Демонстрационный движок (порт MockEngine из MyAssist): воспроизводит потоковую
 * выдачу без модели. Нужен, чтобы проверить контур UI и сохранение истории до
 * настройки эндпоинта (ТЗ §9: таб ассистента с empty-state, не скрытый).
 */
class MockEngine(
    private val tokenDelayMs: Long = 24L,
) : ChatEngine {

    override val id: String = "mock"
    override val title: String = "Демо-движок"
    override val kind: EngineKind = EngineKind.LOCAL
    override val contextLimit: Int = 8192
    override val capabilities: EngineCapabilities = EngineCapabilities()

    override fun stream(request: ChatRequest): Flow<EngineEvent> = flow {
        val prompt = request.messages.lastOrNull { it.role == Role.USER }?.content.orEmpty()
        val answer = buildString {
            append("Принято: «")
            append(prompt.take(160).trim())
            append("».\n\n")
            append("Это демонстрационный контур. LLM-эндпоинт не настроен: ")
            append("проверяются потоковая выдача, отмена и сохранение диалога.\n\n")
            append("Для рабочих ответов укажите Base URL и ключ эндпоинта ")
            append("в Настройках и нажмите «Проверить подключение».")
        }

        var index = 0
        answer.split(" ").forEach { word ->
            emit(EngineEvent.Token(if (index == 0) word else " $word"))
            index++
            delay(tokenDelayMs)
        }

        emit(EngineEvent.Usage(promptTokens = prompt.length / 4, completionTokens = index))
        emit(EngineEvent.Completed(FinishReason.STOP))
    }.flowOn(Dispatchers.Default)
}
