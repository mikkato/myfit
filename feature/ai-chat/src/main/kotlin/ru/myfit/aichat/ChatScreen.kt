package ru.myfit.aichat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import ru.myfit.inference.ChatEngine
import ru.myfit.inference.ChatMessage
import ru.myfit.inference.InferenceError
import ru.myfit.inference.Role
import ru.myfit.ui.LocalMfPalette
import ru.myfit.ui.MfEmptyState
import ru.myfit.ui.MfGlyph
import ru.myfit.ui.MfPlateKind
import ru.myfit.ui.MfRadius
import ru.myfit.ui.MfSize
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText
import ru.myfit.ui.MfWarnPlate
import ru.myfit.ui.glassCard

/**
 * Лента чата ассистента (ТЗ §7.3, UI-DOC §3.4): пузыри user/assistant на
 * стеклянной подложке, карточки tool-вызовов (раскрываемые), карточка
 * подтверждения записи в дневник, плашки ошибок incl. канон BUDGET_EXCEEDED.
 *
 * Состояние — remember-владение (ViewModel не тянем: в зависимостях модуля
 * androidx.lifecycle нет, а оркестрация живёт в [ChatToolLoop]). Лента
 * пересоздаётся при смене движка по [ChatEngine.vmKey] (урок донора P-4).
 *
 * Подтверждение записи: mf_diary_add НЕ пишет — реестр возвращает черновик,
 * карточка показывает его, «Подтвердить» дёргает [onConfirmWrite] (проводка
 * к MyFitToolRegistry.commit), «Отмена» продолжает цикл с русской заметкой.
 */

/** Элемент ленты (UI-модель, не движковая). */
sealed interface ChatItem {
    data class User(val text: String) : ChatItem
    data class Assistant(
        val text: String,
        val streaming: Boolean = false,
    ) : ChatItem

    /** Карточка tool-вызова: «что спросила модель» + «что нашла» (раскрывается). */
    data class ToolCard(
        val name: String,
        val argsJson: String,
        val resultJson: String? = null,
    ) : ChatItem

    /** Черновик записи в дневник — ждёт решения пользователя. */
    data class ConfirmWrite(
        val pendingJson: String,
        val resolved: String? = null, // «confirmed» | «cancelled» | текст ошибки
    ) : ChatItem

    /** Ошибка хода диалога (MfWarnPlate ERROR в ленте). */
    data class Error(
        val code: String,
        val message: String,
    ) : ChatItem
}

/**
 * Таб «Ассистент» (M5). [engine] — движок контейнера (chatEngine(): бюджет +
 * эндпоинт уже надеты); null — эндпоинт не настроен, родитель рисует
 * [AssistantEmptyScreen] сам. [toolSource] — реестр myfit-инструментов
 * (MyFitToolRegistry), null — чат без инструментов.
 *
 * Контракт подтверждения: [onConfirmWrite] получает pendingJson черновика из
 * карточки и возвращает JSON итога записи (`{"status":"recorded",...}` или
 * `{"status":"error",...}`) — запись делает ТОЛЬКО этот колбэк.
 * [onRecheckEndpoint] — кнопка «перепроверить эндпоинт» на плашке сетевой
 * ошибки (для BUDGET_EXCEEDED не показывается — чинить лимит, не Wi-Fi).
 */
