package ru.myfit.inference

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Результат одной стадии проверки соединения (ТЗ §7.2). */
data class ProbeStage(val name: String, val ok: Boolean, val detail: String)

data class ProbeReport(
    val models: List<String> = emptyList(),
    /** Каталог с метаданными (контекст/флаги) — для диалога выбора модели. */
    val catalog: List<RemoteModel> = emptyList(),
    val model: String = "",
    val generation: Boolean = false,
    val toolCalling: Boolean = false,
    val jsonMode: Boolean = false,
    /** Vision — пятый этап myfit (ТЗ §7.2 п.6, v1.1 C-10); у донора его не было. */
    val vision: Boolean = false,
    val latencyMs: Long = 0,
    val contextTokens: Int = 0,
    val stages: List<ProbeStage> = emptyList(),
    val error: String? = null,
) {
    val ok: Boolean get() = generation

    fun capabilities(): EngineCapabilities = EngineCapabilities(
        toolCalling = toolCalling,
        vision = vision,
        jsonMode = jsonMode,
        probed = true,
    )

    fun summary(): String = buildString {
        append(if (generation) "Соединение работает" else "Соединение не работает")
        if (generation) {
            append(": модель «").append(model).append('»')
            if (latencyMs > 0) append(", ответ за ").append(latencyMs).append(" мс")
            append(". Инструменты: ").append(if (toolCalling) "да" else "нет")
            append("; JSON-режим: ").append(if (jsonMode) "да" else "нет")
            append("; vision: ").append(if (vision) "да" else "нет")
            if (contextTokens > 0) append("; контекст: ").append(contextTokens)
            if (models.isNotEmpty()) append(". Моделей на эндпоинте: ").append(models.size)
        }
        error?.let { append(". ").append(it) }
    }

    /** Сериализация в `capabilities_json`/`last_probe_json` (ТЗ §4.10). */
    fun toJson(): JSONObject = JSONObject().apply {
        put("model", model)
        put("generation", generation)
        put("toolCalling", toolCalling)
        put("jsonMode", jsonMode)
        put("vision", vision)
        put("contextTokens", contextTokens)
        put(
            "stages",
            JSONArray().apply {
                stages.forEach { put(JSONObject().put("name", it.name).put("ok", it.ok).put("detail", it.detail)) }
            },
        )
        error?.let { put("error", it) }
    }
}

/**
 * Выбор модели для проверки контура (порт resolveModel из MyAssist).
 *
 * Раньше проверка отправляла ровно тот id, что лежал в настройках. Если модель
 * успели убрать с эндпоинта (переименовали, сняли с публикации), запрос падал
 * с «model not found», и пользователь видел ошибку смены модели, хотя эндпоинт
 * доступен. Теперь: запрошенная модель есть в списке — проверяем её, нет —
 * проверяем первую доступную и сообщаем отдельной строкой (ТЗ §7.2 п.3).
 */
data class ModelChoice(val model: String, val fallback: Boolean, val requested: String)

fun resolveModel(requested: String, available: List<String>): ModelChoice {
    val want = requested.trim()
    return when {
        available.isEmpty() -> ModelChoice(want, fallback = false, requested = want)
        want.isBlank() -> ModelChoice(available.first(), fallback = false, requested = want)
        want in available -> ModelChoice(want, fallback = false, requested = want)
        else -> ModelChoice(available.first(), fallback = true, requested = want)
    }
}

/**
 * Проверка эндпоинта по шагам (ТЗ §7.2): список моделей → генерация →
 * tool calling → JSON-режим → vision (пятый этап — новое в myfit).
 *
 * OpenAI-совместимость не означает поддержку инструментов, поэтому возможности
 * определяются фактическим вызовом. Бюджеты ответа заведомо больше служебных:
 * модели с рассуждением тратят первые токены на reasoning и при маленьком
 * `max_tokens` возвращают пустой `content`.
 *
 * [visionImage] — провайдер data-URI тестовой картинки; по умолчанию
 * генерация на устройстве ([VisionProbeImage]); host-тесты подставляют фейк
 * (Canvas на JVM недоступен — генератор отделён от транспорта по ТЗ v1.1).
 */
