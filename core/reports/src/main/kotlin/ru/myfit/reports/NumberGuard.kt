package ru.myfit.reports

import ru.myfit.inference.MfLog

/**
 * Валидатор чисел прозы (R-2, §2.4): все числовые токены прозы обязаны
 * присутствовать в dataLines секции (сравнение после нормализации
 * «1 234,5»/«1 234.5»/«1234,5»→1234.5, допуск ±0.05). Чужое число заменяется
 * словом «(проверьте в данных)»; падать нельзя — любой сбой возвращает dry-или
 * исходный текст (худший исход валидатора = dry-текст секции).
 */
object NumberGuard {

    /** Замена отклонённого числа (§2.4). */
    const val REPLACEMENT = "(проверьте в данных)"

    /**
     * Проверка [prose] против [dataLines]. Возвращает прозу с вычищенными
     * чужими числами; логит каждое отклонение MfLog.w("Reports", ...).
     */
    fun sanitize(prose: String, dataLines: String): String {
        val allowed = runCatching { numbersIn(dataLines) }.getOrDefault(emptySet())
        val dates = dateRegions(prose)
        val rejected = mutableListOf<String>()
        val cleaned = runCatching {
            NUMBER_TOKEN.replace(prose) { match ->
                // Числа внутри дат/времени (07.12.2026, 18:30) — не метрики:
                // ложные срабатывания не нужны, даты периода разрешены (§1.4).
                if (dates.any { it.first <= match.range.first && match.range.last <= it.last }) {
                    match.value
                } else {
                    val v = normalize(match.value)
                    if (v != null && allowed.any { kotlin.math.abs(it - v) <= TOLERANCE }) {
                        match.value
                    } else {
                        rejected += match.value
                        REPLACEMENT
                    }
                }
            }
        }.getOrDefault(prose)
        rejected.forEach {
            MfLog.w("Reports", "число \"$it\" не найдено в brief секции, заменено на «$REPLACEMENT»")
        }
        return cleaned
    }

    /** True, если вся проза чистая (все числа есть в brief) — без правок. */
    fun verify(prose: String, dataLines: String): Boolean = sanitize(prose, dataLines) == prose

    /**
     * Числовые токены текста: «2 500», «1 234,5», «79,3», «10». Трёхзначные
     * без разделителя («2026» в дате) — тоже токены; даты периода разрешены,
     * потому что сами лежат в brief (meta/period строки включает composer).
     */
    fun numbersIn(text: String): Set<Double> =
        NUMBER_TOKEN.findAll(text).mapNotNull { normalize(it.value) }.toSet()

    /** «1 234,5»/«1 234.5»/«1234,5»/«-2,5» → 1234.5; мусор → null. */
    fun normalize(token: String): Double? {
        val cleaned = token.trim()
            .replace("\u00A0", "")      // nbsp-группировка
            .replace(" ", "")
            .replace(',', '.')
        if (cleaned.isEmpty() || cleaned == "-" || cleaned == ".") return null
        return cleaned.toDoubleOrNull()
    }

    /** Допуск сравнения (§2.4). */
    private const val TOLERANCE = 0.05

    /** Даты ru-формата и время HH:mm — маскируются от токенизации. */
    private val DATE_TIME_TOKEN = Regex("""\d{1,2}\.\d{1,2}(\.\d{2,4})?|\d{1,2}:\d{2}""")

    private fun dateRegions(text: String): List<IntRange> =
        DATE_TIME_TOKEN.findAll(text).map { it.range }.toList()

    /**
     * Токен: число с группировкой пробелом/nbsp каждые 3 («2 500», «1 234,5»)
     * или обычное с дробной частью через «,»/«.» (§2.4: \d+[.,]?\d* + поддержка
     * группировки ради A-2). Минус не входит: «-1,2 кг/нед» даёт токен 1,2 —
     * симметрично fmt-канону brief. Даты периода разрешены, т.к. лежат в brief.
     */
    private val NUMBER_TOKEN = Regex("""\d{1,3}(?:[\u00A0 ]\d{3})+(?:[.,]\d+)?|\d+(?:[.,]\d+)?""")
}