@Composable
fun ChatScreen(
    engine: ChatEngine?,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    toolSource: ChatToolSource? = null,
    onConfirmWrite: suspend (pendingJson: String) -> String = { "" },
    onRecheckEndpoint: () -> Unit = {},
    // Холдер состояния поверх вкладок (поправка 18.12): null — локальный
    // remember (прежнее поведение, тесты/хосты без холдера).
    cache: ChatScreenCache? = null,
) {
    if (engine == null) {
        AssistantEmptyScreen(
            endpointConfigured = false,
            onOpenSettings = onOpenSettings,
            modifier = modifier,
        )
        return
    }

    val palette = LocalMfPalette.current
    val scope = rememberCoroutineScope()
    // Состояние — через кэш поверх вкладок (поправка 18.12); без кэша —
    // локальный холдер (то же поведение, что прежний remember(vmKey)).
    val state = cache ?: remember { ChatScreenCache() }
    state.ensure(engine.vmKey)
    val chatItems = state.items
    var input by BackedState({ state.input }, { state.input = it })
    var busy by BackedState({ state.busy }, { state.busy = it })
    val listState = rememberLazyListState()

    val loop = remember(engine, toolSource) { ChatToolLoop(engine, toolSource) }
    val systemPrompt = remember(toolSource) {
        ChatPrompts.systemPrompt(toolCatalogOf(toolSource))
    }
    // Движок чата (лента в движковых сообщениях — тот же порядок, что в ленте UI).
    val history = state.history

    fun scrollToBottom() {
        if (chatItems.isNotEmpty()) scope.launch { listState.animateScrollToItem(chatItems.size - 1) }
    }

    /**
     * Прогон шагов цикла в ленту И в движковую историю: текст раундов,
     * tool-результаты (role TOOL) дописываются в [history] — следующий
     * send/continue обязан видеть весь обмен, включая прошлые вызовы.
     */
    fun consume(steps: Flow<ChatStep>) {
        scope.launch {
            busy = true
            var bubble = -1 // индекс текущего стриминг-пузыря ассистента
            try {
                steps.collect { step ->
                    when (step) {
                        is ChatStep.Delta -> {
                            if (bubble < 0) {
                                chatItems += ChatItem.Assistant(step.text, streaming = true)
                                bubble = chatItems.size - 1
                            } else {
                                val old = chatItems[bubble] as ChatItem.Assistant
                                chatItems[bubble] = old.copy(text = old.text + step.text)
                            }
                            scrollToBottom()
                        }
                        is ChatStep.RoundText -> {
                            if (bubble >= 0) {
                                chatItems[bubble] = ChatItem.Assistant(step.text)
                                bubble = -1
                            } else if (step.text.isNotBlank()) {
                                chatItems += ChatItem.Assistant(step.text)
                            }
                            if (step.text.isNotBlank()) {
                                history += ChatMessage(Role.ASSISTANT, step.text)
                            }
                        }
                        is ChatStep.ToolRequested -> {
                            if (bubble >= 0) {
                                chatItems[bubble] = ChatItem.Assistant(
                                    ChatToolLoop.visibleText(
                                        (chatItems[bubble] as ChatItem.Assistant).text,
                                    ),
                                )
                                bubble = -1
                            }
                            chatItems += ChatItem.ToolCard(step.name, step.argsJson)
                            scrollToBottom()
                        }
                        is ChatStep.ToolFinished -> {
                            val index = chatItems.indexOfLast {
                                it is ChatItem.ToolCard && it.name == step.name &&
                                    it.argsJson == step.argsJson && it.resultJson == null
                            }
                            if (index >= 0) {
                                val card = chatItems[index] as ChatItem.ToolCard
                                chatItems[index] = card.copy(resultJson = step.resultJson)
                            }
                            history += ChatMessage(
                                Role.TOOL,
                                ChatContext.clampToolResult(
                                    "результат ${step.name}: ${step.resultJson}",
                                ),
                            )
                            scrollToBottom()
                        }
                        is ChatStep.AwaitingConfirmation -> {
                            if (bubble >= 0) {
                                chatItems[bubble] = ChatItem.Assistant(
                                    ChatToolLoop.visibleText(
                                        (chatItems[bubble] as ChatItem.Assistant).text,
                                    ),
                                )
                                bubble = -1
                            }
                            chatItems += ChatItem.ConfirmWrite(step.pendingJson)
                            scrollToBottom()
                        }
                        is ChatStep.Completed -> {
                            if (bubble >= 0) {
                                chatItems[bubble] = ChatItem.Assistant(step.text)
                                bubble = -1
                            } else if (step.text.isNotBlank()) {
                                chatItems += ChatItem.Assistant(step.text)
                            }
                            if (step.text.isNotBlank()) {
                                history += ChatMessage(Role.ASSISTANT, step.text)
                            }
                            scrollToBottom()
                        }
                        is ChatStep.Failed -> {
                            if (bubble >= 0) {
                                chatItems.removeAt(bubble)
                                bubble = -1
                            }
                            chatItems += ChatItem.Error(step.code, step.message)
                            scrollToBottom()
                        }
                    }
                }
            } finally {
                busy = false
            }
        }
    }

    fun send(text: String) {
        if (text.isBlank() || busy) return
        input = ""
        chatItems += ChatItem.User(text)
        history += ChatMessage(Role.USER, text)
        scrollToBottom()
        consume(loop.run(history.toList(), systemPrompt))
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Шапка экрана (правка аудита 13.12): заголовок + понятный индикатор
        // модели вместо сырого «remote:model @ context».
        // Аудит 14.12 (волна 2): голая зона → стеклянная карточка; gutter s3
        // — тот же, что у ленты и поля ввода (был s4 vs s3).
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = MfSpace.s3)
                .padding(top = MfSpace.s2, bottom = MfSpace.s2)
                .glassCard()
                .padding(horizontal = MfSpace.s3, vertical = MfSpace.s2),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("Ассистент", style = MfText.titleMedium)
            if (busy) {
                Text(
                    "Ассистент печатает…",
                    style = MfText.labelInline,
                    color = Color(palette.onSurfaceVariant),
                )
            } else {
                Text(
                    "Модель: ${engine.id.removePrefix("remote:")}",
                    style = MfText.labelInline,
                    color = Color(palette.onSurfaceVariant),
                )
            }
        }

        if (chatItems.isEmpty()) {
            // Пустое состояние в стеклянной карточке (правка аудита 13.12):
            // не «заброшенный» глиф на голом фоне, а акцентированный блок.
            MfEmptyState(
                glyph = MfGlyph.sparkles,
                text = "Спросите про дневник, нормы или товары — ассистент ответит.",
                modifier = Modifier
                    // Гуттер s3 — общий с лентой и полем ввода (аудит: был s4).
                    .padding(horizontal = MfSpace.s3)
                    .glassCard()
                    .padding(MfSpace.s4),
            )
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = MfSpace.s3),
            verticalArrangement = Arrangement.spacedBy(MfSpace.s2),
            contentPadding = PaddingValues(
                top = MfSpace.s1,
                bottom = MfSpace.s3,
            ),
        ) {
            items(chatItems) { item ->
                when (item) {
                    is ChatItem.User -> UserBubble(item.text)
                    is ChatItem.Assistant -> AssistantBubble(item.text)
                    is ChatItem.ToolCard -> ToolCallCard(item)
                    is ChatItem.ConfirmWrite -> ConfirmWriteCard(
                        item = item,
                        enabled = !busy,
                        onConfirm = {
                            val index = chatItems.indexOf(item)
                            scope.launch {
                                val result = onConfirmWrite(item.pendingJson)
                                val status = draftStatus(result)
                                val note = when {
                                    status == "recorded" ->
                                        ChatPrompts.confirmedNote(draftSummary(item.pendingJson))
                                    status == "error" ->
                                        "Запись не выполнена: ${draftNote(result)}"
                                    else -> ChatPrompts.CANCELLED_NOTE
                                }
                                if (index in chatItems.indices) {
                                    chatItems[index] = item.copy(
                                        resolved = if (status == "recorded") "confirmed"
                                        else if (status == "error") draftNote(result)
                                        else "cancelled",
                                    )
                                }
                                // TOOL-заметку в историю кладёт continueAfterDecision —
                                // здесь не дублируем.
                                consume(loop.continueAfterDecision(history.toList(), systemPrompt, note))
                            }
                        },
                        onCancel = {
                            val index = chatItems.indexOf(item)
                            if (index in chatItems.indices) {
                                chatItems[index] = item.copy(resolved = "cancelled")
                            }
                            // Заметку отмены в историю кладёт continueAfterDecision.
                            consume(
                                loop.continueAfterDecision(
                                    history.toList(), systemPrompt, ChatPrompts.CANCELLED_NOTE,
                                ),
                            )
                        },
                    )
                    is ChatItem.Error -> ErrorRow(
                        code = item.code,
                        message = item.message,
                        onRecheckEndpoint = onRecheckEndpoint,
                        onOpenSettings = onOpenSettings,
                    )
                }
            }
        }

        // Поле ввода + отправка (хит кнопки ≥ hitMin). Аудит 14.12 (волна 2):
        // голая зона → стеклянная карточка (тот же приём, что шапка).
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = MfSpace.s3, vertical = MfSpace.s2)
                .glassCard()
                .padding(horizontal = MfSpace.s3, vertical = MfSpace.s2),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(MfSpace.s2),
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Сообщение ассистенту", style = MfText.bodyMedium) },
                maxLines = 4,
                enabled = !busy,
            )
            // FilledTonal primaryContainer (аудит 13.12): обычная Button при
            // пустом поле выглядела «выключенной» серой — тон различим.
            androidx.compose.material3.FilledTonalButton(
                onClick = { send(input) },
                enabled = !busy && input.isNotBlank(),
                modifier = Modifier.heightIn(min = MfSize.hitMin),
            ) {
                Text("Отправить")
            }
        }
    }
}

