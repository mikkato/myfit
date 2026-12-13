package ru.myfit.model

/**
 * Поп-арт палитра ProductImage (UI-док §8.1): 8 плоских контрастных цветов
 * ВНЕ brand-темы (заглушка вне темы — осознанно, в тёмных темах не меняется)
 * + обводка. ARGB Int — чистый Kotlin (:core:model), рисование — consumers.
 */
object MfPopArtPalette {
    val colors: List<Int> = listOf(
        0xFFFF3B6B.toInt(), // розовый
        0xFFFFD400.toInt(), // жёлтый
        0xFF00C2A8.toInt(), // бирюза
        0xFF7B2FF7.toInt(), // фиолет
        0xFFFF7A00.toInt(), // оранжевый
        0xFF0057FF.toInt(), // синий
        0xFFB6FF3B.toInt(), // лайм
        0xFFFF2E93.toInt(), // маджента
    )

    /** Жирная обводка трафарета (не темнеет ни в какой теме). */
    const val OUTLINE: Int = 0xFF111111.toInt()

    /** Стабильный выбор n цветов из палитры по seed (без Random()). */
    fun pick(seed: Int, n: Int = 3): List<Int> {
        val count = n.coerceIn(1, colors.size)
        val h = mix(seed)
        return List(count) { i -> colors[((h ushr (i * 5)) and 0xFF) % colors.size] }
    }

    /** Стабильный 32-битный перемешивающий хеш (FNV-подобный, без stdlib-рандома). */
    fun mix(seed: Int): Int {
        var h = seed xor 0x9E3779B9.toInt()
        h = (h xor (h ushr 13)) * 0xC2B2AE35.toInt()
        h = h xor (h ushr 15)
        return h
    }
}
