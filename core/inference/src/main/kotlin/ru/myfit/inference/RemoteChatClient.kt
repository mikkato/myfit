package ru.myfit.inference

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader

/**
 * Сообщение в формате чат-протокола OpenAI.
 *
 * v1.1 (vision, ТЗ §5.4/§7.2 п.6): когда [imageDataUrls] непуст, `content`
 * сериализуется мультимодальным массивом `[{type:text}, {type:image_url}, …]`
 * (data-URI base64). Изображения существуют только в границах одного запроса:
 * в persist-историю (ai_messages) уходят placeholders (ТЗ §4.12, см. ChatContext).
 */
data class WireMessage(
    val role: String,
    val content: String?,
    val toolCalls: JSONArray? = null,
    val toolCallId: String? = null,
    /** data-URI (`data:image/jpeg;base64,…`) — только для исходящего запроса. */
    val imageDataUrls: List<String> = emptyList(),
) {
    companion object {
        fun system(text: String) = WireMessage("system", text)
        fun user(text: String) = WireMessage("user", text)
        fun assistant(text: String) = WireMessage("assistant", text)
        fun tool(callId: String, content: String) = WireMessage("tool", content, toolCallId = callId)

        /** Пользовательское сообщение с картинками (vision-probe, §5.4). */
        fun userWithImages(text: String, dataUrls: List<String>) =
            WireMessage("user", text, imageDataUrls = dataUrls)
    }
}

data class ToolCall(val id: String, val name: String, val arguments: String)

data class ChatUsage(val promptTokens: Int = 0, val completionTokens: Int = 0)

data class ChatOutcome(
    val content: String,
    val toolCalls: List<ToolCall> = emptyList(),
    val finishReason: String = "",
    val usage: ChatUsage = ChatUsage(),
    val ttftMs: Long = 0,
    val elapsedMs: Long = 0,
    /**
     * Сколько `data:`-чанков не разобрались как JSON и были пропущены (урок
     * донора F-5). Раньше потеря была без следа: ни в журнале, ни в исходе.
     */
    val malformedChunks: Int = 0,
)

/**
 * Клиент чат-протокола OpenAI: один транспорт, поток и неразрывный режим,
 * сборка `tool_calls` из дельт, отмена по корутине.
 *
 * Бюджет токенов (research token-budget §7.1, слой B): [budgetGate] — страховка
 * перед физическим post (проверка «исчерпан → бросить BudgetExhausted» до байта
 * на проводе); закрывает пробы и будущие прямые вызовы в обход движка.
 * [exemptFromBudget] — диагностика (пробы ConnectionProbe): запрос НЕ блокируется
 * бюджетом (пробить подключение при нуле бюджетов — легитимный сценарий), НО
 * пишется в учёт с origin='probe' (codebase-вердикт §7.3). [origin] — домен
 * учёта по месту вызова (chat/meal_plan/probe/mcp_cycle).
 */
