package ru.myfit.aichat

/**
 * Системный промпт ассистента (ТЗ §7.3). Инструменты описываются словами и
 * текстовым протоколом вызова: wire-слой `:core:inference` массив `tools`
 * пока не переносит (чужой модуль), поэтому вызов — блок
 * [TOOL_FENCE] с JSON, который разбирает [ChatToolLoop].
 */
object ChatPrompts {

    /** Язык fenced-блока tool-вызова в ответе модели. */
    const val TOOL_FENCE = "tool"

    /**
     * Базовый системный промпт. [toolCatalog] — русские описания инструментов
     * реестра (пустая строка — инструментов нет, протокол вызова не предлагается).
     */
    fun systemPrompt(toolCatalog: String): String = buildString {
        appendLine("Ты — ассистент приложения myfit (дневник питания, вес, шаги).")
        appendLine("Отвечай по-русски, коротко и по делу, без эмодзи.")
        appendLine("Числа бери ТОЛЬКО из ответов инструментов, не выдумывай.")
        appendLine("Если данных нет — так и скажи.")
        if (toolCatalog.isNotBlank()) {
            appendLine()
            appendLine("Доступные инструменты:")
            append(toolCatalog.trimEnd())
            appendLine()
            appendLine("Для вызова инструмента выведи блок:")
            appendLine("```" + TOOL_FENCE)
            appendLine("""{"name": "имя_инструмента", "arguments": {"параметр": "значение"}}""")
            appendLine("```")
            appendLine("После получения результата инструмента продолжи ответ.")
            appendLine(
                "Инструмент mf_diary_add только готовит запись: приложение " +
                    "попросит пользователя подтвердить её. Никогда не утверждай, " +
                    "что запись уже сделана.",
            )
        }
    }

    /** Заметка истории после подтверждения пользователем. */
    fun confirmedNote(recordSummary: String): String =
        "Пользователь подтвердил запись в дневник: $recordSummary"

    /** Заметка истории после отмены пользователем. */
    const val CANCELLED_NOTE =
        "Пользователь отменил запись в дневник. Не записывай ничего."
}
