package ru.myfit.inference

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EndpointUrlTest {

    @Test
    fun `добавляет v1 если путь пуст`() {
        assertEquals("https://llm.mf.local/v1", EndpointUrl.normalize("https://llm.mf.local"))
        assertEquals("https://llm.mf.local/v1", EndpointUrl.normalize("https://llm.mf.local/"))
        assertEquals("https://llm.mf.local/v1", EndpointUrl.normalize("llm.mf.local"))
    }

    @Test
    fun `не дублирует v1`() {
        assertEquals("https://llm.mf.local/v1", EndpointUrl.normalize("https://llm.mf.local/v1"))
        assertEquals("https://llm.mf.local/v1", EndpointUrl.normalize("https://llm.mf.local/v1/"))
        assertEquals("https://llm.mf.local/v1", EndpointUrl.normalize("https://llm.mf.local/v1/v1/"))
    }

    @Test
    fun `срезает полный путь chat completions`() {
        assertEquals(
            "https://llm.mf.local/v1",
            EndpointUrl.normalize("https://llm.mf.local/v1/chat/completions"),
        )
        assertEquals(
            "https://llm.mf.local/v1",
            EndpointUrl.normalize("https://llm.mf.local/v1/models/"),
        )
    }

    @Test
    fun `сохраняет префикс шлюза`() {
        assertEquals(
            "https://gw.provider.ru/openai/v1",
            EndpointUrl.normalize("https://gw.provider.ru/openai/v1"),
        )
        assertEquals(
            "https://gw.provider.ru/openai/v1",
            EndpointUrl.normalize("https://gw.provider.ru/openai/v1/chat/completions"),
        )
    }

    @Test
    fun `эмулятор и порт`() {
        assertEquals("http://10.0.2.2:8111/v1", EndpointUrl.normalize("http://10.0.2.2:8111"))
        assertEquals(
            "http://10.0.2.2:8111/v1",
            EndpointUrl.normalize("HTTP://10.0.2.2:8111/v1/"),
        )
    }

    @Test
    fun `строит адреса`() {
        assertEquals(
            "https://llm.mf.local/v1/chat/completions",
            EndpointUrl.chatCompletions("https://llm.mf.local"),
        )
        assertEquals("https://llm.mf.local/v1/models", EndpointUrl.models("https://llm.mf.local/v1"))
        assertEquals("", EndpointUrl.models(""))
    }

    @Test
    fun `отклоняет неподдерживаемые схемы и пустые значения`() {
        assertEquals("", EndpointUrl.normalize(""))
        assertEquals("", EndpointUrl.normalize("   "))
        assertEquals("", EndpointUrl.normalize("ftp://files.local/v1"))
        assertFalse(EndpointUrl.isUsable("ftp://files.local"))
        assertFalse(EndpointUrl.isUsable(""))
        assertTrue(EndpointUrl.isUsable("http://10.0.2.2:8111"))
    }

    @Test
    fun `открытый http допустим только для локальных адресов`() {
        assertTrue(EndpointUrl.isPlainHttpAllowed("http://10.0.2.2:8111/v1"))
        assertTrue(EndpointUrl.isPlainHttpAllowed("http://localhost:8080"))
        assertFalse(EndpointUrl.isPlainHttpAllowed("http://llm.mf.local/v1"))
        assertFalse(EndpointUrl.isPlainHttpAllowed("https://llm.mf.local/v1"))
    }
}