class RemoteChatClient(
    private val config: EndpointConfig,
    private val transport: HttpTransport = HttpTransport(
        connectTimeoutMs = config.connectTimeoutMs,
        readTimeoutMs = config.readTimeoutMs,
    ),
    private val origin: String = AiOrigin.CHAT,
    private val exemptFromBudget: Boolean = false,
    private val budgetGate: BudgetGate? = null,
) {

    suspend fun chat(
        messages: List<WireMessage>,
        tools: JSONArray? = null,
        toolChoice: String? = null,
        maxTokens: Int = config.maxTokens,
        temperature: Double = config.temperature,
        responseFormatJson: Boolean = false,
        onDelta: (suspend (String) -> Unit)? = null,
    ): ChatOutcome = withContext(Dispatchers.IO) {
        val streaming = onDelta != null
        val startedAt = System.currentTimeMillis()
        var effort: String? = config.reasoningEffort
        var thinking: Boolean? = config.enableThinking
        while (true) {
            try {
                return@withContext execute(
                    messages = messages,
                    tools = tools,
                    toolChoice = toolChoice,
                    maxTokens = maxTokens,
                    temperature = temperature,
                    responseFormatJson = responseFormatJson,
                    reasoningEffort = effort,
                    enableThinking = thinking,
                    streaming = streaming,
                    onDelta = onDelta,
                    startedAt = startedAt,
                )
            } catch (error: InferenceError.BadRequest) {
                // Шлюзы по-разному трактуют reasoning_effort и chat_template_kwargs:
                // при отказе параметра снимаем его (сначала thinking, затем effort) и
                // повторяем — содержательный ответ важнее режима.
                val message = error.message.orEmpty()
                if (thinking != null && (message.contains("thinking", true) ||
                        message.contains("template", true))
                ) {
                    thinking = null
                    continue
                }
                if (effort != null && message.contains("reasoning", true)) {
                    effort = null
                    continue
                }
                throw error
            }
        }
        @Suppress("UNREACHABLE_CODE")
        throw InferenceError.Protocol("недостижимое состояние")
    }

    private suspend fun execute(
        messages: List<WireMessage>,
        tools: JSONArray?,
        toolChoice: String?,
        maxTokens: Int,
        temperature: Double,
        responseFormatJson: Boolean,
        reasoningEffort: String?,
        enableThinking: Boolean?,
        streaming: Boolean,
        onDelta: (suspend (String) -> Unit)?,
        startedAt: Long,
    ): ChatOutcome {
        val payload = buildPayload(
            messages, tools, toolChoice, maxTokens, temperature,
            responseFormatJson, reasoningEffort, enableThinking, streaming,
        )
        // Учёт трафика: байты запроса считаем по телу, байты ответа — по фактически
        // прочитанному. Токены — из usage либо оценка (см. ModelUsageRecorder).
        val requestBytes = payload.toString().toByteArray(Charsets.UTF_8).size.toLong()
        // Слой B бюджета (research token-budget §7.1): дешёвая страховка ПЕРЕД
        // post — если месяц уже исчерпан, бросаем BudgetExhausted до байта на
        // проводе (запрос не отправляется и не тратится). Диагностика
        // (exemptFromBudget) не блокируется, но доходит до учёта ниже.
        // Проверка на каждой итерации ретрай-цикла — каждая повторная отправка
        // считается заново (codebase-вердикт §7.3 п.7).
        if (!exemptFromBudget) {
            budgetGate?.exhausted()?.let { throw it }
        }
        val response = transport.post(
            url = EndpointUrl.chatCompletions(config.baseUrl),
            apiKey = config.apiKey,
            body = payload.toString(),
            accept = if (streaming) "text/event-stream" else "application/json",
        )
        // Отмена корутины должна рвать блокирующее чтение сокета.
        val job = currentCoroutineContext().job
        val closer = job.invokeOnCompletion { runCatching { response.close() } }

        try {
            if (!response.isSuccess) throw mapError(response)
            val counted = if (streaming) {
                val counter = ByteCounter()
                val outcome = readStream(response, { delta ->
                    onDelta?.invoke(delta)
                }, startedAt, counter)
                outcome to counter.bytes
            } else {
                val counter = ByteCounter()
                val outcome = readComplete(response, startedAt, counter)
                outcome to counter.bytes
            }
            ModelUsageRecorder.record(
                ModelUsageRecorder.sampleOf(
                    outcome = counted.first,
                    messages = messages,
                    requestBytes = requestBytes,
                    responseBytes = counted.second,
                    origin = origin,
                ),
            )
            return counted.first
        } finally {
            closer.dispose()
            response.close()
        }
    }

    /** Накапливает байты прочитанного тела ответа (UTF-8, как идёт по проводу). */
    private class ByteCounter {
        var bytes: Long = 0L
            private set

        fun add(text: String) {
            bytes += text.toByteArray(Charsets.UTF_8).size.toLong()
        }

        fun add(count: Long) {
            bytes += count
        }
    }

    internal fun buildPayload(
        messages: List<WireMessage>,
        tools: JSONArray?,
        toolChoice: String?,
        maxTokens: Int,
        temperature: Double,
        responseFormatJson: Boolean,
        reasoningEffort: String?,
        enableThinking: Boolean?,
        streaming: Boolean,
    ): JSONObject {
        val array = JSONArray()
        messages.forEach { message -> array.put(toJson(message)) }
        return JSONObject().apply {
            put("model", config.model)
            put("messages", array)
            put("max_tokens", maxTokens)
            put("temperature", temperature)
            if (streaming) {
                put("stream", true)
                put("stream_options", JSONObject().put("include_usage", true))
            } else {
                put("stream", false)
            }
            if (tools != null && tools.length() > 0) {
                put("tools", tools)
                toolChoice?.let { put("tool_choice", it) }
            }
            if (responseFormatJson) {
                put("response_format", JSONObject().put("type", "json_object"))
            }
            reasoningEffort?.takeIf { it.isNotBlank() }?.let { put("reasoning_effort", it) }
            enableThinking?.let {
                put("chat_template_kwargs", JSONObject().put("enable_thinking", it))
            }
        }
    }

    internal fun toJson(message: WireMessage): JSONObject = JSONObject().apply {
        put("role", message.role)
        if (message.imageDataUrls.isEmpty()) {
            put("content", message.content ?: JSONObject.NULL)
        } else {
            // Мультимодальный content (OpenAI vision): текст + image_url-блоки.
            val parts = JSONArray()
            if (!message.content.isNullOrEmpty()) {
                parts.put(JSONObject().put("type", "text").put("text", message.content))
            }
            message.imageDataUrls.forEach { url ->
                parts.put(
                    JSONObject()
                        .put("type", "image_url")
                        .put("image_url", JSONObject().put("url", url)),
                )
            }
            put("content", parts)
        }
        message.toolCalls?.let { put("tool_calls", it) }
        message.toolCallId?.let { put("tool_call_id", it) }
    }

    private suspend fun readComplete(
        response: HttpResponse,
        startedAt: Long,
        counter: ByteCounter,
    ): ChatOutcome {
        val body = response.text()
        counter.add(body)
        val json = runCatching { JSONObject(body) }.getOrElse {
            throw InferenceError.Protocol("ответ не является JSON")
        }
        json.optJSONObject("error")?.let { error ->
            throw InferenceError.BadRequest(nullableStr(error, "message").orEmpty().take(200))
        }
        val choice = json.optJSONArray("choices")?.optJSONObject(0)
            ?: throw InferenceError.Protocol("в ответе нет choices")
        val message = choice.optJSONObject("message") ?: JSONObject()
        val usage = json.optJSONObject("usage")
        return ChatOutcome(
            content = nullableStr(message, "content").orEmpty(),
            toolCalls = parseToolCalls(message.optJSONArray("tool_calls")),
            finishReason = choice.optString("finish_reason"),
            usage = ChatUsage(
                promptTokens = usage?.optInt("prompt_tokens") ?: 0,
                completionTokens = usage?.optInt("completion_tokens") ?: 0,
            ),
            elapsedMs = System.currentTimeMillis() - startedAt,
        )
    }

    private suspend fun readStream(
        response: HttpResponse,
        onDelta: suspend (String) -> Unit,
        startedAt: Long,
        counter: ByteCounter,
    ): ChatOutcome {
        val content = StringBuilder()
        val calls = sortedMapOf<Int, CallDraft>()
        var finish = ""
        var firstTokenAt = 0L
        var usage = ChatUsage()
        var malformed = 0

        // Урок донора F-2: обрыв посреди стрима (RST, обрезанный chunked, таймаут
        // чтения) раньше уходил голым IOException и в UI превращался в «UNEXPECTED».
        // Транспортные сбои чтения маппим в типизированные ошибки — ретрай их распознаёт.
        try {
            response.input().bufferedReader().use { reader: BufferedReader ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val line = reader.readLine() ?: break
                    // Считаем каждую прочитанную строку с переводом: это байты ответа
                    // на проводе, а не только извлечённый текст.
                    counter.add(line)
                    counter.add(1L)
                    if (!line.startsWith("data:")) continue
                    val data = line.removePrefix("data:").trim()
                    if (data.isEmpty()) continue
                    if (data == "[DONE]") break
                    // Урок донора F-5: битый JSON-чанк пропускаем (стрим важнее одного
                    // фрагмента), но не молча: пишем в MfLog без тела (политика журнала —
                    // только размер) и считаем в исходе (ChatOutcome.malformedChunks).
                    val parsed = runCatching { JSONObject(data) }.getOrNull()
                    if (parsed == null) {
                        malformed++
                        MfLog.w("Inference", "битый SSE-чанк пропущен: ${data.length} симв.")
                        continue
                    }
                    val chunk = parsed
                    chunk.optJSONObject("error")?.let { error ->
                        throw InferenceError.Protocol(nullableStr(error, "message").orEmpty().take(200))
                    }
                    chunk.optJSONObject("usage")?.let { item ->
                        usage = ChatUsage(
                            promptTokens = item.optInt("prompt_tokens"),
                            completionTokens = item.optInt("completion_tokens"),
                        )
                    }
                    val choice = chunk.optJSONArray("choices")?.optJSONObject(0) ?: continue
                    val delta = choice.optJSONObject("delta")
                    val text = delta?.let { nullableStr(it, "content") }.orEmpty()
                    if (text.isNotEmpty()) {
                        if (firstTokenAt == 0L) firstTokenAt = System.currentTimeMillis()
                        content.append(text)
                        onDelta(text)
                    }
                    choice.optString("finish_reason").takeIf { it.isNotBlank() }?.let { finish = it }
                    delta?.optJSONArray("tool_calls")?.let { deltas ->
                        for (index in 0 until deltas.length()) {
                            val item = deltas.optJSONObject(index) ?: continue
                            val slot = item.optInt("index", index)
                            val draft = calls.getOrPut(slot) { CallDraft() }
                            item.optString("id").takeIf { it.isNotBlank() }?.let { draft.id = it }
                            val function = item.optJSONObject("function") ?: continue
                            function.optString("name").takeIf { it.isNotBlank() }?.let { draft.name = it }
                            function.optString("arguments").takeIf { it.isNotEmpty() }?.let { draft.arguments.append(it) }
                        }
                    }
                }
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (timeout: java.net.SocketTimeoutException) {
            throw InferenceError.Timeout()
        } catch (io: java.io.IOException) {
            throw InferenceError.Network(io.message ?: "соединение оборвано")
        }

        val list = calls.values.filter { it.name.isNotBlank() }.map { draft ->
            ToolCall(
                id = draft.id.ifBlank { "call_${draft.name}_${draft.arguments.length}" },
                name = draft.name,
                arguments = draft.arguments.toString().ifBlank { "{}" },
            )
        }
        val now = System.currentTimeMillis()
        return ChatOutcome(
            content = content.toString(),
            toolCalls = list,
            finishReason = finish,
            usage = usage,
            ttftMs = if (firstTokenAt > 0) firstTokenAt - startedAt else 0,
            elapsedMs = now - startedAt,
            malformedChunks = malformed,
        )
    }

    /**
     * Android-реализация org.json возвращает строку "null" для JSON-null:
     * первый SSE-чанк role=assistant и tool-call-only сообщения приходят с
     * content:null — без этого «null» уезжал в чат как ответ.
     */
    internal fun nullableStr(o: JSONObject, key: String): String? =
        if (o.isNull(key)) null else o.optString(key)

    private fun parseToolCalls(array: JSONArray?): List<ToolCall> {
        if (array == null) return emptyList()
        val result = mutableListOf<ToolCall>()
        for (index in 0 until array.length()) {
            val call = array.optJSONObject(index) ?: continue
            val function = call.optJSONObject("function") ?: continue
            val name = function.optString("name")
            if (name.isBlank()) continue
            result += ToolCall(
                id = call.optString("id").ifBlank { "call_$index" },
                name = name,
                arguments = function.optString("arguments").ifBlank { "{}" },
            )
        }
        return result
    }

    private fun mapError(response: HttpResponse): InferenceError {
        val body = response.errorText.orEmpty()
        return when (response.status) {
            401, 403 -> InferenceError.Auth()
            429 -> InferenceError.RateLimit(
                response.header("Retry-After")?.trim()?.toIntOrNull() ?: 0,
            )
            404 -> InferenceError.ModelNotFound(config.model)
            400 -> {
                val missingModel = body.contains("model", true) && listOf(
                    "not found", "does not exist", "not exist", "unknown model", "no such model",
                ).any { body.contains(it, true) }
                if (missingModel) InferenceError.ModelNotFound(config.model)
                else InferenceError.BadRequest(body.take(200))
            }
            else -> InferenceError.Server(response.status, body.take(200))
        }
    }

    private class CallDraft {
        var id: String = ""
        var name: String = ""
        val arguments = StringBuilder()
    }
}
