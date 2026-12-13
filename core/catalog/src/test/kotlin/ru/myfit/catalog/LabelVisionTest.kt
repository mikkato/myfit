package ru.myfit.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Хост-тесты парсера и гейтов C-2/C-3/C-4 (§5.4): битые JSON, markdown-обёртки,
 * отрицательные/внегейтовые значения, расходимость макросов, per:serving,
 * полный отказ и «всё пусто».
 */
class LabelVisionTest {

    private val fullJson =
        """{"name":"Творог 5%","brand":"Домик","serving_size_g":200,"per":"100g",""" +
        """"energy_kcal":121,"protein_g":17.2,"fat_g":5,"carbs_g":1.8,"sugars_g":1.8,""" +
        """"saturated_fat_g":3.3,"confidence":0.9,"warnings":[]}"""

    @Test
    fun `full valid json is ok with all fields`() {
        val outcome = LabelVision.analyze(fullJson)
        assertTrue(outcome is LabelVision.LabelVisionOutcome.Ok)
        val n = (outcome as LabelVision.LabelVisionOutcome.Ok).nutrition
        assertEquals("Творог 5%", n.name)
        assertEquals("Домик", n.brand)
        assertEquals(200.0, n.servingSizeG!!, 0.001)
        assertEquals(121.0, n.kcalPer100g!!, 0.001)
        assertEquals(17.2, n.proteinG!!, 0.001)
        assertEquals(5.0, n.fatG!!, 0.001)
        assertEquals(1.8, n.carbsG!!, 0.001)
        assertEquals(0.9, n.confidence!!, 0.001)
        assertTrue(n.suspectFields.isEmpty())
        assertEquals(fullJson, n.rawJson)
    }

    @Test
    fun `markdown fence around json is salvaged`() {
        val outcome = LabelVision.analyze("```json\n$fullJson\n```")
        assertTrue(outcome is LabelVision.LabelVisionOutcome.Ok)
    }

    @Test
    fun `json inside prose is salvaged`() {
        val outcome = LabelVision.analyze("Вот что я нашёл на этикетке: $fullJson Надеюсь, помогло")
        assertTrue(outcome is LabelVision.LabelVisionOutcome.Ok)
        val n = (outcome as LabelVision.LabelVisionOutcome.Ok).nutrition
        assertEquals(121.0, n.kcalPer100g!!, 0.001)
    }

    @Test
    fun `garbage answer without json is retryable reject`() {
        val outcome = LabelVision.analyze("совершенно не json и не отказ")
        assertTrue(outcome is LabelVision.LabelVisionOutcome.Reject)
        val reject = outcome as LabelVision.LabelVisionOutcome.Reject
        assertEquals(LabelVision.NO_JSON_RU, reject.reasonRu)
        assertTrue("полный провал парсинга повторяем один раз", reject.retryable)
    }

    @Test
    fun `truncated json is retryable reject`() {
        val outcome = LabelVision.analyze("""{"name":"Творог","energy_kcal":12""")
        assertTrue(outcome is LabelVision.LabelVisionOutcome.Reject)
        assertTrue((outcome as LabelVision.LabelVisionOutcome.Reject).retryable)
    }

    @Test
    fun `empty answer is retryable reject`() {
        val outcome = LabelVision.analyze("   ")
        assertTrue(outcome is LabelVision.LabelVisionOutcome.Reject)
        assertTrue((outcome as LabelVision.LabelVisionOutcome.Reject).retryable)
    }

    @Test
    fun `russian refusal text is non retryable reject`() {
        val outcome = LabelVision.analyze(
            "К сожалению, я не могу прочитать текст на этой фотографии — она размыта",
        )
        assertTrue(outcome is LabelVision.LabelVisionOutcome.Reject)
        val reject = outcome as LabelVision.LabelVisionOutcome.Reject
        assertEquals(LabelVision.REFUSAL_RU, reject.reasonRu)
        assertTrue("отказ модели не повторяем", !reject.retryable)
    }

    @Test
    fun `json with only nulls rejects as nothing recognized`() {
        val outcome = LabelVision.analyze(
            """{"name":null,"brand":null,"energy_kcal":null,"protein_g":null,""" +
            """"fat_g":null,"carbs_g":null,"confidence":null,"warnings":[]}""",
        )
        assertTrue(outcome is LabelVision.LabelVisionOutcome.Reject)
        assertEquals(LabelVision.NOTHING_RU, (outcome as LabelVision.LabelVisionOutcome.Reject).reasonRu)
    }

