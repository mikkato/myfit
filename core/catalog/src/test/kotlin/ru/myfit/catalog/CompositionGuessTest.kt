package ru.myfit.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Хост-тест парсера «Состав по названию» (15.12): salvage JSON, гейты ккал,
 * обнуление внедиапазонных макросов, C-3 согласованность, retryable-отказ
 * при полном провале. Тексты сверяются буквально (доктрина канонических строк).
 */
class CompositionGuessTest {

    @Test
    fun `clean json passes gates`() {
        val raw = """{"name":"Гречка варёная на воде","energy_kcal":110,""" +
            """"protein_g":4.2,"fat_g":1.1,"carbs_g":21.3,"confidence":0.8,"warnings":[]}"""
        val out = CompositionGuess.parse(raw)
        assertTrue(out is CompositionGuess.Outcome.Ok)
        val ok = out as CompositionGuess.Outcome.Ok
        assertEquals("Гречка варёная на воде", ok.name)
        assertEquals(110.0, ok.kcal100g, 0.001)
        assertEquals(4.2, ok.protein100g, 0.001)
        assertEquals(1.1, ok.fat100g, 0.001)
        assertEquals(21.3, ok.carb100g, 0.001)
        assertEquals(0.8, ok.confidence!!, 0.001)
        // Строка «это оценка» — всегда (прецедент C-3 «проверьте цифры»).
        assertTrue(ok.warningsRu.contains(CompositionGuess.CHECK_DIGITS_RU))
        assertTrue(CompositionGuess.INCONSISTENT_RU !in ok.warningsRu)
    }

    @Test
    fun `markdown fence is salvaged`() {
        val raw = "Вот ответ:\n```json\n{\"name\":\"Хлеб\",\"energy_kcal\":250," +
            "\"protein_g\":9,\"fat_g\":3,\"carbs_g\":47,\"confidence\":0.7,\"warnings\":[]}\n```"
        val ok = CompositionGuess.parse(raw) as CompositionGuess.Outcome.Ok
        assertEquals(250.0, ok.kcal100g, 0.001)
    }

    @Test
    fun `kcal outside gate rejects without retry`() {
        val raw = """{"name":"Масло","energy_kcal":8998,"protein_g":0,"fat_g":99,"carbs_g":0}"""
        val out = CompositionGuess.parse(raw) as CompositionGuess.Outcome.Reject
        assertEquals(CompositionGuess.NO_KCAL_RU, out.reasonRu)
        assertTrue(!out.retryable)
    }

    @Test
    fun `no json is retryable reject`() {
        val out = CompositionGuess.parse("Я не знаю такой продукт.") as CompositionGuess.Outcome.Reject
        assertEquals(CompositionGuess.NO_JSON_RU, out.reasonRu)
        assertTrue(out.retryable)
    }

    @Test
    fun `macro out of range is zeroed with warning`() {
        val raw = """{"name":"Странное","energy_kcal":200,"protein_g":150,""" +
            """"fat_g":5,"carbs_g":20,"confidence":0.4,"warnings":["спорный продукт"]}"""
        val ok = CompositionGuess.parse(raw) as CompositionGuess.Outcome.Ok
        assertEquals(0.0, ok.protein100g, 0.001)
        assertTrue(ok.warningsRu.any { it.startsWith("Поле «protein_g»") })
        // warnings модели доезжают до UI.
        assertTrue(ok.warningsRu.contains("спорный продукт"))
    }

    @Test
    fun `inconsistent macros warn but do not block`() {
        // 4*4 + 9*30 + 4*60 = 526 против 110 ккал — разрыв > 20 %.
        val raw = """{"name":"Йогурт","energy_kcal":60,"protein_g":4,"fat_g":0.2,""" +
            """"carbs_g":5,"confidence":0.9,"warnings":[]}"""
        val ok = CompositionGuess.parse(raw) as CompositionGuess.Outcome.Ok
        assertTrue(ok.warningsRu.contains(CompositionGuess.INCONSISTENT_RU))
    }

    @Test
    fun `client repeats once on full parse failure then returns reject`() {
        var asks = 0
        val transport = object : CompositionGuessTransport {
            override suspend fun ask(userPrompt: String): GuessSend {
                asks++
                return GuessSend.Answer(if (asks == 1) "не json" else "тоже не json")
            }
        }
        val client = CompositionGuessClient(testConfig(), transport)
        val flow = kotlinx.coroutines.runBlocking { client.guess("кефир") }
        assertEquals(2, asks) // основная + reminder-повтор
        assertTrue(flow is GuessFlow.Guessed)
        val out = (flow as GuessFlow.Guessed).outcome
        assertTrue(out is CompositionGuess.Outcome.Reject)
    }

    @Test
    fun `client network error is failure with ru text`() {
        val transport = object : CompositionGuessTransport {
            override suspend fun ask(userPrompt: String): GuessSend =
                GuessSend.Error(500, "Эндпоинт ответил ошибкой 500")
        }
        val client = CompositionGuessClient(testConfig(), transport)
        val flow = kotlinx.coroutines.runBlocking { client.guess("кефир") }
        assertTrue(flow is GuessFlow.Failure)
        assertEquals("Эндпоинт ответил ошибкой 500", (flow as GuessFlow.Failure).reasonRu)
    }

    private fun testConfig(): ru.myfit.inference.EndpointConfig =
        ru.myfit.inference.EndpointConfig(
            baseUrl = "https://example.invalid/v1",
            apiKey = "test",
            model = "test-model",
            contextWindow = 4096,
        )
}
