package ru.myfit.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.PasswordVisualTransformation
import kotlinx.coroutines.launch
import ru.myfit.ui.FormSection
import ru.myfit.ui.LocalMfPalette
import ru.myfit.ui.MfPlateKind
import ru.myfit.ui.MfRadius
import ru.myfit.ui.MfSize
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText
import ru.myfit.ui.MfWarnPlate

/**
 * Экран создания/правки одного LLM-эндпоинта (ТЗ §7.2, UX заморожен):
 * baseUrl + ключ → «Проверить» (пятиэтапная проба с живым прогрессом) →
 * выбор модели из каталога ТОЛЬКО после успешной пробы → сохранение.
 *
 * feature:settings не зависит от :core:inference (тот же контракт, что у
 * AiBudgetScreen): проба запускается колбэком [runProbe] — :app оборачивает
 * `ConnectionProbe.run(config, onStage)` и конвертирует `ProbeReport` в
 * [ProbeOutcomeUi] (включая готовые `capabilities_json`/`last_probe_json`).
 * Пустой [LlmEndpointDraft.apiKey] означает «не менять сохранённый ключ» —
 * открытый ключ хранилища :app подставляет сам.
 *
 * Имя эндпоинта отдельным полем НЕ вводится: в схеме `llm_endpoints` (ТЗ §4.10)
 * колонки имени нет, эндпоинт идентифицируется адресом.
 */

/** Одна стадия пробы для UI (зеркало ProbeStage из :core:inference). */
data class ProbeStageUi(val name: String, val ok: Boolean, val detail: String)

/** Модель из каталога эндпоинта для UI (зеркало RemoteModel, подтверждённые поля). */
data class ProbeModelUi(
    val id: String,
    /** Подтверждённый контекст из метаданных (0 — не подтверждён). */
    val contextTokens: Int = 0,
    val reasoning: Boolean = false,
)

/** Итог пробы, который :app отдаёт экрану после [EndpointSetupScreen.runProbe]. */
data class ProbeOutcomeUi(
    /** Генерация подтверждена (ProbeReport.ok). */
    val ok: Boolean,
    /** Модель, которой реально проверяли (с учётом fallback). */
    val model: String,
    /** Запрошенной модели нет на эндпоинте — проверяли первую доступную. */
    val fallback: Boolean = false,
    /** Модель, которая была указана до пробы. */
    val requestedModel: String = "",
    val catalog: List<ProbeModelUi> = emptyList(),
    val toolCalling: Boolean = false,
    val jsonMode: Boolean = false,
    val vision: Boolean = false,
    /** Все завершённые стадии (в порядке выполнения, включая служебную «model»). */
    val stages: List<ProbeStageUi> = emptyList(),
    /** Готовый capabilities_json (ProbeReport.toJson). */
    val capabilitiesJson: String = "",
    /** Готовый last_probe_json (ProbeReport.toJson). */
    val probeJson: String = "",
    /** finishReason == length: модель потратила бюджет на рассуждение. */
    val lengthExhausted: Boolean = false,
    val error: String? = null,
)

/** Что экран отдаёт на сохранение (:app пишет update/add + saveProbeResult). */
data class LlmEndpointDraft(
    val baseUrl: String,
    /** Пустая строка — сохранённый ключ не менять. */
    val apiKey: String,
    val model: String,
    val contextWindow: Int,
    val capabilitiesJson: String,
    val lastProbeJson: String,
    val probed: Boolean,
)

/**
 * Запасной потолок контекста (ТЗ §7.2 п.4). Дубль константы :core:inference
 * осознан: UI-слой feature:settings не зависит от модуля inference.
 */
const val UI_FALLBACK_CONTEXT_WINDOW = 32_768

/** Канонный порядок пяти этапов пробы (ТЗ §7.2 п.2). */
val PROBE_CANONICAL_STAGES = listOf("models", "generation", "tool_calling", "json_mode", "vision")

/** Русские подписи стадий (канон экрана). */
fun probeStageLabel(name: String): String = when (name) {
    "models" -> "Список моделей"
    "model" -> "Выбор модели"
    "generation" -> "Генерация"
    "tool_calling" -> "Вызов инструментов"
    "json_mode" -> "JSON-режим"
    "vision" -> "Vision"
    else -> name
}

/** Отметка завершённой стадии: успех/провал. */
fun probeStageMark(ok: Boolean): String = if (ok) "✓" else "✗"

/** Отметка незавершённой стадии. */
const val PROBE_PENDING_MARK = "…"

/** Одна строка прогресса пробы для отрисовки. */
data class ProbeDisplayLine(val label: String, val mark: String, val detail: String)

