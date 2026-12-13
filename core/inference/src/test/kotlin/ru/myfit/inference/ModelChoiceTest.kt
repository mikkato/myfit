package ru.myfit.inference

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Проверка контура не должна падать из-за модели, которую сняли с эндпоинта:
 * именно это выглядело как «эндпоинт отклоняет смену модели» (порт донора).
 */
class ModelChoiceTest {

    @Test
    fun `существующая модель проверяется как есть`() {
        val choice = resolveModel("qwen3.8-flash-next", listOf("qwen3.8-flash-next", "mineru"))
        assertEquals("qwen3.8-flash-next", choice.model)
        assertFalse(choice.fallback)
    }

    @Test
    fun `снятая с эндпоинта модель заменяется доступной`() {
        val choice = resolveModel("old-model-2025", listOf("qwen3.8-flash-next", "mineru"))
        assertEquals("qwen3.8-flash-next", choice.model)
        assertTrue(choice.fallback)
        assertEquals("old-model-2025", choice.requested)
    }

    @Test
    fun `пустой запрос берёт первую доступную`() {
        val choice = resolveModel("", listOf("mineru", "qwen3.8-flash-next"))
        assertEquals("mineru", choice.model)
        assertFalse(choice.fallback)
    }

    @Test
    fun `без каталога проверяется введённая модель`() {
        val choice = resolveModel("  qwen3.8-flash-next  ", emptyList())
        assertEquals("qwen3.8-flash-next", choice.model)
        assertFalse(choice.fallback)
    }
}