/** Статус из JSON-итога реестра (recorded | error | pending_confirmation | прочее). */
private fun draftStatus(json: String): String =
    runCatching { org.json.JSONObject(json).optString("status") }.getOrDefault("")

/** Русская заметка из JSON реестра (note), иначе пустая строка. */
private fun draftNote(json: String): String =
    runCatching { org.json.JSONObject(json).optString("note") }.getOrDefault("")

/** Краткая сводка черновика для заметки истории: «Творог 5%, 150 г, завтрак». */
private fun draftSummary(pendingJson: String): String =
    runCatching {
        val draft = org.json.JSONObject(pendingJson).optJSONObject("draft")
            ?: return@runCatching "запись"
        buildString {
            append(draft.optString("product_name", "продукт"))
            val grams = draft.opt("grams")
            if (grams != null) append(", ${grams} г")
            val meal = draft.optString("meal", "")
            if (meal.isNotBlank()) append(", $meal")
        }
    }.getOrDefault("запись")

@Composable
private fun UserBubble(text: String) {
    val palette = LocalMfPalette.current
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Text(
            text,
            style = MfText.bodyMedium,
            color = Color(palette.onPrimaryContainer),
            modifier = Modifier
                .widthIn(max = 300.dp)
                .padding(start = MfSpace.s6)
                .glassCard(MfRadius.shapeMd)
                .padding(MfSpace.s3),
        )
    }
}

