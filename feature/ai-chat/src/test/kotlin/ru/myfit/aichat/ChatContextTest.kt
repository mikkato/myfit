package ru.myfit.aichat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.myfit.inference.ChatMessage
import ru.myfit.inference.Role

/**
 * Регулятор контекста (ТЗ §7.4 + v1.1 правило изображений §4.12):
 * replyReserve, trim по бюджету, приоритет выброса image-плейсхолдеров,
 * урезание tool-результатов до 2 КБ.
 */
class ChatContextTest {

    private fun textMessage(text: String, role: Role = Role.USER) =
        ChatMessage(role = role, content = text)

    private fun imageMessage(placeholder: String = ChatContext.LABEL_PHOTO_PLACEHOLDER) =
        ChatMessage(role = Role.USER, content = placeholder, isImagePlaceholder = true)

    @Test
    fun `replyReserve min limit div 4 2048 и пол 256`() {
        assertEquals(256, ChatContext.replyReserveTokens(1024))   // 256 < 2048, но ≥256
        assertEquals(256, ChatContext.replyReserveTokens(512))    // 128 → пол 256
        assertEquals(2048, ChatContext.replyReserveTokens(32_768)) // 8192 → потолок 2048
        assertEquals(2048, ChatContext.replyReserveTokens(1_000_000))
        assertEquals(256, ChatContext.replyReserveTokens(0))
    }

    @Test
    fun `outputBudget коридор 1024__16384`() {
        assertEquals(1024, ChatContext.outputBudget(4096))  // 1024
        assertEquals(1024, ChatContext.outputBudget(1024))  // 256 → пол
        assertEquals(8192, ChatContext.outputBudget(32_768))
        assertEquals(16_384, ChatContext.outputBudget(1_000_000))
    }

    @Test
    fun `tool_результат урезается до 2 КБ с пометкой`() {
        val short = "творог 250 ккал"
        assertEquals(short, ChatContext.clampToolResult(short))
        val long = "x".repeat(5_000)
        val clamped = ChatContext.clampToolResult(long)
        assertTrue(clamped.length <= ChatContext.MAX_TOOL_RESULT_CHARS + "…[обрезано]".length)
        assertTrue(clamped.endsWith("…[обрезано]"))
        assertTrue(clamped.startsWith("xxx"))
    }

    @Test
    fun `trim оставляет хвост влезающий в бюджет`() {
        val history = (1..50).map { textMessage("сообщение номер $it " + "x".repeat(200)) }
        val trimmed = ChatContext.trimHistory(
            history = history,
            systemPrompt = "системный промпт",
            currentTokens = 100,
            contextLimit = 4096,
        )
        assertTrue("хвост короче ленты", trimmed.size < history.size)
        // Порядок сохранён, это именно ХВОСТ.
        assertEquals(history.last().content, trimmed.last().content)
        // Бюджет соблюдён.
        val cost = trimmed.sumOf {
            ChatContext.estimateTokens(it.content) + ChatContext.PER_MESSAGE_TOKENS
        }
        val budget = 4096 - ChatContext.replyReserveTokens(4096) -
            ChatContext.estimateTokens("системный промпт") - 100 - ChatContext.REQUEST_OVERHEAD_TOKENS
        assertTrue("стоимость $cost <= бюджет $budget", cost <= budget)
    }

    @Test
    fun `всегда остаётся минимум одно последнее сообщение`() {
        val huge = textMessage("y".repeat(200_000))
        val history = listOf(textMessage("первое"), huge)
        val trimmed = ChatContext.trimHistory(history, "с", currentTokens = 30_000, contextLimit = 1024)
        assertEquals(1, trimmed.size)
        assertEquals(huge.content, trimmed.single().content)
    }

    @Test
    fun `пустая история даёт пустой результат`() {
        assertEquals(emptyList<ChatMessage>(), ChatContext.trimHistory(emptyList(), "с", 10, 8192))
    }

    @Test
    fun `помещается вся история — trim не трогает`() {
        val history = listOf(textMessage("раз"), textMessage("два"), textMessage("три"))
        val trimmed = ChatContext.trimHistory(history, "с", 10, 32_768)
        assertEquals(history, trimmed)
    }

    @Test
    fun `v1_1 image_плейсхолдеры вырезаются раньше текста`() {
        // Картина: хвост из 3 текстов + 2 плейсхолдеров НЕ влезает целиком,
        // но те же тексты без картинок влезают — trim обязан выкинуть картинки,
        // а не текстовые сообщения.
        val textChunk = "нормы и план " + "x".repeat(1500) // по 478 токенов с надбавкой
        val history = listOf(
            textMessage(textChunk),
            imageMessage(),
            textMessage(textChunk),
            imageMessage(ChatContext.BODY_PHOTO_PLACEHOLDER),
            textMessage("последний вопрос про ужин"),
        )
        // Точная арифметика: полный хвост = 987 токенов, хвост без картинок = 969.
        // Бюджет при limit 1320: 1320 − 330 (reserve) − 0 − 0 − 16 = 974 — между ними.
        val trimmed = ChatContext.trimHistory(
            history = history,
            systemPrompt = "",
            currentTokens = 0,
            contextLimit = 1320,
        )
        assertTrue("картинок не осталось", trimmed.none { it.isImagePlaceholder })
        assertEquals("три текста сохранены", 3, trimmed.size)
        assertEquals("последний вопрос про ужин", trimmed.last().content)
    }

    @Test
    fun `image_плейсхолдер помеченный не мешает когда бюджет велик`() {
        val history = listOf(textMessage("раз"), imageMessage(), textMessage("два"))
        val trimmed = ChatContext.trimHistory(history, "с", 10, 32_768)
        // Бюджет позволяет всё — плейсхолдеры не выкидываются просто так.
        assertEquals(history, trimmed)
    }

    @Test
    fun `estimatePrompt считает все сообщения и надбавки`() {
        val prompt = ChatContext.estimatePrompt(
            "системный",
            listOf(textMessage("привет"), textMessage("ответ", Role.ASSISTANT)),
        )
        val expected = ChatContext.estimateTokens("системный") +
            ChatContext.estimateTokens("привет") + ChatContext.PER_MESSAGE_TOKENS +
            ChatContext.estimateTokens("ответ") + ChatContext.PER_MESSAGE_TOKENS +
            ChatContext.REQUEST_OVERHEAD_TOKENS
        assertEquals(expected, prompt)
        // Пустой промпт — только надбавки.
        assertEquals(ChatContext.REQUEST_OVERHEAD_TOKENS, ChatContext.estimatePrompt("", emptyList()))
    }

    @Test
    fun `placeholder константы соответствуют ТЗ`() {
        assertEquals("[фото этикетки]", ChatContext.LABEL_PHOTO_PLACEHOLDER)
        assertEquals("[фото тела]", ChatContext.BODY_PHOTO_PLACEHOLDER)
        assertEquals(2_048, ChatContext.MAX_TOOL_RESULT_CHARS)
    }
}
