package ru.myfit.inference

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelUsageTest {

    @Test
    fun `estimate uses 3_2 chars per token`() {
        assertEquals(0L, UsageEstimate.tokens(""))
        assertEquals(0L, UsageEstimate.tokens("   "))
        assertEquals(3L, UsageEstimate.tokens("привет мир")) // 10 / 3.2 = 3.125 → 3
        assertEquals(3L, UsageEstimate.tokens("a".repeat(10)))
    }

    @Test
    fun `api usage wins over estimate`() {
        val outcome = ChatOutcome(
            content = "ответ",
            usage = ChatUsage(promptTokens = 120, completionTokens = 34),
        )
        val sample = ModelUsageRecorder.sampleOf(
            outcome = outcome,
            messages = listOf(WireMessage.user("вопрос")),
            requestBytes = 100,
            responseBytes = 50,
        )
        assertEquals(120L, sample.promptTokens)
        assertEquals(34L, sample.completionTokens)
        assertFalse(sample.promptEstimated)
        assertFalse(sample.completionEstimated)
        assertEquals(100L, sample.requestBytes)
        assertEquals(50L, sample.responseBytes)
    }

    @Test
    fun `missing usage falls back to estimate flags`() {
        val outcome = ChatOutcome(
            content = "b".repeat(32), // 10 токенов
            toolCalls = listOf(ToolCall("id", "search", "c".repeat(16))), // 5 токенов
            usage = ChatUsage(promptTokens = 0, completionTokens = 0),
        )
        val sample = ModelUsageRecorder.sampleOf(
            outcome = outcome,
            messages = listOf(
                WireMessage.system("s".repeat(32)), // 10
                WireMessage.user("t".repeat(16)),   // 5
            ),
            requestBytes = 7,
            responseBytes = 9,
        )
        assertTrue(sample.promptEstimated)
        assertTrue(sample.completionEstimated)
        assertEquals(15L, sample.promptTokens)
        assertEquals(15L, sample.completionTokens)
    }

    @Test
    fun `data_uri картинок входит в оценку промпта`() {
        // v1.1: vision-запрос уезжает с base64 data-URI — он тоже жрёт контекст.
        val outcome = ChatOutcome(content = "")
        val sample = ModelUsageRecorder.sampleOf(
            outcome = outcome,
            messages = listOf(
                WireMessage.userWithImages("прочитай", listOf("x".repeat(320))), // 100 токенов
            ),
            requestBytes = 1,
            responseBytes = 1,
        )
        // "прочитай" (8 симв: 8/3.2=2.5 → round 3) + data-URI 320/3.2=100.
        assertEquals(103L, sample.promptTokens)
        assertTrue(sample.promptEstimated)
    }

    @Test
    fun `sink receives samples and broken sink never throws`() {
        val seen = mutableListOf<ModelUsageSample>()
        ModelUsageRecorder.attach { seen += it }
        ModelUsageRecorder.record(ModelUsageSample(promptTokens = 1))
        ModelUsageRecorder.attach { throw IllegalStateException("сломанный приёмник") }
        ModelUsageRecorder.record(ModelUsageSample(promptTokens = 2)) // не должно долететь наружу
        ModelUsageRecorder.attach(null)
        ModelUsageRecorder.record(ModelUsageSample(promptTokens = 3)) // без приёмника — тоже тихо
        assertEquals(1, seen.size)
        assertEquals(1L, seen.first().promptTokens)
    }
}
