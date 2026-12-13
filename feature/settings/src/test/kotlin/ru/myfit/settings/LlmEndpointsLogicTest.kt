package ru.myfit.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Чистая логика экрана «LLM-эндпоинты» (M5-1, ТЗ §7.2): формат статуса probe,
 * выбор модели/контекста на сохранение с fallback, канон пяти этапов, гейт
 * адреса. Никакого Compose — только функции из EndpointSetupScreen.kt и
 * LlmEndpointsScreen.kt.
 */
class LlmEndpointsLogicTest {

    private fun okOutcome(
        model: String = "llama-3.1-8b",
        fallback: Boolean = false,
        toolCalling: Boolean = true,
    ) = ProbeOutcomeUi(
        ok = true,
        model = model,
        fallback = fallback,
        requestedModel = if (fallback) "старая-модель" else model,
        catalog = listOf(
            ProbeModelUi("llama-3.1-8b", contextTokens = 131_072),
            ProbeModelUi("qwen3-30b-a3b", contextTokens = 40_960, reasoning = true),
        ),
        toolCalling = toolCalling,
        jsonMode = true,
        vision = false,
        capabilitiesJson = "{\"toolCalling\":true}",
        probeJson = "{\"model\":\"$model\"}",
    )

    // ── probeStageLabel / probeStageMark ──

    @Test
    fun `stage labels are russian for all five canonical stages`() {
        assertEquals("Список моделей", probeStageLabel("models"))
        assertEquals("Генерация", probeStageLabel("generation"))
        assertEquals("Вызов инструментов", probeStageLabel("tool_calling"))
        assertEquals("JSON-режим", probeStageLabel("json_mode"))
        assertEquals("Vision", probeStageLabel("vision"))
        // Неизвестная стадия (служебная «model») — без падения, есть своя подпись.
        assertEquals("Выбор модели", probeStageLabel("model"))
    }

    @Test
    fun `stage marks are check and cross`() {
        assertEquals("✓", probeStageMark(true))
        assertEquals("✗", probeStageMark(false))
        assertEquals("…", PROBE_PENDING_MARK)
    }

    // ── probeDisplayLines ──

    @Test
    fun `running shows five canonical lines with current one in progress`() {
        val lines = probeDisplayLines(
            stages = listOf(ProbeStageUi("models", true, "моделей для чата: 2")),
            startedStages = 2,
            running = true,
        )
        assertEquals(5, lines.size)
        assertEquals(listOf("models", "generation", "tool_calling", "json_mode", "vision").map(::probeStageLabel), lines.map { it.label })
        //models уже завершена — галочка с деталью
        assertEquals("✓", lines[0].mark)
        assertEquals("моделей для чата: 2", lines[0].detail)
        // Текущий этап (второй вызов onStage → generation) — «выполняется»
        assertEquals("…", lines[1].mark)
        assertEquals("выполняется", lines[1].detail)
        // Ещё не начатые — прочерк без детали
        assertEquals(PROBE_PENDING_MARK, lines[4].mark)
        assertEquals("", lines[4].detail)
    }

    @Test
    fun `finished report renders actual stages with marks and details`() {
        val outcome = okOutcome()
        val lines = probeDisplayLines(
            stages = listOf(
                ProbeStageUi("models", true, "моделей для чата: 2"),
                ProbeStageUi("generation", true, "812 мс"),
                ProbeStageUi("tool_calling", false, "модель не вызывает инструменты"),
                ProbeStageUi("json_mode", true, "JSON-режим поддерживается"),
                ProbeStageUi("vision", false, "vision не подтверждён"),
            ),
            startedStages = 5,
            running = false,
        )
        assertEquals(5, lines.size)
        assertEquals(listOf("✓", "✓", "✗", "✓", "✗"), lines.map { it.mark })
        assertEquals("812 мс", lines[1].detail)
    }

    @Test
    fun `failed report keeps failed stage visible`() {
        val lines = probeDisplayLines(
            stages = listOf(ProbeStageUi("models", false, "эндпоинт отклонил ключ доступа")),
            startedStages = 1,
            running = false,
        )
        assertEquals(1, lines.size)
        assertEquals("✗", lines[0].mark)
        assertEquals("эндпоинт отклонил ключ доступа", lines[0].detail)
    }

    // ── contextWindowFor (ТЗ §7.2 п.4) ──

