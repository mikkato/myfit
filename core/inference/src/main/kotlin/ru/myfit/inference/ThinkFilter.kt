package ru.myfit.inference

/**
 * Отбрасывает блок рассуждений `<think>…</think>`, который некоторые модели
 * печатают перед ответом (порт ThinkFilter из MyAssist). Работает потоково:
 * не держит весь ответ в памяти и не задерживает текст больше чем на длину тега.
 */
internal class ThinkFilter(
    private val emit: (String) -> Unit,
) {
    private val buffer = StringBuilder()
    private var inside = false

    fun feed(text: String) {
        buffer.append(text)
        process(final = false)
    }

    fun finish() {
        process(final = true)
        if (buffer.isNotEmpty()) {
            emit(buffer.toString())
            buffer.clear()
        }
    }

    private fun process(final: Boolean) {
        while (true) {
            if (inside) {
                val end = buffer.indexOf(CLOSE)
                if (end >= 0) {
                    buffer.delete(0, end + CLOSE.length)
                    inside = false
                    stripBreaks()
                    continue
                }
                if (final) {
                    buffer.clear()
                    return
                }
                val keep = partialSuffix(CLOSE)
                if (buffer.length > keep) {
                    buffer.delete(0, buffer.length - keep)
                }
                return
            }

            val start = buffer.indexOf(OPEN)
            if (start >= 0) {
                if (start > 0) emit(buffer.substring(0, start))
                buffer.delete(0, start + OPEN.length)
                inside = true
                continue
            }

            if (final) return

            val keep = partialSuffix(OPEN)
            val cut = buffer.length - keep
            if (cut > 0) {
                emit(buffer.substring(0, cut))
                buffer.delete(0, cut)
            }
            return
        }
    }

    private fun stripBreaks() {
        while (true) {
            when {
                buffer.startsWith("\r\n") -> buffer.delete(0, 2)
                buffer.startsWith("\n") -> buffer.deleteCharAt(0)
                else -> return
            }
        }
    }

    private fun partialSuffix(tag: String): Int {
        val max = minOf(tag.length - 1, buffer.length)
        for (len in max downTo 1) {
            if (buffer.regionMatches(buffer.length - len, tag, 0, len)) return len
        }
        return 0
    }

    private companion object {
        const val OPEN = "<think>"
        const val CLOSE = "</think>"
    }
}
