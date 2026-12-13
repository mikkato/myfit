package ru.myfit.settings

/**
 * Логика ленты «Логов» (чистая, хост-тестируемая): разбор текста журнала на
 * записи «строка-заголовок + продолжения (стектрейс)», фильтр по уровням и
 * подстроке, ru-форматирование счётчиков.
 *
 * Формат строки-заголовка — контракт RingFileLogger:
 * `2026-12-13 19:30:01.234 D/SKAN: текст`.
 */
data class LogEntry(val level: Char?, val lines: List<String>) {

    /** Полнотекст записи (для отображения/копирования/экспорта). */
    fun text(): String = lines.joinToString("\n")
}

object LogFeed {

    /** Заголовок записи: ISO-метка + `У/ТЕГ:` (уровень V/D/I/W/E). */
    private val headerRegex = Regex(
        """^\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}\.\d{3} ([VDIWE])/.*$""",
    )

    /** Текст журнала → записи; строки без заголовка — продолжения/сироты. */
    fun parse(text: String): List<LogEntry> {
        if (text.isBlank()) return emptyList()
        val entries = mutableListOf<MutableList<String>>()
        val levels = mutableListOf<Char?>()
        text.lineSequence().filter { it.isNotEmpty() }.forEach { line ->
            val match = headerRegex.matchEntire(line)
            if (match != null) {
                entries += mutableListOf(line)
                levels += match.groupValues[1][0]
            } else if (entries.isNotEmpty()) {
                entries.last() += line
            } else {
                entries += mutableListOf(line)
                levels += null
            }
        }
        return entries.mapIndexed { i, lines -> LogEntry(levels[i], lines) }
    }

    /**
     * Фильтр: [levels] пусто — все уровни; иначе записи только этих уровней
     * (сирые строки без уровня при активном фильтре уровней скрываются).
     * [query] — регистронезависимая подстрока по полному тексту записи.
     */
    fun filter(entries: List<LogEntry>, levels: Set<Char>, query: String): List<LogEntry> {
        val q = query.trim()
        return entries.filter { entry ->
            (levels.isEmpty() || entry.level in levels) &&
                (q.isEmpty() || entry.text().contains(q, ignoreCase = true))
        }
    }

    /** Записи → текст ленты (по одному блоку на запись, \n между). */
    fun render(entries: List<LogEntry>): String =
        entries.joinToString("\n") { it.text() }

    /** Размер в человеческом ru-виде: «812 байт», «340 КБ», «1,2 МБ». */
    fun formatRuBytes(bytes: Long): String = when {
        bytes >= 1_000_000L -> {
            val whole = bytes / 1_000_000L
            val tenth = (bytes % 1_000_000L) / 100_000L
            "$whole,$tenth МБ"
        }
        bytes >= 1_000L -> "${bytes / 1000L} КБ"
        else -> "$bytes байт"
    }

    /** «1 строка / 2 строки / 5 строк» — русские падежи счётчика. */
    fun formatRuLines(count: Int): String {
        val tens = count % 100
        val units = count % 10
        return when {
            tens in 11..14 -> "$count строк"
            units == 1 -> "$count строка"
            units in 2..4 -> "$count строки"
            else -> "$count строк"
        }
    }
}