/**
 * Строки прогресса пробы: после завершения — фактические стадии с ✓/✗ и
 * деталями; во время работы — канонные пять этапов, текущий (после
 * [startedStages] вызовов onStage) подсвечен словом «выполняется», остальные «…».
 */
fun probeDisplayLines(
    stages: List<ProbeStageUi>,
    startedStages: Int,
    running: Boolean,
): List<ProbeDisplayLine> {
    if (!running && stages.isNotEmpty()) {
        return stages.map {
            ProbeDisplayLine(probeStageLabel(it.name), probeStageMark(it.ok), it.detail)
        }
    }
    return PROBE_CANONICAL_STAGES.mapIndexed { index, name ->
        val done = stages.firstOrNull { it.name == name }
        if (done != null) {
            ProbeDisplayLine(probeStageLabel(name), probeStageMark(done.ok), done.detail)
        } else {
            val detail = if (running && index == startedStages - 1) "выполняется" else ""
            ProbeDisplayLine(probeStageLabel(name), PROBE_PENDING_MARK, detail)
        }
    }
}

/**
 * Регулятор контекста для сохранения: из подтверждённой выбранной модели,
 * иначе — fallback [UI_FALLBACK_CONTEXT_WINDOW] (ТЗ §7.2 п.4).
 */
fun contextWindowFor(model: ProbeModelUi?): Int =
    model?.contextTokens?.takeIf { it > 0 } ?: UI_FALLBACK_CONTEXT_WINDOW

/**
 * Модель на сохранение: выбранная из каталога; если её нет в каталоге после
 * пробы — фактически проверенная [ProbeOutcomeUi.model]; без пробы — ручной ввод.
 * @return пара (модель, применён ли fallback).
 */
fun effectiveModelForSave(
    selected: String?,
    outcome: ProbeOutcomeUi?,
    manual: String,
): Pair<String, Boolean> {
    val choice = selected?.trim().orEmpty()
    if (outcome != null && outcome.ok) {
        if (choice.isNotEmpty() && outcome.catalog.any { it.id == choice }) return choice to false
        return outcome.model to choice.isNotEmpty()
    }
    return choice.ifBlank { manual.trim() } to false
}

/** Плашка честной деградации: tool-calling не подтверждён (ТЗ §7.2 п.6). */
fun toolCallingNote(probed: Boolean, toolCalling: Boolean): String? =
    if (probed && !toolCalling) {
        "Вызов инструментов не подтверждён — ассистент будет работать без инструментов."
    } else {
        null
    }

/** Объяснение finishReason == length (ТЗ §7.2 п.5): рассуждение съело бюджет. */
fun lengthExhaustedNote(): String =
    "Модель израсходовала бюджет на рассуждение и не вернула текст ответа. " +
        "Выберите модель без рассуждения (reasoning-off) или эндпоинт с большим лимитом ответа."

/**
 * Минимальная проверка адреса в форме (полная нормализация — EndpointUrl в
 * :core:inference, здесь только гейт кнопки: схема/хост разборимы).
 */
fun baseUrlLooksValid(raw: String): Boolean {
    val trimmed = raw.trim()
    if (trimmed.isBlank() || trimmed.any(Char::isWhitespace)) return false
    val scheme = trimmed.substringBefore("://", "").lowercase()
    if (trimmed.contains("://") && scheme != "http" && scheme != "https") return false
    val withScheme = if (trimmed.contains("://")) trimmed else "https://$trimmed"
    return runCatching { java.net.URI(withScheme).host?.isNotBlank() == true }.getOrDefault(false)
}

/**
 * Форма эндпоинта с probe-UX. Экран чистый: никаких репозиториев — проба
 * запускается [runProbe] (:app оборачивает ConnectionProbe, onStage приходит
 * живьём), сохранение — [onSave] (:app делает add/update + saveProbeResult:
 * capabilities_json, last_probe_json, last_probe_at, context_window).
 *
 * @param apiKeyMasked маска сохранённого ключа для подсказки («sk-a…»), null — ключа нет.
 * @param runProbe аргументы: baseUrl, apiKey (пусто — «взять сохранённый»),
 *   model, onStage(текст этапа); возвращает итог пробы.
 */
