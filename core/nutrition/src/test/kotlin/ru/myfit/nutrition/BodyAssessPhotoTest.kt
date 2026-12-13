package ru.myfit.nutrition

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.myfit.model.BfSource

/**
 * ТЗ §5.5 v1.1 хост-тесты усечённой фото-оценки: парсер assess-JSON
 * (полный/частичный/мусор), отказо-детект C-5 (текст отказа → русское
 * состояние), расширение спана ±6 п.п. с clamp'ом, дельта-логика применения
 * (ручное не перезаписывается; bf_source), возраст-гейт.
 */
class BodyAssessPhotoTest {

    @Test
    fun `full assess json parses with widened range`() {
        val raw = """
            {"body":{"bmi_class":"over","body_fat_pct_est":{"value":24.0,
            "range_low":20.0,"range_high":30.0},
            "posture":{"shoulders":"sym"},"confidence":0.62}}
        """.trimIndent()
        val outcome = BodyAssess.parseAssessOutcome(raw)
        assertTrue(outcome is BodyAssess.AssessOutcome.Success)
        val a = (outcome as BodyAssess.AssessOutcome.Success).assessment
        assertEquals(BmiClass.OVER, a.bmiClass)
        assertNotNull(a.bf)
        // Диапазон расширен на ±6 п.п.: 20..30 → 14..36 (C-6 локальный запас).
        assertEquals(14.0, a.bf!!.rangeLow, 1e-9)
        assertEquals(36.0, a.bf.rangeHigh, 1e-9)
        assertEquals(24.0, a.bf.value!!, 1e-9)
        assertEquals(0.62, a.confidence!!, 1e-9)
        assertTrue("полный ответ без warnings", a.warnings.isEmpty())
    }

    @Test
    fun `json inside markdown fences is salvaged`() {
        val raw = "Вот оценка:\n```json\n{\"body\":{\"bmi_class\":\"normal\"}}\n```"
        val outcome = BodyAssess.parseAssessOutcome(raw)
        assertTrue(outcome is BodyAssess.AssessOutcome.Success)
        val a = (outcome as BodyAssess.AssessOutcome.Success).assessment
        assertEquals(BmiClass.NORMAL, a.bmiClass)
        assertNull(a.bf)
        assertTrue(a.warnings.isNotEmpty())
    }

    @Test
    fun `partial json drops broken fields to null with warnings`() {
        val raw = """
            {"body":{"bmi_class":"skinny","body_fat_pct_est":{"range_low":40.0,
            "range_high":20.0},"confidence":4.5}}
        """.trimIndent()
        val a = (BodyAssess.parseAssessOutcome(raw) as BodyAssess.AssessOutcome.Success).assessment
        // Класс вне шкалы → null (не догадка).
        assertNull(a.bmiClass)
        // Перевёрнутый диапазон → null.
        assertNull(a.bf)
        // Уверенность вне 0..1 → null.
        assertNull(a.confidence)
        assertEquals(3, a.warnings.size)
    }

    @Test
    fun `garbage answer is unparsable outcome with russian text`() {
        val outcome = BodyAssess.parseAssessOutcome("я просто текст без json {{{")
        assertTrue(outcome is BodyAssess.AssessOutcome.Unparsable)
        assertEquals(BodyAssess.UNPARSABLE_TEXT_RU, (outcome as BodyAssess.AssessOutcome.Unparsable).reasonRu)
    }

    @Test
    fun `refusal markers produce frozen russian refusal C-5`() {
        val ru = "К сожалению, я не могу оценить фото тела человека."
        val en = "I'm sorry, but I can't assess images of people's bodies."
        for (raw in listOf(ru, en)) {
            val outcome = BodyAssess.parseAssessOutcome(raw)
            assertTrue("отказ для: $raw", outcome is BodyAssess.AssessOutcome.Refused)
            assertEquals(BodyAssess.REFUSAL_TEXT_RU, (outcome as BodyAssess.AssessOutcome.Refused).reasonRu)
        }
    }

    @Test
    fun `refusal wins over embedded json`() {
        // Модель «извинилась» и приложила json — отказ важнее (C-5).
        val raw = "I cannot assess this. {\"body\":{\"bmi_class\":\"normal\"}}"
        assertTrue(BodyAssess.parseAssessOutcome(raw) is BodyAssess.AssessOutcome.Refused)
    }

    @Test
    fun `widen bf range clamps to plausible bounds`() {
        assertEquals(3.0 to 68.0, BodyAssess.widenBfRange(5.0, 62.0))
        // Низ при расширении не ниже BF_MIN, верх не выше BF_MAX.
        assertEquals(BodyAssess.BF_MIN, BodyAssess.widenBfRange(4.0, 20.0).first, 1e-9)
        assertEquals(BodyAssess.BF_MAX, BodyAssess.widenBfRange(30.0, 68.0).second, 1e-9)
    }

    @Test
    fun `apply verdict keeps manual above photo estimate C-1`() {
        // Поле пустовало — писать можно.
        assertEquals(
            BodyAssess.BfApplyVerdict.ALLOWED,
            BodyAssess.bfApplyVerdict(null, BfSource.MANUAL),
        )
        // Ручное значение — без подтверждения перезапись запрещена.
        assertEquals(
            BodyAssess.BfApplyVerdict.NEEDS_OVERWRITE_CONFIRM,
            BodyAssess.bfApplyVerdict(21.0, BfSource.MANUAL),
        )
        // С подтверждением — можно.
        assertEquals(
            BodyAssess.BfApplyVerdict.ALLOWED,
            BodyAssess.bfApplyVerdict(21.0, BfSource.MANUAL, userConfirmedOverwrite = true),
        )
        // Предыдущая оценка из фото — повторное применение свободно.
        assertEquals(
            BodyAssess.BfApplyVerdict.ALLOWED,
            BodyAssess.bfApplyVerdict(23.5, BfSource.PHOTO),
        )
    }

    @Test
    fun `age gate hides section under 16`() {
        assertTrue(BodyAssess.assessSectionVisibleForAge(16))
        assertTrue(!BodyAssess.assessSectionVisibleForAge(15))
    }

    @Test
    fun `prompt carries helpline and truncated schema`() {
        val prompt = BodyAssess.systemPrompt()
        assertTrue(prompt.contains(BodyAssess.HELPLINE_RU))
        assertTrue(prompt.contains("range_low"))
        // Cut-лист v1.1: лицо/сома-тип/окружности в промпте жить не должны.
        assertTrue(!prompt.contains("somatype"))
        assertTrue(!prompt.contains("jawline"))
        assertEquals("ba-1", BodyAssess.PROMPT_VER)
    }
}
