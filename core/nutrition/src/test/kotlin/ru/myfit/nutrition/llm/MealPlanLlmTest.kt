package ru.myfit.nutrition.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.myfit.model.Norms
import ru.myfit.nutrition.KcalFloor

/**
 * Хост-тест «план приёма пищи через BYO-LLM» (ТЗ §7.3 myfit_meal_plan,
 * промпт-паттерн §5.4): фикстуры «хороший ответ / грязный markdown /
 * галлюцинированные id / перебор ккал» + гейты промпта (пол РПП, телефон
 * доверия, temp=0, PROMPT_VER) и блокировка по полу в flow.
 */
class MealPlanLlmTest {

    // ── фикстуры ──────────────────────────────────────────────────────────────

    private val records = listOf(
        MealPlanRecord(id = 1, name = "Творог 5%", kcal100g = 121.0, protein100g = 17.2, fat100g = 5.0, carb100g = 1.8),
        MealPlanRecord(id = 2, name = "Овсянка на воде", kcal100g = 88.0, protein100g = 3.0, fat100g = 1.7, carb100g = 15.0),
        MealPlanRecord(id = 3, name = "Банан", kcal100g = 96.0, protein100g = 1.5, fat100g = 0.5, carb100g = 21.0),
        MealPlanRecord(id = 4, name = "Куриная грудка отварная", kcal100g = 137.0, protein100g = 29.8, fat100g = 1.8, carb100g = 0.5),
        MealPlanRecord(id = 5, name = "Гречка отварная", kcal100g = 110.0, protein100g = 4.2, fat100g = 1.1, carb100g = 21.3),
    )

    /** Остаток дня, заведомо выше Ж-пола (гейт flow проверяется отдельно). */
    private val remaining = 900.0
    private val floorFemale = KcalFloor.FEMALE_KCAL

    private val goodAnswer =
        """
        {"items":[
          {"title":"Творог с бананом","product_ids":[1,3],"grams":{"1":180,"3":120},"kcal_est":108},
          {"title":"Овсянка с бананом","product_ids":[2,3],"grams":{"2":250,"3":100},"kcal_est":90}
        ]}
        """.trimIndent()

    // ── парсер: хороший ответ ─────────────────────────────────────────────────

    @Test
    fun `хороший ответ — успех, итоги пересчитаны из записей`() {
        val outcome = MealPlanParser.parse(goodAnswer, records, remaining)
        assertTrue(outcome is MealPlanParser.Success)
        val success = outcome as MealPlanParser.Success
        assertEquals(2, success.items.size)
        assertEquals(emptyList<String>(), success.warnings)
        val first = success.items.first()
        assertEquals("Творог с бананом", first.title)
        // 121*1.8 + 96*1.2 = 217.8 + 115.2 = 333 ккал — из данных, не из kcal_est.
        assertEquals(333.0, first.totalKcal, 0.01)
        assertEquals(300.0, first.totalGrams, 1e-9)
        assertEquals(2, first.products.size)
        assertEquals("Творог 5%", first.products.first().name)
        // БЖУ тоже из записей: 17.2*1.8 + 1.5*1.2 = 30.96 + 1.8 = 32.76 г.
        assertEquals(32.76, first.totalProteinG, 0.01)
    }

    @Test
    fun `грязный markdown — salvage вырезает JSON из фенс-блока и текста`() {
        val dirty = """
            Конечно! Вот план на остаток дня:
            ```json
            {"items":[{"title":"Гречка с грудкой","product_ids":[4,5],"grams":{"4":150,"5":200},"kcal_est":125}]}
            ```
            Приятного аппетита!
        """.trimIndent()
        val outcome = MealPlanParser.parse(dirty, records, remaining)
        assertTrue(outcome is MealPlanParser.Success)
        val success = outcome as MealPlanParser.Success
        assertEquals(1, success.items.size)
        assertEquals("Гречка с грудкой", success.items.first().title)
        // 137*1.5 + 110*2.0 = 205.5 + 220 = 425.5 ккал.
        assertEquals(425.5, success.items.first().totalKcal, 0.01)
    }

    // ── парсер: галлюцинации и переборы ──────────────────────────────────────

