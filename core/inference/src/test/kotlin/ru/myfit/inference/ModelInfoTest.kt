package ru.myfit.inference

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * «Диалог выбора модели»: чистое извлечение характеристик из id/метаданных
 * и потолок регулятора из ПОДТВЕРЖДЁННОЙ выбранной модели (порт донора).
 */
class ModelInfoTest {

    @Test
    fun `moe_подобный id даёт полный размер и активные параметры`() {
        val info = parseModelInfo("qwen4-35b-a3b", mapOf("context_length" to "131072"))
        assertEquals(131072, info.contextTokens)
        assertEquals("35B (активных ≈3B)", info.paramsLabel)
        assertEquals("диалог", info.typeLabel)
        assertEquals(
            "контекст: 131072 токенов · 35B (активных ≈3B) · диалог",
            info.summaryLine(),
        )
    }

    @Test
    fun `a3b не схлопывается в 3b в полном размере`() {
        val info = parseModelInfo("qwen3-30b-a3b")
        assertEquals("30B (активных ≈3B)", info.paramsLabel)
    }

    @Test
    fun `обычный размер без moe суффикса`() {
        val info = parseModelInfo("llama-3.1-70b-instruct")
        assertEquals("70B", info.paramsLabel)
    }

    @Test
    fun `без подтверждённых данных — только тип, без выдумок`() {
        val info = parseModelInfo("custom-endpoint-model")
        assertEquals(0, info.contextTokens)
        assertEquals("", info.paramsLabel)
        assertEquals("диалог", info.typeLabel)
        assertFalse(info.hasDetails)
    }

    @Test
    fun `флаг reasoning в метаданных меняет тип`() {
        val info = parseModelInfo("qwen4-35b-a3b", mapOf("reasoning" to "true"))
        assertEquals("рассуждающая", info.typeLabel)
    }

    @Test
    fun `потолок берётся из выбранной модели а не из первой в списке`() {
        val models = listOf(
            RemoteModel("small-8b", inputTokens = 8192),
            RemoteModel("qwen4-35b-a3b", inputTokens = 131072),
        )
        // Первая — 8192; выбор второй обязан дать её собственный потолок.
        assertEquals(
            131072,
            contextLimitFor("qwen4-35b-a3b", models, fallback = 32768),
        )
        assertEquals(8192, contextLimitFor("small-8b", models, fallback = 32768))
    }

    @Test
    fun `без подтверждённого контекста у выбранной — прежний дефолтный потолок`() {
        val models = listOf(RemoteModel("qwen4-35b-a3b", inputTokens = 0))
        assertEquals(32768, contextLimitFor("qwen4-35b-a3b", models, fallback = 32768))
        assertEquals(32768, contextLimitFor("", models, fallback = 32768))
    }

    @Test
    fun `значение регулятора — min прежней установки и нового потолка`() {
        assertEquals(65536, clampContextToCap(previous = 65536, cap = 131072, defaultCap = 32768))
        assertEquals(8192, clampContextToCap(previous = 16384, cap = 8192, defaultCap = 32768))
        assertEquals(16384, clampContextToCap(previous = 16384, cap = 0, defaultCap = 32768))
    }

    @Test
    fun `мост RemoteModel к характеристикам`() {
        val info = RemoteModel(
            id = "qwen4-35b-a3b", inputTokens = 131072, reasoning = true,
        ).modelInfo()
        assertEquals(131072, info.contextTokens)
        assertEquals("35B (активных ≈3B)", info.paramsLabel)
        assertEquals("рассуждающая", info.typeLabel)
        assertTrue(info.hasDetails)
    }
}
