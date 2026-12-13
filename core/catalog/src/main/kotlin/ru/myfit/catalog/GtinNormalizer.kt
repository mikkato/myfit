package ru.myfit.catalog

import ru.myfit.scanner.MarkingParseResult
import ru.myfit.scanner.gtinChecksumOk
import ru.myfit.scanner.parseMarkingCode

/**
 * Результат нормализации: код в виде, пригодном как ключ БД/OFF-cache,
 * флаг контрольной цифры (предупреждение, не блокировка — миримся с кривыми
 * кодами производителей, ТЗ §5.2) и признак «пришёл из кода маркировки ЧЗ».
 */
data class Normalized(
    val code: String,
    val checksumOk: Boolean,
    val wasChz: Boolean,
)

/**
 * Нормализация GTIN по замороженным правилам OFF (ТЗ §5.2):
 *  - EAN-8 храним как есть (OFF ключует 8-значные товары их кодом);
 *  - UPC-A (12) → EAN-13 ведущим 0;
 *  - ≤7 значащих цифр после снятия ведущих нулей → паддинг до 8;
 *    9–12 цифр → паддинг до 13;
 *  - GTIN-14 со ведущим 0 → 13 цифр (снять ведущий 0);
 *  - ЧЗ DataMatrix: [parseMarkingCode] даёт AI(01) GTIN, ведущий 0 снимается;
 *    криптохвост никогда не возвращается (правило ГИС МТ);
 *  - префикс 200 (внутренние коды без баркода) → null — не ищем и не создаём;
 *  - нецифровые строки (URL и прочий мусор) → null.
 *
 * Важно: в API OFF запрос шлём как отсканировано (сервер нормализует сам),
 * нормализованный вид — только ключ БД/off_cache (ТЗ §5.2, оба правила).
 */
object GtinNormalizer {

    fun normalize(raw: String): Normalized? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null

        // ЧЗ/структурированный GS1: берём AI(01) GTIN, отбрасывая серийник и
        // криптохвост (не сохраняем и не пересылаем, ТЗ §5.1 п.2).
        val marking = parseMarkingCode(trimmed)
        if (marking is MarkingParseResult.Parsed) {
            val gtin14 = marking.code.gtin ?: return null
            val stripped = if (gtin14.length == 14 && gtin14.startsWith("0")) gtin14.substring(1) else gtin14
            return finish(stripped, wasChz = true)
        }
        if (marking is MarkingParseResult.PlainGtin) {
            // 8/12/13/14 цифр — парсер уже проверил цифровость. Работаем с
            // исходной строкой: gtin14 у PlainGtin забит паддингом, а EAN-8
            // обязан остаться 8-значным (ключ OFF для него — короткий код).
            return finish(trimmed, wasChz = false)
        }
        // Unknown: пустой escape hatch — только если строка цифры (ручной ввод).
        if (trimmed.all { it.isDigit() }) return finish(trimmed, wasChz = false)
        return null
    }

    /** Строка-код или null (удобство для call sites, где флаг не нужен). */
    fun normalizeCode(raw: String): String? = normalize(raw)?.code

    private fun finish(digits: String, wasChz: Boolean): Normalized? {
        if (digits.isEmpty() || !digits.all { it.isDigit() }) return null
        val core = digits.trimStart('0')
        if (core.isEmpty()) return null // весь ноль — не товар
        val code = when (digits.length) {
            8 -> digits                      // EAN-8 — как есть
            13 -> digits                     // EAN-13 — как есть
            12 -> "0$digits"                 // UPC-A → EAN-13
            14 -> digits                     // GTIN-14 без ведущего 0 — как есть
            else -> when {
                core.length <= 7 -> core.padStart(8, '0')
                core.length in 9..12 -> core.padStart(13, '0')
                core.length == 8 -> core.padStart(8, '0')
                core.length == 13 -> core
                else -> return null
            }
        }
        // Внутренние коды OFF (префикс 200) — не создаём, при встрече не ищем.
        // Проверяем и итоговый код, и ядро: паддинг ведущими нулями не должен
        // прятать «200…» от фильтра.
        if (code.startsWith("200") || core.startsWith("200")) return null
        return Normalized(code = code, checksumOk = gtinChecksumOk(code), wasChz = wasChz)
    }
}
