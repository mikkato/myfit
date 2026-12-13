package ru.myfit.aichat

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight

/**
 * Мини-рендер ответа ассистента (правка аудита 13.12): модель возвращает
 * markdown-жирный `**…**` — в пузыре он показывается жирным, а не звёздочками;
 * числа приводятся к русской локали (точка → запятая, группы тысяч через
 * U+00A0), ISO-дата `ГГГГ-ММ-ДД` → «13 декабря 2026». Парсер сознательно
 * узкий: только bold и числа, без зависимостей.
 */
object ChatMarkdownLite {

    private const val NBSP = "\u00A0"

    private val bold = Regex("\\*\\*(.+?)\\*\\*")

    /** Десятичная дробь с точкой: не в составе версий (0.1.0) и не в датах. */
    private val decimal = Regex("""(?<![\d.,:])\d+\.\d+(?![\d.,:])""")

    /** Целое 5+ знаков для группировки тысяч (4-значные не трогаем — годы). */
    private val longInt = Regex("""(?<![\d.,:])\d{5,}(?![\d.,:])""")

    private val isoDate = Regex("""\b(\d{4})-(\d{2})-(\d{2})\b""")

    private val MONTHS_GEN = listOf(
        "января", "февраля", "марта", "апреля", "мая", "июня",
        "июля", "августа", "сентября", "октября", "ноября", "декабря",
    )

    /** Русские числа и даты в тексте (применяется до разбора bold). */
    fun formatNumbers(text: String): String {
        var s = isoDate.replace(text) { m ->
            val y = m.groupValues[1]
            val mo = m.groupValues[2].toIntOrNull() ?: 0
            val d = m.groupValues[3].toIntOrNull() ?: 0
            if (mo in 1..12 && d in 1..31) "$d${NBSP}${MONTHS_GEN[mo - 1]}${NBSP}$y" else m.value
        }
        s = decimal.replace(s) { m ->
            val parts = m.value.split('.')
            groupThousands(parts[0]) + "," + parts[1]
        }
        s = longInt.replace(s) { m -> groupThousands(m.value) }
        return s
    }

    /** 2466 → «2\u00A0466» (группы по три, U+00A0). */
    private fun groupThousands(digits: String): String =
        digits.reversed().chunked(3).joinToString(NBSP).reversed()

    /** Текст пузыря: русские числа/даты + `**bold**` → FontWeight.Bold. */
    fun render(text: String): AnnotatedString {
        val formatted = formatNumbers(text)
        return buildAnnotatedString {
            var last = 0
            for (m in bold.findAll(formatted)) {
                append(formatted.substring(last, m.range.first))
                pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                append(m.groupValues[1])
                pop()
                last = m.range.last + 1
            }
            append(formatted.substring(last))
        }
    }
}
