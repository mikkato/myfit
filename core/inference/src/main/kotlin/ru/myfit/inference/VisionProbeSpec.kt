package ru.myfit.inference

import org.json.JSONObject

/**
 * Спецификация vision-пробы (ТЗ §7.2 п.6, v1.1 C-10) — ЧИСТЫЙ код, без Android:
 * генератор картинки ([VisionProbeImage]) отделён от транспорта и от разбора,
 * хост-тесты гоняют разбор эталонных ответов без устройства.
 *
 * Дыра прежней 1×1 PNG-пробы: модель, дропающая image_url, «правильно» угадывала
 * цвет. Новая проба требует прочесть надпись «КБЖУ: 250 ккал» с картинки
 * 400×200 px и вернуть строгий `{"kcal":250}`.
 */
object VisionProbeSpec {

    /** Размер тестовой картинки, px (заморожено ТЗ). */
    const val WIDTH_PX = 400
    const val HEIGHT_PX = 200

    /** Читаемая надпись на картинке (кириллица + цифры — проверяем оба). */
    const val LABEL_TEXT = "КБЖУ: 250 ккал"

    /** Ожидаемый строгий ответ модели. */
    const val EXPECTED_KCAL = 250

    /** Промпт пробы: максимум строгости, ответ — только JSON. */
    const val PROMPT =
        "Прочитай значение ккал с картинки и верни строго JSON вида {\"kcal\":250} " +
            "без пояснений, без markdown."

    /** data-URI-префикс JPEG (картинка кодируется в base64 на устройстве). */
    const val DATA_URI_PREFIX = "data:image/jpeg;base64,"

    /**
     * Разбор ответа vision-пробы: ok — только если в тексте найден JSON-объект
     * с числовым полем `kcal`, равным [EXPECTED_KCAL]. Лишние поля допускаются
     * (строгость — по значению kcal), «да/примерно/250 ккал» без JSON — не ok.
     */
    fun isAnswerCorrect(answer: String): Boolean = parseKcal(answer) == EXPECTED_KCAL

    /**
     * Извлечение `kcal` из ответа: первый `{…}` с разborимым JSON и числовым
     * полем kcal; null — значения нет или оно не число/не match-формат.
     * Обрезка markdown-обёртки ```…``` встроена: модели часто оборачивают JSON.
     */
    fun parseKcal(answer: String): Int? {
        val cleaned = answer.replace("```json", "```").let { text ->
            if (text.startsWith("```") && text.endsWith("```")) {
                text.removeSurrounding("```").trim()
            } else {
                text
            }
        }
        // Сканируем все кандидаты {...}: ответ может быть в обрамлении текста.
        var depth = 0
        var start = -1
        for (index in cleaned.indices) {
            val char = cleaned[index]
            if (char == '{') {
                if (depth == 0) start = index
                depth++
            } else if (char == '}') {
                depth--
                if (depth == 0 && start >= 0) {
                    val candidate = cleaned.substring(start, index + 1)
                    parseKcalObject(candidate)?.let { return it }
                    start = -1
                }
                if (depth < 0) depth = 0
            }
        }
        return null
    }

    private fun parseKcalObject(raw: String): Int? {
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        if (!json.has("kcal")) return null
        // Число или строка-число («"250"»); дробное принимаем только целым значением.
        val value = when (val kcal = json.opt("kcal")) {
            is Number -> kcal.toDouble()
            is String -> kcal.trim().toDoubleOrNull()
            else -> null
        } ?: return null
        return if (value == value.toLong().toDouble()) value.toInt() else null
    }
}
