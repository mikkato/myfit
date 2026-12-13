package ru.myfit.inference

import org.junit.Assert.assertEquals
import org.junit.Test

/** ThinkFilter: потоковая вырезка `<think>…</think>` (тест написан по образцу поведения донора). */
class ThinkFilterTest {

    private fun run(feeds: List<String>): String {
        val out = StringBuilder()
        val filter = ThinkFilter { out.append(it) }
        feeds.forEach { filter.feed(it) }
        filter.finish()
        return out.toString()
    }

    @Test
    fun `обычный текст проходит без изменений`() {
        assertEquals("привет мир", run(listOf("привет ", "мир")))
    }

    @Test
    fun `блок рассуждений вырезается целиком`() {
        assertEquals("ответ", run(listOf("<think>размышление</think>", "ответ")))
    }

    @Test
    fun `разрезанный тег не просачивается`() {
        // текст до открытого тега обязан пройти; скрыт только содержимое think
        assertEquals("первая ответ", run(listOf("пе", "рвая <thi", "nk>думаю</thin", "k>ответ")))
    }

    @Test
    fun `незакрытый think съедает остаток`() {
        assertEquals("видно ", run(listOf("видно ", "<think> и вот reasoning")))
    }
}