class ConnectionProbe(
    private val transport: HttpTransport = HttpTransport(),
    private val visionImage: () -> String = { VisionProbeImage.dataUrl() },
) {

    suspend fun run(
        config: EndpointConfig,
        onStage: (suspend (String) -> Unit)? = null,
    ): ProbeReport {
        val stages = mutableListOf<ProbeStage>()
        fun stage(name: String, ok: Boolean, detail: String) {
            stages += ProbeStage(name, ok, detail)
        }

        val catalog = runCatching {
            onStage?.invoke("Запрашиваю список моделей…")
            withContext(Dispatchers.IO) { ModelCatalog(transport).models(config) }
        }
        val models = catalog.getOrElse { error ->
            stage("models", false, (error as? InferenceError)?.userMessage ?: error.message.orEmpty())
            emptyList()
        }
        if (catalog.isSuccess) {
            stage("models", true, "моделей для чата: ${models.size}")
        }

        val choice = resolveModel(config.model, models.map { it.id })
        if (choice.fallback) {
            stage(
                "model",
                true,
                "модели «" + choice.requested + "» нет на эндпоинте — проверяю «" + choice.model + "»",
            )
        }
        val selected = choice.model
        if (selected.isBlank()) {
            return ProbeReport(
                models = models.map { it.id },
                catalog = models,
                stages = stages,
                error = "Не выбрана модель: укажите model ID вручную",
            )
        }
        val info = models.firstOrNull { it.id == selected }
        val effective = config.copy(model = selected)

        onStage?.invoke("Проверяю генерацию…")
        val generation = runCatching {
            RemoteChatClient(
                effective,
                transport,
                // Проба НЕ блокируется бюджетом (пробить подключение при нуле
                // — легитимный сценарий), НО пишется в учёт origin='probe'
                // (research token-budget codebase-вердикт §7.3).
                origin = AiOrigin.PROBE,
                exemptFromBudget = true,
            ).chat(
                messages = listOf(
                    WireMessage.system("Отвечай одним словом."),
                    WireMessage.user("Ответь словом: работает"),
                ),
                maxTokens = GENERATION_TOKENS,
                temperature = 0.0,
            )
        }
        generation.exceptionOrNull()?.let { error ->
            stage("generation", false, (error as? InferenceError)?.userMessage ?: error.message.orEmpty())
            return ProbeReport(
                models = models.map { it.id },
                catalog = models,
                model = selected,
                stages = stages,
                contextTokens = info?.inputTokens ?: 0,
                error = (error as? InferenceError)?.userMessage ?: error.message,
            )
        }
        val outcome = generation.getOrNull()
        val answered = outcome != null && outcome.content.isNotBlank()
        stage(
            "generation",
            answered,
            when {
                answered -> "${outcome?.elapsedMs} мс"
                outcome?.finishReason.equals("length", true) ->
                    "модель израсходовала бюджет на рассуждение — нужен больший лимит ответа"
                else -> "модель вернула пустой ответ"
            },
        )
        if (!answered) {
            return ProbeReport(
                models = models.map { it.id },
                catalog = models,
                model = selected,
                stages = stages,
                contextTokens = info?.inputTokens ?: 0,
                error = if (outcome?.finishReason.equals("length", true)) {
                    "Модель не дала текст в пределах $GENERATION_TOKENS токенов"
                } else {
                    "Модель вернула пустой ответ"
                },
            )
        }

        onStage?.invoke("Проверяю вызов инструментов…")
        val toolCalling = runCatching {
            val tools = JSONArray().put(
                JSONObject().put("type", "function").put(
                    "function",
                    JSONObject()
                        .put("name", PING_TOOL)
                        .put("description", "Служебная проверка связи. Возвращает «pong».")
                        .put("parameters", JSONObject().put("type", "object").put("properties", JSONObject())),
                ),
            )
            val result = RemoteChatClient(
                effective,
                transport,
                // Проба НЕ блокируется бюджетом (пробить подключение при нуле
                // — легитимный сценарий), НО пишется в учёт origin='probe'
                // (research token-budget codebase-вердикт §7.3).
                origin = AiOrigin.PROBE,
                exemptFromBudget = true,
            ).chat(
                messages = listOf(WireMessage.user("Вызови инструмент $PING_TOOL без аргументов.")),
                tools = tools,
                toolChoice = "auto",
                maxTokens = TOOL_TOKENS,
                temperature = 0.0,
            )
            result.toolCalls.any { it.name == PING_TOOL }
        }
        val toolOk = toolCalling.getOrDefault(false)
        stage(
            "tool_calling",
            toolOk,
            toolCalling.exceptionOrNull()?.let { (it as? InferenceError)?.userMessage ?: it.message.orEmpty() }
                ?: if (toolOk) "модель вызвала инструмент"
                else "модель не вызывает инструменты — ассистент будет работать обычным чатом",
        )

        onStage?.invoke("Проверяю JSON-режим…")
        val jsonMode = runCatching {
            val result = RemoteChatClient(
                effective,
                transport,
                // Проба НЕ блокируется бюджетом (пробить подключение при нуле
                // — легитимный сценарий), НО пишется в учёт origin='probe'
                // (research token-budget codebase-вердикт §7.3).
                origin = AiOrigin.PROBE,
                exemptFromBudget = true,
            ).chat(
                messages = listOf(WireMessage.user("Верни JSON-объект с полем ok=true и больше ничего.")),
                maxTokens = JSON_TOKENS,
                temperature = 0.0,
                responseFormatJson = true,
            )
            runCatching { JSONObject(result.content.trim()) }.isSuccess
        }
        val jsonOk = jsonMode.getOrDefault(false)
        stage(
            "json_mode",
            jsonOk,
            jsonMode.exceptionOrNull()?.let { (it as? InferenceError)?.userMessage ?: it.message.orEmpty() }
                ?: if (jsonOk) "JSON-режим поддерживается" else "JSON-режим не подтверждён",
        )

        // Этап 5 (myfit, ТЗ §7.2 п.6): картинка 400×200 «КБЖУ: 250 ккал»,
        // ожидаем строгий {"kcal":250}. Разбор — VisionProbeSpec (host-тестируем).
        onStage?.invoke("Проверяю vision…")
        val vision = runCatching {
            val image = runCatching(visionImage).getOrElse { error ->
                throw InferenceError.Protocol(
                    "не удалось подготовить тестовое изображение: " +
                        (error.message ?: error.javaClass.simpleName),
                )
            }
            val result = RemoteChatClient(
                effective,
                transport,
                // Проба НЕ блокируется бюджетом (пробить подключение при нуле
                // — легитимный сценарий), НО пишется в учёт origin='probe'
                // (research token-budget codebase-вердикт §7.3).
                origin = AiOrigin.PROBE,
                exemptFromBudget = true,
            ).chat(
                messages = listOf(
                    WireMessage.userWithImages(VisionProbeSpec.PROMPT, listOf(image)),
                ),
                maxTokens = VISION_TOKENS,
                temperature = 0.0,
                responseFormatJson = true,
            )
            VisionProbeSpec.isAnswerCorrect(result.content)
        }
        val visionOk = vision.getOrDefault(false)
        stage(
            "vision",
            visionOk,
            vision.exceptionOrNull()?.let { (it as? InferenceError)?.userMessage ?: it.message.orEmpty() }
                ?: if (visionOk) "модель прочитала «${VisionProbeSpec.LABEL_TEXT}» с картинки"
                else "vision не подтверждён — «Фото этикетки» будет недоступно",
        )

        return ProbeReport(
            models = models.map { it.id },
            catalog = models,
            model = selected,
            generation = true,
            toolCalling = toolOk,
            jsonMode = jsonOk,
            vision = visionOk,
            latencyMs = outcome?.elapsedMs ?: 0,
            contextTokens = info?.inputTokens ?: 0,
            stages = stages,
        )
    }

    companion object {
        /** Служебный tool probe: в myfit — mf_ping (донорский ma_ping переименован). */
        const val PING_TOOL = "mf_ping"

        const val GENERATION_TOKENS = 512
        const val TOOL_TOKENS = 256
        const val JSON_TOKENS = 512
        const val VISION_TOKENS = 256
    }
}