    @Test
    fun `kcal above gate is nulled with suspect mark`() {
        val outcome = LabelVision.analyze(
            """{"name":"Чипсы","energy_kcal":1200,"protein_g":5,"fat_g":30,"carbs_g":55}""",
        )
        assertTrue("ккал вне [10,950] — Poor с подсветкой", outcome is LabelVision.LabelVisionOutcome.Poor)
        val poor = outcome as LabelVision.LabelVisionOutcome.Poor
        assertNull(poor.nutrition.kcalPer100g)
        assertTrue(LabelVision.LabelField.KCAL_100G in poor.nutrition.suspectFields)
        assertTrue(poor.gateWarningsRu.any { it.contains("Калорийность на 100 г выглядит странно") })
        // Валидные поля не тронуты (field-level salvage, C-2).
        assertEquals(5.0, poor.nutrition.proteinG!!, 0.001)
        assertEquals("Чипсы", poor.nutrition.name)
    }

    @Test
    fun `negative macros are nulled`() {
        val outcome = LabelVision.analyze(
            """{"name":"Йогурт","energy_kcal":60,"protein_g":-3,"fat_g":2,"carbs_g":7}""",
        )
        assertTrue(outcome is LabelVision.LabelVisionOutcome.Poor)
        val poor = outcome as LabelVision.LabelVisionOutcome.Poor
        assertNull(poor.nutrition.proteinG)
        assertTrue(LabelVision.LabelField.PROTEIN_G in poor.nutrition.suspectFields)
        assertEquals(2.0, poor.nutrition.fatG!!, 0.001)
    }

    @Test
    fun `macro sum above 105 flags all three macros`() {
        val outcome = LabelVision.analyze(
            """{"name":"Смесь","energy_kcal":350,"protein_g":40,"fat_g":40,"carbs_g":40}""",
        )
        assertTrue(outcome is LabelVision.LabelVisionOutcome.Poor)
        val poor = outcome as LabelVision.LabelVisionOutcome.Poor
        assertTrue(poor.gateWarningsRu.any { it.contains("Сумма белков, жиров и углеводов 120 г") })
        setOf(
            LabelVision.LabelField.PROTEIN_G,
            LabelVision.LabelField.FAT_G,
            LabelVision.LabelField.CARBS_G,
        ).forEach { assertTrue(it in poor.nutrition.suspectFields) }
    }

    @Test
    fun `macro calorie divergence above 20 percent warns but keeps values`() {
        // 4*20+9*10+4*60 = 430 против 121 — расхождение огромное.
        val outcome = LabelVision.analyze(
            """{"name":"Мусор","energy_kcal":121,"protein_g":20,"fat_g":10,"carbs_g":60}""",
        )
        assertTrue(outcome is LabelVision.LabelVisionOutcome.Poor)
        val poor = outcome as LabelVision.LabelVisionOutcome.Poor
        val warning = poor.gateWarningsRu.first { it.startsWith("Возможна ошибка распознавания") }
        assertTrue(warning.contains("±20 %"))
        // C-3 предупреждает, но не блокирует: значения остаются в форме.
        assertEquals(121.0, poor.nutrition.kcalPer100g!!, 0.001)
        assertEquals(60.0, poor.nutrition.carbsG!!, 0.001)
    }

    @Test
    fun `macro calorie consistency inside 20 percent is ok`() {
        // 4*17.2+9*5+4*1.8 = 127.0 от 121 — 5 % расхождения.
        val outcome = LabelVision.analyze(fullJson)
        assertTrue(outcome is LabelVision.LabelVisionOutcome.Ok)
    }

    @Test
    fun `per serving with known portion rescales to 100g`() {
        val outcome = LabelVision.analyze(
            """{"name":"Печенье","per":"serving","serving_size_g":50,""" +
            """"energy_kcal":230,"protein_g":3,"fat_g":10,"carbs_g":32}""",
        )
        assertTrue(
            "после пересчёта согласованно: 460 ккал/100г; факт=$outcome",
            outcome is LabelVision.LabelVisionOutcome.Ok,
        )
        val n = (outcome as LabelVision.LabelVisionOutcome.Ok).nutrition
        assertEquals(460.0, n.kcalPer100g!!, 0.01)
        assertEquals(6.0, n.proteinG!!, 0.01)
        assertEquals(20.0, n.fatG!!, 0.01)
        assertEquals(64.0, n.carbsG!!, 0.01)
        assertNull("serving съеден пересчётом", n.servingSizeG)
    }

    @Test
    fun `per serving without portion keeps raw values`() {
        val outcome = LabelVision.analyze(
            """{"name":"Соус","per":"serving","energy_kcal":40,"protein_g":1,"fat_g":3,"carbs_g":2}""",
        )
        // 4*1+9*3+4*2 = 39 против 40 — в допуске, порции нет — значения как есть.
        assertTrue(outcome is LabelVision.LabelVisionOutcome.Ok)
        val n = (outcome as LabelVision.LabelVisionOutcome.Ok).nutrition
        assertEquals(40.0, n.kcalPer100g!!, 0.001)
        assertEquals(2.0, n.carbsG!!, 0.001)
    }

