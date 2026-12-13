package ru.myfit.inference

import kotlinx.coroutines.flow.Flow

/**
 * Возможности эндпоинта (порт EngineCapabilities; vision — пятая способность,
 * добавлена в myfit по ТЗ §7.2 п.6). Не предполагаются: определяются проверкой
 * соединения ([ConnectionProbe]); `probed = false` означает «не проверено».
 */
data class EngineCapabilities(
    val toolCalling: Boolean = false,
    val vision: Boolean = false,
    val jsonMode: Boolean = false,
    val probed: Boolean = false,
)

/**
 * Интерфейс движка генерации (порт ChatEngine из MyAssist).
 *
 * ОТКЛОНЕНИЕ ОТ ДОНОРА: донорский `EngineKind`/`ChatRequest` живут в
 * `:core:model`; в myfit движковые типы портированы в этот модуль
 * (см. EngineTypes.kt).
 */
interface ChatEngine {
    val id: String
    val title: String
    val kind: EngineKind
    val contextLimit: Int
    val capabilities: EngineCapabilities

    /**
     * Ключ ViewModel чата. Обязан меняться при смене эндпоинта или ключа: иначе
     * ViewModel переиспользуется с прежним движком и отправка идёт на старый URL
     * (урок донора P-4).
     */
    val vmKey: String get() = id

    fun stream(request: ChatRequest): Flow<EngineEvent>
}
