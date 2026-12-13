package ru.myfit.inference

/**
 * Характеристики модели для блока «Выбранная модель» (порт ModelInfo из MyAssist).
 *
 * Потолок контекста берётся из ПОДТВЕРЖДЁННОЙ выбранной модели; характеристики —
 * только подтверждённые (поля `context_length`/аналоги из метаданных — ключи
 * MODEL_INFO_CONTEXT_KEYS ТЗ §7.2 п.4, размеры из суффиксов id), ничего не
 * додумываем.
 */
data class ModelInfo(
    val id: String,
    /** Максимум токенов входа (0 — неизвестен, подтверждённых данных нет). */
    val contextTokens: Int = 0,
    /** «35B (активных ≈3B)» / «8B»; пусто — размер из id не вычитать. */
    val paramsLabel: String = "",
    /** «диалог» или «рассуждающая»; второй — только при флаге в метаданных. */
    val typeLabel: String = "диалог",
) {
    val hasDetails: Boolean get() = contextTokens > 0 || paramsLabel.isNotBlank()

    /** Строка характеристик: только подтверждённые части, без выдумок. */
    fun summaryLine(): String = buildString {
        if (contextTokens > 0) append("контекст: $contextTokens токенов")
        if (paramsLabel.isNotBlank()) {
            if (isNotEmpty()) append(" · ")
            append(paramsLabel)
        }
        append(if (isNotEmpty()) " · " else "")
        append(typeLabel)
    }
}

/** Поля метаданных `/models` с длиной контекста (ТЗ §7.2 п.4, тот же список, что в ModelCatalog). */
internal val MODEL_INFO_CONTEXT_KEYS = listOf(
    "context_length", "max_model_len", "context_window", "context",
    "max_context_length", "max_input_tokens", "n_ctx",
)

/** Флаги рассуждения в метаданных (Ollama: `reasoning: true`). */
private val REASONING_KEYS = listOf("reasoning", "supports_reasoning", "thinking")

/** Полный размер в id: «…-35b…» (граница слова не даёт схлопнуть «a3b» в «3b»). */
private val TOTAL_SIZE_RE = Regex("""\b(\d+(?:\.\d+)?)b\b""")

/** Активные параметры MoE: «…-a3b» (qwen4-35b-a3b, qwen3-30b-a3b и т.п.). */
private val ACTIVE_SIZE_RE = Regex("""-a(\d+(?:\.\d+)?)b\b""")

/**
 * Извлечение характеристик модели из id и метаданных `/models`.
 *
 * Best-effort без выдумок: контекст — только из подтверждённых числовых полей
 * метаданных; размеры — из суффиксов id («-35b», «-a3b»); тип «рассуждающая» —
 * только при флаге `reasoning` в метаданных, иначе «диалог».
 */
fun parseModelInfo(id: String, meta: Map<String, String> = emptyMap()): ModelInfo {
    val lower = id.lowercase()
    val active = ACTIVE_SIZE_RE.find(lower)?.groupValues?.get(1)?.let(::trimSize)
    // \b в TOTAL_SIZE_RE не даёт схлопнуть «a3b» в «3b»: «qwen4-35b-a3b» → 35B + a3B.
    val total = TOTAL_SIZE_RE.find(lower)?.groupValues?.get(1)?.let(::trimSize)
    val paramsLabel = when {
        total != null && active != null -> "${total}B (активных ≈${active}B)"
        total != null -> "${total}B"
        else -> ""
    }
    val context = MODEL_INFO_CONTEXT_KEYS.firstNotNullOfOrNull { key ->
        meta[key]?.toDoubleOrNull()?.toInt()?.takeIf { it > 0 }
    } ?: 0
    val reasoning = REASONING_KEYS.any { key ->
        meta[key]?.trim()?.lowercase() in setOf("true", "1", "yes")
    }
    return ModelInfo(
        id = id,
        contextTokens = context,
        paramsLabel = paramsLabel,
        typeLabel = if (reasoning) "рассуждающая" else "диалог",
    )
}

/** «35.0» → «35», «2.5» → «2.5». */
private fun trimSize(raw: String): String =
    if (raw.endsWith(".0")) raw.dropLast(2) else raw

/**
 * Потолок регулятора контекста: из ПОДТВЕРЖДЁННОЙ выбранной модели, а не из
 * первой в списке. Выбранной нет или её контекст не подтверждён — дефолтный
 * потолок [fallback] (ТЗ §7.2 п.4: fallback 32768).
 */
fun contextLimitFor(selectedId: String, models: List<RemoteModel>, fallback: Int): Int =
    models.firstOrNull { it.id == selectedId.trim() }
        ?.inputTokens
        ?.takeIf { it > 0 }
        ?: fallback

/**
 * Значение регулятора после смены модели: min(прежняя установка, новый потолок)
 * — вверх сама смена модели не разгоняет.
 */
fun clampContextToCap(previous: Int, cap: Int, defaultCap: Int): Int =
    previous.coerceAtMost(cap.takeIf { it > 0 } ?: defaultCap).coerceAtLeast(0)