    @Test
    fun `галлюцинированные id — item отбрасывается с русским warning`() {
        val hallucinated =
            """{"items":[
              {"title":"Фуга с мармеладом","product_ids":[1,99],"grams":{"1":100,"99":50},"kcal_est":120},
              {"title":"Творог","product_ids":[1],"grams":{"1":150},"kcal_est":121}
            ]}"""
        val outcome = MealPlanParser.parse(hallucinated, records, remaining)
        assertTrue(outcome is MealPlanParser.Success)
        val success = outcome as MealPlanParser.Success
        assertEquals(1, success.items.size)
        assertEquals("Творог", success.items.first().title)
        assertEquals(1, success.warnings.size)
        val warning = success.warnings.single()
        assertTrue("warning по-русски: $warning", warning.contains("отсутствуют в списке разрешённых"))
        assertTrue("id в warning: $warning", warning.contains("99"))
    }

    @Test
    fun `перебор остатка ккал — item отбрасывается, итог ниже — остаётся`() {
        val overBudget =
            """{"items":[
              {"title":"Гигантский ужин","product_ids":[4,5],"grams":{"4":600,"5":800},"kcal_est":123},
              {"title":"Лёгкий творог","product_ids":[1],"grams":{"1":100},"kcal_est":121}
            ]}"""
        val outcome = MealPlanParser.parse(overBudget, records, remaining)
        val success = outcome as MealPlanParser.Success
        assertEquals(1, success.items.size)
        assertEquals("Лёгкий творог", success.items.first().title)
        assertTrue(success.warnings.single().contains("больше остатка дня"))
    }

    @Test
    fun `kcal_est вне 10-950 на 100 г — item отбрасывается`() {
        val badKcal =
            """{"items":[
              {"title":"Чудо-вода","product_ids":[3],"grams":{"3":300},"kcal_est":5},
              {"title":"Масло на ложке","product_ids":[3],"grams":{"3":50},"kcal_est":990},
              {"title":"Банан","product_ids":[3],"grams":{"3":120},"kcal_est":96}
            ]}"""
        val outcome = MealPlanParser.parse(badKcal, records, remaining)
        val success = outcome as MealPlanParser.Success
        assertEquals(1, success.items.size)
        assertEquals(2, success.warnings.size)
        assertTrue(success.warnings.all { it.contains("вне диапазона 10–950") })
    }

    @Test
    fun `неразумная суммарная граммовка — item отбрасывается`() {
        val giant =
            """{"items":[{"title":"Вёдерный обед","product_ids":[2],"grams":{"2":5000},"kcal_est":88}]}"""
        val outcome = MealPlanParser.parse(giant, records, remaining)
        assertTrue(outcome is MealPlanParser.Reject)
        assertTrue((outcome as MealPlanParser.Reject).reasonRu.contains("граммовка"))
    }

    @Test
    fun `не-JSON и пустые items — Reject по-русски`() {
        val noJson = MealPlanParser.parse("Я не могу составить план.", records, remaining)
        assertTrue(noJson is MealPlanParser.Reject)
        assertTrue((noJson as MealPlanParser.Reject).reasonRu.contains("JSON"))
        val emptyItems = MealPlanParser.parse("""{"items":[]}""", records, remaining)
        assertTrue(emptyItems is MealPlanParser.Reject)
    }

    @Test
    fun `пол 3 items — лишние отсекаются с warning`() {
        val four =
            """{"items":[
              {"title":"А","product_ids":[1],"grams":{"1":100},"kcal_est":121},
              {"title":"Б","product_ids":[2],"grams":{"2":150},"kcal_est":88},
              {"title":"В","product_ids":[3],"grams":{"3":120},"kcal_est":96},
              {"title":"Г","product_ids":[5],"grams":{"5":150},"kcal_est":110}
            ]}"""
        val success = MealPlanParser.parse(four, records, remaining) as MealPlanParser.Success
        assertEquals(3, success.items.size)
        assertTrue(success.warnings.any { it.contains("первые 3") })
    }

    // ── промпт-билдер ─────────────────────────────────────────────────────────

    private val norms = Norms(
        bmr = 1500.0, kfa = 1.55, targetKcal = 2100.0,
        proteinG = 157.5, fatG = 70.0, carbG = 210.0,
    )

