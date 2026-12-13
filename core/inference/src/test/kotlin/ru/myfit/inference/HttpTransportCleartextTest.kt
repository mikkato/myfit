package ru.myfit.inference

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

/**
 * Гейт открытого HTTP: запрет cleartext в манифесте, второй контур — проверка
 * в HttpTransport до соединения (тот же текст ошибки на JVM и в тестах; порт донора).
 */
class HttpTransportCleartextTest {

    @Test
    fun `plain http на внешний хост отклоняется до соединения`() {
        val error = assertThrows(InferenceError.BadRequest::class.java) {
            runBlocking {
                HttpTransport().post("http://llm.company.ru/v1/chat/completions", apiKey = "", body = "{}")
            }
        }
        assertTrue(
            "текст объясняет https: " + error.userMessage,
            error.userMessage.contains("https") || error.message.orEmpty().contains("https"),
        )
    }

    @Test
    fun `plain http на адрес разработки проходит гейт`() {
        // Гейт — чистая проверка адреса: локальные не бросают (соединение здесь не открывается).
        assertTrue(EndpointUrl.isPlainHttpAllowed("http://localhost:8080/v1"))
        assertTrue(EndpointUrl.isPlainHttpAllowed("http://127.0.0.1:11434"))
        assertTrue(EndpointUrl.isPlainHttpAllowed("http://10.0.2.2:8111/v1"))
        assertEquals(false, EndpointUrl.isPlainHttpAllowed("http://llm.company.ru/v1"))
    }

    @Test
    fun `https на любой хост гейт не касается`() {
        // https не отклоняется гейтом: дойдёт до соединения и упадёт на сети/DNS,
        // а не на валидации адреса. Проверяем, что бросается НЕ BadRequest гейта.
        val error = runCatching {
            runBlocking {
                HttpTransport(connectTimeoutMs = 1).post("https://no-such-host.invalid/v1/chat/completions", apiKey = "", body = "{}")
            }
        }.exceptionOrNull()
        assertTrue(
            "ошибка сети, не гейта: $error",
            error != null && error !is InferenceError.BadRequest,
        )
    }

    @Test
    fun ` bounded_чтение бросает при переполнении`() {
        val huge = ByteArray(64 * 1024 * 3) // 192 КиБ при лимите 128 КиБ
        val error = assertThrows(InferenceError.Protocol::class.java) {
            readBoundedBytes(ByteArrayInputStream(huge), 128L * 1024)
        }
        assertTrue("текст про размер: " + error.message, error.message!!.contains("больше"))
    }

    @Test
    fun `bounded_чтение ровно лимита не бросает`() {
        val exact = ByteArray(1024) { 'a'.code.toByte() }
        assertEquals(1024, readBoundedBytes(ByteArrayInputStream(exact), 1024L).length)
    }

    @Test
    fun `константа лимита тела — 8 МиБ`() {
        // Контракт ТЗ §3.2: MAX_RESPONSE_BYTES = 8 MiB.
        assertEquals(8L * 1024 * 1024, HttpResponse.MAX_RESPONSE_BYTES)
    }
}
