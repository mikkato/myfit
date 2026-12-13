package ru.myfit.inference

import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Регулятор контекста чата ассистента (ТЗ §7.4; порт ChatContext из
 * `feature/chat` донора в `:core:inference`).
 *
 * ОТКЛОНЕНИЕ ОТ ТЗ (явное): ТЗ §7.4 размещает порт в `:feature:ai-chat`, но
 * этот модуль мне не принадлежит (wave-контракт: владею только core/inference
 * и core/mcp). Логика чистая и зависит только от [ChatMessage]; при переносе в
 * `:feature:ai-chat` родителем файл переезжает без изменений.
 *
 * Правила myfit v1.1 (ТЗ §4.12, правило C-MINOR):
 *  - base64-изображения в историю (ai_messages) НЕ попадают — вместо них
 *    placeholder-текст ([imagePlaceholder]);
 *  - [trimHistory] вырезает image-плейсхолдеры раньше текста: при нехватке
 *    бюджета сначала отбрасываются сообщения с `isImagePlaceholder=true`,
 *    только затем — старые текстовые.
 *
 * Tool-результаты (ответы OFF/ВВ) в историю кладутся урезанными до
 * [MAX_TOOL_RESULT_CHARS] (2 КБ, ТЗ §7.4).
 */
object ChatContext {

    /** Служебная надбавка протокола на сообщение (роли, разделители). */
    const val PER_MESSAGE_TOKENS = 4

    /** Надбавка на разметку запроса целиком. */
    const val REQUEST_OVERHEAD_TOKENS = 16

    /** Tool-результат в историю — не больше 2 КБ (ТЗ §7.4). */
    const val MAX_TOOL_RESULT_CHARS = 2_048

    /** Placeholder вместо base64-картинки в persist-истории (ТЗ §4.12). */
    const val IMAGE_PLACEHOLDER = "[фото]"

    /** Плейсхолдеры по типам (подписи соответствуют ТЗ §4.12/§5.4/§5.5). */
    const val LABEL_PHOTO_PLACEHOLDER = "[фото этикетки]"
    const val BODY_PHOTO_PLACEHOLDER = "[фото тела]"

    /** Оценка токенов: ~3.2 char/token (та же эвристика, что UsageEstimate). */
    fun estimateTokens(text: String): Int {
        if (text.isEmpty()) return 0
        return ceil(text.length / UsageEstimate.CHARS_PER_TOKEN).toInt() + 1
    }

    /**
     * Оценка промпта ЦЕЛИКОМ: системный промпт + все исходящие сообщения
     * (история плюс текущий запрос) — именно так их видит сервер.
     */
    fun estimatePrompt(systemPrompt: String, messages: List<ChatMessage>): Int =
        estimateTokens(systemPrompt) +
            messages.sumOf { estimateTokens(it.content) + PER_MESSAGE_TOKENS } +
            REQUEST_OVERHEAD_TOKENS

    /** Резерв на ответ: min(limit/4, 2048), но не меньше 256 (ТЗ §7.4). */
    fun replyReserveTokens(contextLimit: Int): Int =
        minOf(contextLimit / 4, 2_048).coerceAtLeast(256)

    /**
     * Tool-результат для укладки в историю: урезан до 2 КБ с русской пометкой
     * об обрезке (ТЗ §7.4).
     */
    fun clampToolResult(text: String): String =
        if (text.length <= MAX_TOOL_RESULT_CHARS) text
        else text.take(MAX_TOOL_RESULT_CHARS) + "…[обрезано]"

    /**
     * Усечение истории по бюджету: оставляем ХВОСТ ленты такой длины, чтобы
     * системный промпт + история + текущий запрос + резерв ответа влезли в окно.
     * history передаётся без текущего запроса; текущий учитывается через
     * currentTokens. Всегда остаётся не менее одного последнего сообщения —
     * молча обнулять ленту хелпер не имеет права.
     *
     * v1.1: image-плейсхолдеры вырезаются раньше текста — сначала из
     * кандидата-хвоста убираются сообщения `isImagePlaceholder`, и только если
     * текста всё ещё не хватает, хвост укорачивается по бюджету.
     */
    fun trimHistory(
        history: List<ChatMessage>,
        systemPrompt: String,
        currentTokens: Int,
        contextLimit: Int,
    ): List<ChatMessage> {
        val budget = contextLimit - replyReserveTokens(contextLimit) -
            estimateTokens(systemPrompt) - currentTokens - REQUEST_OVERHEAD_TOKENS
        if (budget <= 0) return history.takeLast(1)

        // Вся лента влезает — ничего не трогаем.
        val full = takeWithinBudget(history, budget)
        if (full.size == history.size) return full

        // Шаг 1 (v1.1): плейсхолдеры картинок дешевле выбросить первыми —
        // пробуем хвост только из текстовых сообщений.
        val withoutImages = takeWithinBudget(history.filterNot { it.isImagePlaceholder }, budget)
        if (withoutImages.isNotEmpty()) return withoutImages

        // Шаг 2: текстового хвоста нет (или всё картинки) — стандартный трим
        // по всей ленте; всегда остаётся ≥1 последнего.
        return if (full.isEmpty()) history.takeLast(1) else full
    }

    /** Хвост списка, влезающий в [budget] токенов (порядок сохранён). */
    private fun takeWithinBudget(messages: List<ChatMessage>, budget: Int): List<ChatMessage> {
        var used = 0
        val kept = ArrayList<ChatMessage>()
        for (message in messages.asReversed()) {
            val cost = estimateTokens(message.content) + PER_MESSAGE_TOKENS
            if (used + cost > budget) break
            used += cost
            kept.add(message)
        }
        return kept.asReversed()
    }

    /**
     * Бюджет выходного токена из окна модели: contextLimit/4 в коридоре
     * 1024..16384 (ТЗ §7.4: outputBudget).
     */
    fun outputBudget(contextLimit: Int): Int =
        (contextLimit / 4).coerceIn(1_024, 16_384)

    /**
     * Бюджет истории агента в символах из окна модели (~0.6 окна — урок
     * донора C6 вместо захардкоженных 100 000 символов).
     */
    fun agentHistoryChars(contextWindow: Int): Int =
        (tokensToChars((contextWindow * 0.6).toInt())).coerceAtLeast(8_000)

    /** Пересчёт токенов в символы по той же эвристике 3.2 char/token. */
    fun tokensToChars(tokens: Int): Int =
        (tokens * UsageEstimate.CHARS_PER_TOKEN).roundToInt()
}