@Composable
fun EndpointSetupScreen(
    initialBaseUrl: String,
    initialModel: String,
    initialContextWindow: Int,
    apiKeyMasked: String?,
    isNew: Boolean,
    runProbe: suspend (
        baseUrl: String,
        apiKey: String,
        model: String,
        onStage: (String) -> Unit,
    ) -> ProbeOutcomeUi,
    onSave: (LlmEndpointDraft) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMfPalette.current
    val scope = rememberCoroutineScope()

    var baseUrl by remember { mutableStateOf(initialBaseUrl) }
    var apiKeyDraft by remember { mutableStateOf("") }
    var manualModel by remember { mutableStateOf(initialModel) }
    var selectedModel by remember { mutableStateOf<String?>(null) }
    var running by remember { mutableStateOf(false) }
    var startedStages by remember { mutableStateOf(0) }
    var progressLine by remember { mutableStateOf("") }
    var outcome by remember { mutableStateOf<ProbeOutcomeUi?>(null) }
    var urlError by remember { mutableStateOf(false) }

    val report = outcome
    val probedOk = report?.ok == true
    val effectiveModel = (selectedModel ?: manualModel).ifBlank { initialModel }
    val lines = probeDisplayLines(
        stages = report?.stages.orEmpty(),
        startedStages = startedStages,
        running = running,
    )
    val modelChoice = effectiveModelForSave(selectedModel, report, manualModel)
    val contextModel = if (probedOk) {
        report?.catalog?.firstOrNull { it.id == modelChoice.first }
    } else {
        null
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(bottom = MfSpace.s4),
        verticalArrangement = Arrangement.spacedBy(MfSpace.s2),
    ) {
        // ── Подключение ──────────────────────────────────────────────────────
        FormSection(title = "Подключение") {
            OutlinedTextField(
                value = baseUrl,
                onValueChange = {
                    baseUrl = it
                    urlError = false
                },
                label = { Text("Адрес эндпоинта") },
                placeholder = { Text("https://example.ru/v1") },
                singleLine = true,
                isError = urlError,
                modifier = Modifier.fillMaxWidth(),
            )
            if (urlError) {
                Text(
                    "Укажите адрес вида https://сервер/путь",
                    style = MfText.bodySmall,
                    color = Color(palette.kcalOver),
                )
            }
            OutlinedTextField(
                value = apiKeyDraft,
                onValueChange = { apiKeyDraft = it },
                label = { Text(if (apiKeyMasked != null) "Новый API-ключ" else "API-ключ") },
                placeholder = {
                    Text(
                        if (apiKeyMasked != null) {
                            "Сохранён $apiKeyMasked — пусто, если не менять"
                        } else {
                            "Пусто — без авторизации (локальный сервер)"
                        },
                    )
                },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                "Ключ хранится в защищённом хранилище устройства и шифруется " +
                    "под запрос, наружу уходит только в запросах к этому адресу.",
                style = MfText.bodySmall,
                color = Color(palette.onSurfaceVariant),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(MfSpace.s2, Alignment.End),
            ) {
                TextButton(
                    onClick = {
                        if (!baseUrlLooksValid(baseUrl)) {
                            urlError = true
                        } else {
                            running = true
                            startedStages = 0
                            progressLine = ""
                            outcome = null
                            scope.launch {
                                val result = runProbe(
                                    baseUrl.trim(),
                                    apiKeyDraft.trim(),
                                    effectiveModel,
                                ) { message ->
                                    progressLine = message
                                    startedStages += 1
                                }
                                outcome = result
                                running = false
                            }
                        }
                    },
                    enabled = !running,
                    modifier = Modifier.height(MfSize.hitMin),
                ) {
                    Text(if (report != null || !isNew) "Перепроверить" else "Проверить")
                }
            }
        }

        // ── Проверка соединения (5 этапов, ТЗ §7.2 п.2) ─────────────────────
        if ((running || report != null) && lines.isNotEmpty()) {
            FormSection(title = "Проверка соединения") {
                lines.forEach { line ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(MfSpace.s2),
                    ) {
                        Text(
                            line.mark,
                            style = MfText.bodyLarge,
                            color = Color(
                                when (line.mark) {
                                    "✓" -> palette.kcalGood
                                    "✗" -> palette.kcalOver
                                    else -> palette.onSurfaceVariant
                                },
                            ),
                        )
                        Column(Modifier.weight(1f)) {
                            Text(line.label, style = MfText.bodyMedium)
                            if (line.detail.isNotBlank()) {
                                Text(
                                    line.detail,
                                    style = MfText.bodySmall,
                                    color = Color(palette.onSurfaceVariant),
                                )
                            }
                        }
                    }
                }
                if (running && progressLine.isNotBlank()) {
                    Text(
                        progressLine,
                        style = MfText.bodySmall,
                        color = Color(palette.onSurfaceVariant),
                    )
                }
                report?.let { done ->
                    if (done.ok && done.fallback) {
                        MfWarnPlate(
                            "Модели «" + done.requestedModel + "» нет на эндпоинте — " +
                                "проверена «" + done.model + "». Выберите модель из каталога ниже.",
                            kind = MfPlateKind.WARN,
                        )
                    }
                    if (done.lengthExhausted) {
                        MfWarnPlate(lengthExhaustedNote(), kind = MfPlateKind.WARN)
                    }
                    if (!done.ok) {
                        MfWarnPlate(done.error ?: "Соединение не работает", kind = MfPlateKind.ERROR)
                    }
                    toolCallingNote(probed = done.ok, toolCalling = done.toolCalling)?.let { note ->
                        Text(
                            note,
                            style = MfText.bodySmall,
                            color = Color(palette.onSurfaceVariant),
                        )
                    }
                    if (done.ok && !done.vision) {
                        Text(
                            "Vision не подтверждён — «Фото этикетки» будет недоступно.",
                            style = MfText.bodySmall,
                            color = Color(palette.onSurfaceVariant),
                        )
                    }
                }
            }
        }

        // ── Модель: выбор из каталога только ПОСЛЕ успешной пробы (ТЗ §7.2 п.3) ──
        FormSection(title = "Модель") {
            val catalog = report?.catalog.orEmpty()
            if (probedOk && catalog.isNotEmpty()) {
                val chosen = selectedModel ?: report?.model.orEmpty()
                catalog.forEach { model ->
                    val selected = model.id == chosen
                    TextButton(
                        onClick = { selectedModel = model.id },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = MfSize.hitMin)
                            .background(
                                Color(
                                    if (selected) palette.secondaryContainer else palette.surfaceContainer,
                                ),
                                MfRadius.shapeSm,
                            ),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                model.id,
                                style = MfText.bodyMedium,
                                color = Color(
                                    if (selected) palette.onSecondaryContainer else palette.onSurface,
                                ),
                            )
                            val meta = buildList {
                                if (model.contextTokens > 0) {
                                    add("контекст: ${model.contextTokens} токенов")
                                }
                                if (model.reasoning) add("рассуждающая")
                            }
                            if (meta.isNotEmpty()) {
                                Text(
                                    meta.joinToString(" · "),
                                    style = MfText.bodySmall,
                                    color = Color(palette.onSurfaceVariant),
                                )
                            }
                        }
                    }
                }
            } else {
                OutlinedTextField(
                    value = manualModel,
                    onValueChange = {
                        manualModel = it
                        selectedModel = null
                    },
                    label = { Text("Model ID вручную") },
                    placeholder = { Text("llama-3.1-8b") },
                    singleLine = true,
                    enabled = !running,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    if (running) {
                        "Каталог появится после проверки соединения."
                    } else {
                        "Каталог станет доступен после успешной проверки; " +
                            "здесь можно задать model ID вручную."
                    },
                    style = MfText.bodySmall,
                    color = Color(palette.onSurfaceVariant),
                )
            }
            Text(
                if (contextModel != null && contextModel.contextTokens > 0) {
                    "Контекст модели: ${contextModel.contextTokens} токенов."
                } else {
                    "Контекст не подтверждён моделью — используется запасный предел " +
                        "$UI_FALLBACK_CONTEXT_WINDOW токенов."
                },
                style = MfText.bodySmall,
                color = Color(palette.onSurfaceVariant),
            )
        }

        // ── Сохранение ───────────────────────────────────────────────────────
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(MfSpace.s2, Alignment.End),
        ) {
            TextButton(
                onClick = {
                    if (!baseUrlLooksValid(baseUrl)) {
                        urlError = true
                    } else {
                        onSave(
                            LlmEndpointDraft(
                                baseUrl = baseUrl.trim(),
                                apiKey = apiKeyDraft.trim(),
                                model = modelChoice.first,
                                contextWindow = if (probedOk) {
                                    contextWindowFor(contextModel)
                                } else {
                                    initialContextWindow.coerceAtLeast(1)
                                },
                                capabilitiesJson = if (probedOk) report?.capabilitiesJson.orEmpty() else "",
                                lastProbeJson = if (probedOk) report?.probeJson.orEmpty() else "",
                                probed = probedOk,
                            ),
                        )
                    }
                },
                enabled = !running,
                modifier = Modifier.height(MfSize.hitMin),
            ) { Text("Сохранить") }
        }
        if (modelChoice.second) {
            Text(
                "Выбранной модели нет в каталоге — будет сохранена проверенная «" +
                    modelChoice.first + "».",
                style = MfText.bodySmall,
                color = Color(palette.onSurfaceVariant),
            )
        }
    }
}