    @Test
    fun `number as string with unit is parsed loosely`() {
        val outcome = LabelVision.analyze(
            """{"name":"Сок","energy_kcal":"45 ккал","protein_g":"0,3","fat_g":0,"carbs_g":"9"}""",
        )
        // 4*0.3+0+4*9 = 37.2 против 45: 7.8 <= 9 (20 %) — в допуске.
        assertTrue(outcome is LabelVision.LabelVisionOutcome.Ok)
        val n = (outcome as LabelVision.LabelVisionOutcome.Ok).nutrition
        assertEquals(45.0, n.kcalPer100g!!, 0.001)
        assertEquals(0.3, n.proteinG!!, 0.001)
        assertEquals(9.0, n.carbsG!!, 0.001)
    }

    @Test
    fun `confidence outside zero one is ignored with warning`() {
        val outcome = LabelVision.analyze(
            """{"name":"Каша","energy_kcal":80,"protein_g":3,"fat_g":1,"carbs_g":15,"confidence":7}""",
        )
        assertTrue(outcome is LabelVision.LabelVisionOutcome.Poor)
        val poor = outcome as LabelVision.LabelVisionOutcome.Poor
        assertNull(poor.nutrition.confidence)
        assertTrue(poor.gateWarningsRu.any { it.contains("Уверенность модели вне диапазона") })
    }

    @Test
    fun `model warnings are kept as is`() {
        val outcome = LabelVision.analyze(
            """{"name":"Хлеб","energy_kcal":250,"protein_g":8,"fat_g":3,"carbs_g":48,""" +
            """"warnings":["нечитаемо: сахара"]}""",
        )
        assertTrue(outcome is LabelVision.LabelVisionOutcome.Ok)
        val n = (outcome as LabelVision.LabelVisionOutcome.Ok).nutrition
        assertEquals(listOf("нечитаемо: сахара"), n.modelWarnings)
    }

    @Test
    fun `alt key spellings are accepted`() {
        val outcome = LabelVision.analyze(
            """{"name":"Кефир","kcal":40,"protein":3,"fat":1,"carbs":5}""",
        )
        // 4*3+9*1+4*5 = 41 против 40 — согласовано.
        assertTrue(outcome is LabelVision.LabelVisionOutcome.Ok)
        val n = (outcome as LabelVision.LabelVisionOutcome.Ok).nutrition
        assertEquals(40.0, n.kcalPer100g!!, 0.001)
        assertEquals(3.0, n.proteinG!!, 0.001)
    }

    @Test
    fun `gate boundary values are inclusive`() {
        // Нижняя граница 10 ккал: макросы null — C-3 молчит (нечего сверять).
        val low = LabelVision.analyze(
            """{"name":"Вода вкусная","energy_kcal":10,"protein_g":null,"fat_g":null,"carbs_g":null}""",
        )
        assertTrue(low is LabelVision.LabelVisionOutcome.Ok)
        assertEquals(10.0, (low as LabelVision.LabelVisionOutcome.Ok).nutrition.kcalPer100g!!, 0.001)
        val high = LabelVision.analyze(
            """{"name":"Масло","energy_kcal":899,"protein_g":0,"fat_g":99.9,"carbs_g":0}""",
        )
        assertTrue(high is LabelVision.LabelVisionOutcome.Ok)
    }

    @Test
    fun `temperature is frozen zero and prompt version pinned`() {
        assertEquals(0.0, LabelVision.TEMPERATURE, 0.0)
        assertEquals("lv-1", LabelVision.PROMPT_VER)
    }

    @Test
    fun `system prompt carries schema null example and russian text`() {
        assertTrue(LabelVision.SYSTEM_PROMPT_RU.contains("\"serving_size_g\":null"))
        assertTrue(LabelVision.SYSTEM_PROMPT_RU.contains("только значения"))
        assertTrue(LabelVision.userPrompt().contains("Распознай"))
        assertTrue(
            LabelVision.userPrompt(LabelVision.REFINE_REMINDER_RU)
                .contains(LabelVision.REFINE_REMINDER_RU),
        )
    }

    @Test
    fun `consistency helper matches gate text`() {
        assertNull(LabelVision.consistencyWarningRu(121.0, 17.2, 5.0, 1.8))
        val warning = LabelVision.consistencyWarningRu(121.0, 20.0, 10.0, 60.0)
        assertTrue(warning != null && warning.startsWith("Возможна ошибка распознавания"))
        assertNull("неполные данные — не выдумываем", LabelVision.consistencyWarningRu(121.0, null, 5.0, 1.8))
    }
}
