package ru.myfit.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.myfit.nutrition.BmiClass

/**
 * Чистые подписи хвоста «Веса» M5-4: нейтральный словарь классов ИМТ
 * (ТЗ §5.5 — без «жир/лишний»), русское десятичное, «добор по N г в день»
 * с округлением вверх до 5 г (ВК-3).
 */
class BodyAssessLogicTest {

    @Test
    fun `bmi class labels are neutral ru vocabulary`() {
        assertEquals("ниже нормы", BodyAssessLogic.bmiClassLabelRu(BmiClass.UNDER))
        assertEquals("норма", BodyAssessLogic.bmiClassLabelRu(BmiClass.NORMAL))
        assertEquals("выше нормы", BodyAssessLogic.bmiClassLabelRu(BmiClass.OVER))
        assertEquals("значительно выше нормы", BodyAssessLogic.bmiClassLabelRu(BmiClass.OBESE))
        // Ни в одной подписи нет запретных слов (нейтральный словарь §5.5/§5.6.4).
        val all = BmiClass.entries.joinToString(" ") { BodyAssessLogic.bmiClassLabelRu(it) }
        for (banned in listOf("жир", "толст", "лишн")) {
            assertTrue("запретное слово «$banned»", !all.contains(banned))
        }
    }

    @Test
    fun `fmt1 ru decimal with comma`() {
        assertEquals("24,3", BodyAssessLogic.fmt1(24.25))
        assertEquals("12,0", BodyAssessLogic.fmt1(12.0))
        assertEquals("-1,5", BodyAssessLogic.fmt1(-1.5))
    }

    @Test
    fun `per day protein rounds up to five gram steps`() {
        // 90 г / 7 = 12,86 → вверх до 15 г.
        assertEquals("15 г", ProteinCardLogic.perDayGramsRu(90.0))
        // Ровно 70 / 7 = 10 — остаётся 10 (ceil по шагу 5 не завышает кратное).
        assertEquals("10 г", ProteinCardLogic.perDayGramsRu(70.0))
        // 101 / 7 = 14,4 → 15.
        assertEquals("15 г", ProteinCardLogic.perDayGramsRu(101.0))
    }
}
