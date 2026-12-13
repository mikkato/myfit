package ru.myfit.scanner

/**
 * Офлайн-разбор кода маркировки «Честный ЗНАК» (ГИС МТ).
 * Порт 1:1 MarkingCodeParser.kt из MyAssist feature/scanner (ТЗ §3.2/§5.1).
 *
 * Формат — GS1 DataMatrix (сканер отдаёт содержимое символа строкой):
 *   <FNC1> 01<GTIN-14> 21<серийный> [<GS>] [8005<МРЦ,6> <GS>] [91<ключ,4> <GS>] 92<криптохвост>
 * короткая структура (молоко/пиво/табак): 01.. 21.. <GS> 93<4 символа>
 *
 * Разделитель секций GS = ASCII 29 (0x1D) — теряется при копировании через
 * буфер обмена, поэтому разбор «введённой вручную» строки может дать warning'i.
 * Проверка криптохвоста (ГОСТ Р 34.10, публичные ключи ЦРПТ закрыты) офлайн
 * невозможна: только серверная верификация True API `POST /cises/check`.
 *
 * Правила ГИС МТ запрещают накапливать и передавать третьим лицам коды
 * идентификации: результат парсинга — для разовой проверки, не для хранения.
 *
 * Источник формата: рекомендации ЦРПТ (docs.crpt.ru), GS1 General Specifications.
 */

/** AI фиксированной длины, которые понимает парсер: AI -> длина значения. */
private val FIXED_AI: Map<String, Int> = mapOf(
    "01" to 14,   // GTIN
    "8005" to 6,  // сумма МРЦ вложенных упаковок, копеек
    "91" to 4,    // идентификатор ключа ЦП (длинная структура)
    "93" to 4,    // короткий код проверки
)

/** AI переменной длины, извлекаемые в явном виде. */
private const val AI_SERIAL = "21"

/** AI длинного криптохвоста (всегда идёт последним). */
private const val AI_TAIL_LONG = "92"

/** Разобранный код маркировки. */
data class MarkingCode(
    /** GTIN из AI 01, 14 цифр; null — если AI 01 отсутствует. */
    val gtin: String?,
    /** Серийный номер (AI 21); вместе с GTIN образует код идентификации (КИ). */
    val serial: String?,
    /** Идентификатор ключа ЦП (AI 91), 4 символа; null в короткой структуре. */
    val keyId: String?,
    /** Длинный криптохвост (AI 92): base64, типовая длина 44 или 88 символов. */
    val cryptoTailLong: String?,
    /** Короткий криптохвост (AI 93): 4 символа. */
    val cryptoTailShort: String?,
    /** Сумма МРЦ вложенных упаковок в копейках (AI 8005), 6 цифр. */
    val mrcKopecks: String?,
    /** true — контрольная цифра GTIN корректна (GS1 mod-10). */
    val gtinChecksumOk: Boolean,
    /** Тип криптохвоста. */
    val tailKind: TailKind,
    /** Предупреждения парсера (диагностика; без значений полей, без PII). */
    val warnings: List<String>,
) {
    enum class TailKind { LONG, SHORT, NONE }

    /** КИ = «01»+GTIN+«21»+серийный, без проверочной части. */
    val codeId: String?
        get() = if (gtin != null && serial != null) "01$gtin" + "21$serial" else null

    /** Похоже на код маркировки ЧЗ: есть GTIN и любой криптохвост. */
    val looksLikeMarkingCode: Boolean
        get() = gtin != null && tailKind != TailKind.NONE
}

/** Результат разбора произвольной отсканированной строки. */
sealed interface MarkingParseResult {
    /** Разобранный GS1-код (без криптохвоста — tailKind = NONE). */
    data class Parsed(val code: MarkingCode) : MarkingParseResult

    /** Розничный штрихкод целиком: EAN-8/UPC-A/EAN-13/GTIN-14. */
    data class PlainGtin(val gtin14: String, val kind: String, val checksumOk: Boolean) :
        MarkingParseResult

    /** Не GS1 и не GTIN. */
    data class Unknown(val reason: String) : MarkingParseResult
}

private const val GS = '\u001D'

/**
 * Разбор строки из сканера:
 *  - GS1 DataMatrix ЧЗ: AI 01 обязателен, 21 — серийный, 92/93 — криптохвост;
 *  - чистый GTIN (8/12/13/14 цифр) — PlainGtin;
 *  - всё остальное — Unknown.
 * Без GS-разделителя серийный номер переменной длины может «съесть» следующие
 * AI — тогда только warning, без падения.
 */
