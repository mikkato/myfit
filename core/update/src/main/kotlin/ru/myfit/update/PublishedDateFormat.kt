package ru.myfit.update

/**
 * Русская дата релиза: GitHub присылает `published_at` в ISO-8601 UTC
 * («2026-12-01T10:00:00Z») — экран показывает «1 декабря 2026». Разбор
 * ручной (без java.time-зоны: дата UTC — дата и в подписи, таймзоны нет).
 */
object PublishedDateFormat {

    private val MONTHS_RU = listOf(
        "января", "февраля", "марта", "апреля", "мая", "июня",
        "июля", "августа", "сентября", "октября", "ноября", "декабря",
    )

    private const val NBSP = "\u00A0"

    /** «2026-12-01T10:00:00Z» → «1 декабря 2026»; неразумный вход → null. */
    fun formatRu(isoUtc: String): String? {
        // Формат: YYYY-MM-DDThh:mm:ssZ (допустимы . millis и смещение +hh:mm).
        val m = Regex("^(\\d{4})-(\\d{2})-(\\d{2})T\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?(Z|[+-]\\d{2}:\\d{2})$")
            .matchEntire(isoUtc.trim()) ?: return null
        val year = m.groupValues[1].toInt()
        val month = m.groupValues[2].toInt()
        val day = m.groupValues[3].toInt()
        if (month !in 1..12 || day !in 1..31) return null
        return "$day${NBSP}${MONTHS_RU[month - 1]}${NBSP}$year"
    }
}