@Composable
private fun AssistantBubble(text: String) {
    val palette = LocalMfPalette.current
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
        Text(
            // markdown-жирный модели → Bold, числа/даты — русская локаль
            // (правка аудита 13.12: «**2466.8 ккал**» больше не светит звёздочками).
            ChatMarkdownLite.render(text.ifBlank { "…" }),
            style = MfText.bodyMedium,
            color = Color(palette.onSurface),
            modifier = Modifier
                .widthIn(max = 320.dp)
                .padding(end = MfSpace.s6)
                .glassCard(MfRadius.shapeMd)
                .padding(MfSpace.s3),
        )
    }
}

/** Человекочитаемые русские ярлыки инструментов для карточки (аудит 13.12). */
internal fun toolLabelRu(name: String): String = when (name) {
    "mf_diary_day" -> "Дневник за день"
    "mf_diary_add" -> "Запись в дневник"
    "mf_norms" -> "Нормы на день"
    "mf_steps" -> "Шаги за дни"
    "mf_product_search" -> "Поиск товара"
    "mf_recipe_calories_remaining" -> "Рецепты под остаток ккал"
    "mf_sleep" -> "Сон за дни"
    "mf_weight" -> "Вес"
    "mf_vitals" -> "Витальные"
    "mf_diary_range" -> "Дневник за период"
    else -> name
}

/**
 * Карточка tool-вызова (ТЗ §7): «что спросила модель» (аргументы) и
 * «что нашла» (результат) — раскрывается по тапу на строке заголовка
 * (хит ≥ hitMin). Без результата — подпись «выполняется…».
 */