    @Test
    fun `context window comes from confirmed model`() {
        assertEquals(131_072, contextWindowFor(ProbeModelUi("m", contextTokens = 131_072)))
    }

    @Test
    fun `context window falls back to 32768 when unconfirmed`() {
        assertEquals(UI_FALLBACK_CONTEXT_WINDOW, contextWindowFor(ProbeModelUi("m")))
        assertEquals(UI_FALLBACK_CONTEXT_WINDOW, contextWindowFor(null))
        assertEquals(32_768, UI_FALLBACK_CONTEXT_WINDOW)
    }

    // ── effectiveModelForSave ──

    @Test
    fun `selected catalog model wins after probe without fallback`() {
        val (model, fallback) = effectiveModelForSave("qwen3-30b-a3b", okOutcome(), manual = "что-то")
        assertEquals("qwen3-30b-a3b", model)
        assertFalse(fallback)
    }

    @Test
    fun `probe model is saved when selection is absent from catalog`() {
        val (model, fallback) = effectiveModelForSave("нет-такой", okOutcome(), manual = "")
        assertEquals("llama-3.1-8b", model)
        assertTrue(fallback)
    }

    @Test
    fun `manual model survives without probe`() {
        val (model, fallback) = effectiveModelForSave(null, null, manual = " gpt-4o ")
        assertEquals("gpt-4o", model)
        assertFalse(fallback)
    }

    @Test
    fun `failed probe keeps manual model and no fallback`() {
        val failed = ProbeOutcomeUi(ok = false, model = "llama-3.1-8b", error = "нет сети")
        val (model, fallback) = effectiveModelForSave(null, failed, manual = "gpt-4o")
        assertEquals("gpt-4o", model)
        assertFalse(fallback)
    }

    // ── toolCallingNote / lengthExhaustedNote (ТЗ §7.2 п.5/п.6) ──

    @Test
    fun `unconfirmed tool calling produces honest note only after probe`() {
        assertEquals(
            "Вызов инструментов не подтверждён — ассистент будет работать без инструментов.",
            toolCallingNote(probed = true, toolCalling = false),
        )
        assertNull(toolCallingNote(probed = true, toolCalling = true))
        assertNull(toolCallingNote(probed = false, toolCalling = false))
    }

    @Test
    fun `length note explains reasoning budget and offers reasoning-off`() {
        val note = lengthExhaustedNote()
        assertTrue(note.contains("рассуждение"))
        assertTrue(note.contains("reasoning-off"))
    }

    // ── endpointProbeStatusLabel / endpointModelLabel ──

    private fun row(
        lastProbeAt: Long = 0L,
        toolCalling: Boolean = true,
        probeStatus: String? = null,
    ) = LlmEndpointRowUi(
        id = "1",
        baseUrl = "https://api.example.ru/v1",
        model = "llama-3.1-8b",
        contextWindow = 32_768,
        enabled = true,
        apiKeyMasked = "sk-a…",
        lastProbeAt = lastProbeAt,
        toolCalling = toolCalling,
        probeStatus = probeStatus,
    )

    @Test
    fun `never probed row says so`() {
        assertEquals("Ещё не проверен", endpointProbeStatusLabel(row()))
    }

    @Test
    fun `probed row without tools admits assistant works without tools`() {
        val label = endpointProbeStatusLabel(row(lastProbeAt = 1L, toolCalling = false))
        assertTrue(label.contains("без инструментов"))
    }

    @Test
    fun `ready probe status from app is used verbatim`() {
        assertEquals("Проверен 5 минут назад", endpointProbeStatusLabel(row(probeStatus = "Проверен 5 минут назад")))
    }

    @Test
    fun `empty model renders em dash`() {
        assertEquals("—", endpointModelLabel(""))
        assertEquals("gpt-4o", endpointModelLabel("gpt-4o"))
    }

    // ── baseUrlLooksValid (гейт кнопки, полный разбор — EndpointUrl) ──

    @Test
    fun `form gate accepts hosts and rejects garbage`() {
        assertTrue(baseUrlLooksValid("https://api.example.ru/v1"))
        assertTrue(baseUrlLooksValid("http://192.168.0.10:11434"))
        assertTrue(baseUrlLooksValid("api.example.ru"))
        assertFalse(baseUrlLooksValid(""))
        assertFalse(baseUrlLooksValid("   "))
        assertFalse(baseUrlLooksValid("not a url"))
        assertFalse(baseUrlLooksValid("ftp://example.ru"))
    }
}
