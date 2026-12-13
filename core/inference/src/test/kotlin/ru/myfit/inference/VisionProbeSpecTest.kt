package ru.myfit.inference

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Разбор эталонных ответов vision-пробы (ТЗ §7.2 п.6, v1.1 C-10): ok только
 * при строгом {"kcal":250}. Генератор картинки (Canvas) от транспорта и разбора
 * отделён — хост-тесты не требуют Android и сети.
 */
class VisionProbeSpecTest {

    @Test
    fun `строгий ответ ok`() {
        assertTrue(VisionProbeSpec.isAnswerCorrect("""{"kcal":250}"""))
        assertEquals(250, VisionProbeSpec.parseKcal("""{"kcal":250}"""))
    }

    @Test
    fun `число в строке и дробное целое принимаются`() {
        assertEquals(250, VisionProbeSpec.parseKcal("""{"kcal":"250"}"""))
        assertEquals(250, VisionProbeSpec.parseKcal("""{"kcal":250.0}"""))
    }

    @Test
    fun `лишние поля допускаются значение важно`() {
        assertTrue(VisionProbeSpec.isAnswerCorrect("""{"kcal":250,"unit":"ккал","note":"КБЖУ"}"""))
    }

    @Test
    fun `ответ в markdown_обёртке и в обрамлении текста разбирается`() {
        assertTrue(VisionProbeSpec.isAnswerCorrect("```json\n{\"kcal\":250}\n```"))
        assertTrue(VisionProbeSpec.isAnswerCorrect("На картинке: {\"kcal\": 250} — это калории."))
    }

    @Test
    fun `неверное значение не ok`() {
        assertEquals(false, VisionProbeSpec.isAnswerCorrect("""{"kcal":240}"""))
        assertNull(VisionProbeSpec.parseKcal("""{"kcal":null}"""))
    }

    @Test
    fun `мусор пустой ответ и текст без JSON не ok`() {
        assertNull(VisionProbeSpec.parseKcal(""))
        assertNull(VisionProbeSpec.parseKcal("   "))
        assertNull(VisionProbeSpec.parseKcal("КБЖУ: 250 ккал")) // без JSON — мимо
        assertNull(VisionProbeSpec.parseKcal("""{"kcal":"много"}"""))
        assertNull(VisionProbeSpec.parseKcal("""{"energy":250}"""))
        assertNull(VisionProbeSpec.parseKcal("""{"kcal":250.5}""")) // дробное не целое
    }

    @Test
    fun `первый кандидат без kcal не блокирует второй`() {
        assertEquals(
            250,
            VisionProbeSpec.parseKcal("""подсказка {"meta":1} ответ {"kcal":250}"""),
        )
    }

    @Test
    fun `спецификация заморожена ТЗ`() {
        assertEquals(400, VisionProbeSpec.WIDTH_PX)
        assertEquals(200, VisionProbeSpec.HEIGHT_PX)
        assertEquals("КБЖУ: 250 ккал", VisionProbeSpec.LABEL_TEXT)
        assertEquals(250, VisionProbeSpec.EXPECTED_KCAL)
        assertTrue(VisionProbeSpec.DATA_URI_PREFIX.startsWith("data:image/"))
    }
}