@Composable
private fun ToolCallCard(item: ChatItem.ToolCard) {
    val palette = LocalMfPalette.current
    var expanded by remember(item.name, item.argsJson) { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .glassCard(MfRadius.shapeMd)
            .padding(horizontal = MfSpace.s3, vertical = MfSpace.s2),
        verticalArrangement = Arrangement.spacedBy(MfSpace.s1),
    ) {
        TextButton(
            onClick = { expanded = !expanded },
            modifier = Modifier.heightIn(min = MfSize.hitMin),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MfSpace.s2),
            ) {
                MfGlyph(
                    glyph = MfGlyph.chip,
                    desc = "Инструмент",
                    size = MfSize.tabIcon,
                    tint = Color(palette.primary),
                )
                Text(
                    // Ярлык человеческий, не внутреннее mf_* имя (аудит 13.12).
                    (if (item.resultJson == null) "выполняется…" else "готов")
                        .let { "${toolLabelRu(item.name)}: $it" },
                    style = MfText.labelLarge,
                    color = Color(palette.onSurface),
                )
            }
        }
        if (expanded) {
            val args = ChatToolLoop.argsForCard(item.argsJson)
            if (args.isNotBlank()) {
                Text(
                    "Запрос: $args",
                    style = MfText.bodySmall,
                    color = Color(palette.onSurfaceVariant),
                )
            }
            if (item.resultJson != null) {
                Text(
                    "Ответ: ${ChatToolLoop.resultForCard(item.resultJson)}",
                    style = MfText.bodySmall,
                    color = Color(palette.onSurfaceVariant),
                )
            }
        }
    }
}

/** Карточка подтверждения записи в дневник (кнопки ≥ hitMin, после решения — итог). */
@Composable
private fun ConfirmWriteCard(
    item: ChatItem.ConfirmWrite,
    enabled: Boolean,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    val palette = LocalMfPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .glassCard(MfRadius.shapeMd)
            .padding(MfSpace.s3),
        verticalArrangement = Arrangement.spacedBy(MfSpace.s2),
    ) {
        Text("Подтвердить запись в дневник?", style = MfText.titleSmall)
        Text(
            draftSummary(item.pendingJson),
            style = MfText.bodyMedium,
            color = Color(palette.onSurface),
        )
        val note = draftNote(item.pendingJson)
        if (note.isNotBlank()) {
            Text(note, style = MfText.bodySmall, color = Color(palette.onSurfaceVariant))
        }
        when (item.resolved) {
            null -> Row(
                horizontalArrangement = Arrangement.spacedBy(MfSpace.s2),
            ) {
                Button(
                    onClick = onConfirm,
                    enabled = enabled,
                    modifier = Modifier.heightIn(min = MfSize.hitMin),
                ) { Text("Подтвердить") }
                OutlinedButton(
                    onClick = onCancel,
                    enabled = enabled,
                    modifier = Modifier.heightIn(min = MfSize.hitMin),
                ) { Text("Отмена") }
            }
            "confirmed" -> Text(
                "Записано в дневник.",
                style = MfText.bodySmall,
                color = Color(palette.onSurfaceVariant),
            )
            "cancelled" -> Text(
                "Запись отменена.",
                style = MfText.bodySmall,
                color = Color(palette.onSurfaceVariant),
            )
            else -> MfWarnPlate(item.resolved.orEmpty(), kind = MfPlateKind.ERROR)
        }
    }
}

/**
 * Плашка ошибки хода: текст ошибки (канон InferenceError, включая
 * BUDGET_EXCEEDED ux §3.4) + «перепроверить эндпоинт» для сетевых кодов;
 * при бюджете — только «Открыть настройки» (чинить лимит, не связь).
 */
@Composable
private fun ErrorRow(
    code: String,
    message: String,
    onRecheckEndpoint: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(MfSpace.s1)) {
        MfWarnPlate(message, kind = MfPlateKind.ERROR)
        Row(horizontalArrangement = Arrangement.spacedBy(MfSpace.s2)) {
            if (code == InferenceError.BUDGET_EXCEEDED) {
                TextButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.heightIn(min = MfSize.hitMin),
                ) { Text("Открыть настройки") }
            } else {
                TextButton(
                    onClick = onRecheckEndpoint,
                    modifier = Modifier.heightIn(min = MfSize.hitMin),
                ) { Text("Проверить модель ИИ") }
            }
        }
    }
}

/** Каталог инструментов для системного промпта (ru-описания из определений). */
private fun toolCatalogOf(source: ChatToolSource?): String {
    if (source == null) return ""
    return runCatching {
        val definitions = source.definitions()
        buildString {
            for (i in 0 until definitions.length()) {
                val fn = definitions.getJSONObject(i).optJSONObject("function") ?: continue
                appendLine("- ${fn.optString("name")}: ${fn.optString("description")}")
            }
        }
    }.getOrDefault("")
}