    @Test
    fun `промпт содержит промпт-версию, телефон доверия, пол и остаток`() {
        assertEquals("mp-1", MealPromptBuilder.PROMPT_VER)
        val system = MealPromptBuilder.systemPrompt(records, 2100, 157, 70, 210, floorFemale, remaining)
        assertTrue(system.contains(MealPromptBuilder.HELPLINE_RU))
        assertTrue("пол в промпте", system.contains("1200 ккал"))
        assertTrue("остаток в промпте", system.contains("900 ккал"))
        assertTrue("цель ккал", system.contains("2100 ккал"))
        assertTrue("БЖУ-нормы", system.contains("белки 157 г") && system.contains("жиры 70 г") && system.contains("углеводы 210 г"))
        // Антигаллюцинация: все id разрешённых продуктов перечислены, есть запрет.
        records.forEach { assertTrue(system.contains("${it.id}|${it.name}")) }
        assertTrue(system.contains("ТОЛЬКО на продукты из этого списка"))
        // Формат-требование JSON-схемы.
        assertTrue(system.contains("product_ids"))
        assertTrue(system.contains("kcal_est"))
    }

    @Test
    fun `json_mode-поля — temp=0 и json_schema, служебные ключи`() {
        val fields = MealPromptBuilder.jsonModeFields(
            records, MealPromptBuilder.JsonNorms(2100, 157, 70, 210), floorFemale, remaining,
        )
        assertEquals(0.0, fields["temperature"])
        @Suppress("UNCHECKED_CAST")
        val format = fields["response_format"] as Map<String, Any?>
        assertEquals("json_schema", format["type"])
        assertEquals(listOf(1, 2, 3, 4, 5), fields["_allowed_ids"])
        assertEquals("mp-1", fields["_prompt_ver"])
    }

    @Test
    fun `нормы null — в промпте нет целей, телефон и пол остаются`() {
        val system = MealPromptBuilder.systemPrompt(records, null, null, null, null, floorFemale, remaining)
        assertFalse(system.contains("Суточная цель"))
        assertFalse(system.contains("макронутриентов"))
        assertTrue(system.contains(MealPromptBuilder.HELPLINE_RU))
        assertTrue(system.contains("1200 ккал"))
    }

    // ── flow ──────────────────────────────────────────────────────────────────

    @Test
    fun `flow buildRequest — пара промптов и json-поля, РПП-пол блокирует запрос`() {
        val request = MealPlanFlow.buildRequest(records, "женщина, рост 168 см", norms, floorFemale, remaining)
        assertFalse(MealPlanFlow.isFloorBlocked(request))
        assertTrue(request.system.contains("MyFit"))
        assertTrue(request.user.contains("женщина, рост 168 см"))
        assertTrue(request.user.contains("900 ккал"))
        assertEquals("mp-1", request.promptVer)
        assertEquals(0.0, request.jsonModeFields["temperature"])

        // Дневная цель ниже Ж-пола — сеть не зовём, текст заморожен (C-11).
        // Остаток ниже пола сам по себе не блокирует (вечер — норма).
        val lowNorms = norms.copy(targetKcal = 1100.0)
        val blocked = MealPlanFlow.buildRequest(records, "женщина", lowNorms, floorFemale, 900.0)
        assertTrue(MealPlanFlow.isFloorBlocked(blocked))
        assertEquals(KcalFloor.BELOW_FLOOR_MESSAGE_RU, blocked.user)
        assertEquals(emptyMap<String, Any?>(), blocked.jsonModeFields)

        val ingestBlocked = MealPlanFlow.ingest(
            goodAnswer, records, kcalRemaining = 900.0,
            kcalFloor = floorFemale, targetKcal = 1100.0,
        )
        assertTrue(ingestBlocked is MealPlanParser.Reject)
        assertEquals(KcalFloor.BELOW_FLOOR_MESSAGE_RU, (ingestBlocked as MealPlanParser.Reject).reasonRu)
    }

    @Test
    fun `flow ingest — сквозной путь good и грязный ответ`() {
        val good = MealPlanFlow.ingest(goodAnswer, records, remaining)
        assertTrue(good is MealPlanParser.Success)
        val dirty = MealPlanFlow.ingest("Вот:\n```json\n$goodAnswer\n```", records, remaining)
        assertTrue(dirty is MealPlanParser.Success)
        assertEquals(2, (dirty as MealPlanParser.Success).items.size)
    }

    @Test
    fun `recordsFrom — нумерация id от единицы из Nutriments`() {
        val mapped = MealPlanFlow.recordsFrom(
            listOf(
                "Творог 5%" to ru.myfit.model.Nutriments(kcal100g = 121.0, protein100g = 17.2),
                "Банан" to ru.myfit.model.Nutriments(kcal100g = 96.0),
            ),
        )
        assertEquals(listOf(1, 2), mapped.map { it.id })
        assertEquals(121.0, mapped.first().kcal100g, 1e-9)
        assertEquals(17.2, mapped.first().protein100g, 1e-9)
    }
}
