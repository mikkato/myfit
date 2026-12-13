package ru.myfit.aichat

/**
 * Заглушка M1 (ТЗ §12/M5): экран чата с ассистентом + порт ChatContext
 * (регулятор контекста, ~3.2 char/token, trimHistory/replyReserve — константы
 * заморожены ТЗ §7.4). Пустое состояние «Добавьте эндпоинт в Настройках».
 */
object AiChatPlaceholder {
    const val MILESTONE = "M5"

    // Константы регулятора контекста (ТЗ §7.4) — фиксируем в M1, использует M5.
    const val PER_MESSAGE_TOKENS = 4
    const val REQUEST_OVERHEAD_TOKENS = 16
    const val CHARS_PER_TOKEN = 3.2
}