fun parseMarkingCode(raw: String): MarkingParseResult {
    var s = raw.trim()
    if (s.isEmpty()) return MarkingParseResult.Unknown("пустая строка")
    // Идентификаторы символики GS1 от некоторых сканеров (]C1 GS1-128, ]d2/ECC200 DataMatrix).
    if (s.startsWith("]C1") || s.startsWith("]d2") || s.startsWith("]d1")) s = s.substring(3)
    if (s.isEmpty()) return MarkingParseResult.Unknown("пустая строка после префикса символики")

    // Код маркировки обязан начинаться с AI 01 + 14 цифр GTIN.
    if (!(s.length >= 16 && s.startsWith("01") && s.substring(2, 16).all { it.isDigit() })) {
        return parsePlainGtin(s)
    }

    val warnings = mutableListOf<String>()
    var gtin: String? = null
    var serial: String? = null
    var keyId: String? = null
    var tailLong: String? = null
    var tailShort: String? = null
    var mrc: String? = null

    var i = 0
    while (i < s.length) {
        if (s[i] == GS) { i++; continue }
        val ai = nextAi(s, i)
        if (ai == null) {
            warnings += "нераспознанный AI на позиции $i — разбор остановлен"
            break
        }
        val (aiStr, aiLen) = ai
        val v0 = i + aiLen
        when {
            aiStr == AI_TAIL_LONG -> {
                // Длинный криптохвост идёт последним; base64 не содержит GS.
                val rest = s.substring(v0)
                tailLong = rest.substringBefore(GS)
                if (rest.contains(GS)) warnings += "данные после AI 92 игнорированы"
                i = s.length
            }
            FIXED_AI.containsKey(aiStr) -> {
                val len = FIXED_AI.getValue(aiStr)
                if (v0 + len > s.length) {
                    warnings += "AI $aiStr: значение короче $len — разбор остановлен"
                    i = s.length
                } else {
                    val v = s.substring(v0, v0 + len)
                    when (aiStr) {
                        "01" -> gtin = v
                        "8005" -> mrc = v
                        "91" -> keyId = v
                        "93" -> tailShort = v
                    }
                    i = v0 + len
                }
            }
            else -> {
                // AI переменной длины (21 и неизвестные) — значение до GS.
                val end = s.indexOf(GS, v0).let { if (it < 0) s.length else it }
                val v = s.substring(v0, end)
                if (aiStr == AI_SERIAL) serial = v else warnings += "пропущен AI $aiStr"
                i = if (end < s.length) end + 1 else end
            }
        }
    }

    if (gtin == null) return MarkingParseResult.Unknown("нет AI 01 (GTIN)")
    val gtinOk = gtinChecksumOk(gtin)
    if (!gtinOk) warnings += "GTIN: контрольная цифра не сходится"
    if (serial == null) warnings += "нет AI 21 (серийный)"
    val kind = when {
        tailLong != null -> MarkingCode.TailKind.LONG
        tailShort != null -> MarkingCode.TailKind.SHORT
        else -> {
            warnings += "нет криптохвоста (AI 92/93)"
            MarkingCode.TailKind.NONE
        }
    }
    if (tailLong != null && tailLong.length != 44 && tailLong.length != 88) {
        warnings += "криптохвост нетипичной длины ${tailLong.length}"
    }
    return MarkingParseResult.Parsed(
        MarkingCode(
            gtin = gtin,
            serial = serial,
            keyId = keyId,
            cryptoTailLong = tailLong,
            cryptoTailShort = tailShort,
            mrcKopecks = mrc,
            gtinChecksumOk = gtinOk,
            tailKind = kind,
            warnings = warnings.toList(),
        ),
    )
}

/**
 * Определяет AI по префиксу строки на позиции [at]: известный 4-значный (8005)
 * или 2-значный (01/21/91/92/93). Возвращает (AI, длину AI) или null.
 */
private fun nextAi(s: String, at: Int): Pair<String, Int>? {
    if (s.startsWith("8005", at)) return "8005" to 4
    if (at + 2 > s.length) return null
    val two = s.substring(at, at + 2)
    return if (FIXED_AI.containsKey(two) || two == AI_SERIAL || two == AI_TAIL_LONG) two to 2 else null
}

/** Розничный штрихкод целиком: 8/12/13/14 цифр. */
private fun parsePlainGtin(s: String): MarkingParseResult {
    val lenOk = s.length == 8 || s.length == 12 || s.length == 13 || s.length == 14
    if (!lenOk || !s.all { it.isDigit() }) {
        return MarkingParseResult.Unknown("не GS1-маркировка и не GTIN (длина ${s.length})")
    }
    val kind = when (s.length) {
        8 -> "EAN-8/GTIN-8"
        12 -> "UPC-A/GTIN-12"
        13 -> "EAN-13/GTIN-13"
        else -> "GTIN-14"
    }
    return MarkingParseResult.PlainGtin(s.padStart(14, '0'), kind, gtinChecksumOk(s))
}

/** GS1 mod-10 контрольная цифра (GTIN-8/12/13/14: сосед с КЦ имеет вес 3). */
fun gtinChecksumOk(code: String): Boolean {
    if (code.length < 2 || !code.all { it.isDigit() }) return false
    val body = code.dropLast(1)
    val check = code.last().digitToInt()
    var sum = 0
    for (idx in body.indices.reversed()) {
        val pos = body.length - 1 - idx // 0 — сосед с контрольной, вес 3
        sum += body[idx].digitToInt() * (if (pos % 2 == 0) 3 else 1)
    }
    return (10 - sum % 10) % 10 == check
}
