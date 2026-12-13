package ru.myfit.catalog

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.myfit.inference.EngineCapabilities
import ru.myfit.inference.EndpointConfig

/**
 * Хост-тесты клиента §5.4 поверх фейкового [LabelVisionTransport]: пре-фильтр
 * vision (§5.4 п.2), единственный reminder-повтор при полном провале парсинга,
 * авто-повтор со сжатием на 413, отсутствие повторов при отказе модели.
 */
class LabelVisionClientTest {

    private class FakeTransport(
        private val replies: MutableList<LabelVisionSend>,
    ) : LabelVisionTransport {
        val prompts = mutableListOf<String>()
        val dataUrls = mutableListOf<String>()

        override suspend fun ask(imageDataUrl: String, userPrompt: String): LabelVisionSend {
            dataUrls += imageDataUrl
            prompts += userPrompt
            return replies.removeAt(0)
        }
    }

    private fun visionConfig() = EndpointConfig(
        baseUrl = "https://example.test/v1",
        apiKey = "***",
        model = "vision-model",
        capabilities = EngineCapabilities(vision = true, jsonMode = true, probed = true),
    )

    private fun clientWith(vararg replies: LabelVisionSend): Pair<LabelVisionClient, FakeTransport> {
        val transport = FakeTransport(replies.toMutableList())
        val client = LabelVisionClient(
            config = visionConfig(),
            transport = transport,
            encoder = { bytes, _ -> bytes },
        )
        return client to transport
    }

    private val okJson =
        """{"name":"Творог","energy_kcal":121,"protein_g":17,"fat_g":5,"carbs_g":2}"""

    @Test
    fun `probe-unconfirmed vision is refused before any request`() = runTest {
        val transport = FakeTransport(mutableListOf())
        val client = LabelVisionClient(
            config = EndpointConfig(
                baseUrl = "https://example.test/v1",
                apiKey = "***",
                model = "m",
                capabilities = EngineCapabilities(vision = false, probed = true),
            ),
            transport = transport,
            encoder = { bytes, _ -> bytes },
        )
        val flow = client.recognize(byteArrayOf(1, 2, 3))
        assertEquals(LabelVisionFlow.Failure(LabelVision.NEEDS_VISION_RU), flow)
        assertTrue(transport.prompts.isEmpty())
    }

    @Test
    fun `unconfigured endpoint is refused with its own reason`() = runTest {
        val flow = LabelVisionClient(
            config = EndpointConfig(baseUrl = "", apiKey = "", model = ""),
            transport = FakeTransport(mutableListOf()),
            encoder = { bytes, _ -> bytes },
        ).recognize(byteArrayOf(1))
        assertEquals(
            LabelVisionFlow.Failure(LabelVisionClient.ENDPOINT_NOT_CONFIGURED_RU),
            flow,
        )
    }

    @Test
    fun `valid answer passes image data uri and temp zero prompt once`() = runTest {
        val (client, transport) = clientWith(LabelVisionSend.Answer(okJson))
        val flow = client.recognize(byteArrayOf(0x01, 0x02))
        assertTrue(flow is LabelVisionFlow.Recognized)
        val outcome = (flow as LabelVisionFlow.Recognized).outcome
        assertTrue(outcome is LabelVision.LabelVisionOutcome.Ok)
        assertEquals(1, transport.prompts.size)
        assertTrue(transport.dataUrls.single().startsWith(LabelVisionClient.DATA_URI_PREFIX))
        assertEquals(LabelVision.USER_PROMPT_RU, transport.prompts.single())
    }

    @Test
    fun `full parse failure retried exactly once with hardening reminder`() = runTest {
        val (client, transport) = clientWith(
            LabelVisionSend.Answer("абстрактный мусор без json"),
            LabelVisionSend.Answer(okJson),
        )
        val flow = client.recognize(byteArrayOf(1))
        assertTrue(flow is LabelVisionFlow.Recognized)
        assertTrue(
            (flow as LabelVisionFlow.Recognized).outcome is LabelVision.LabelVisionOutcome.Ok,
        )
        assertEquals(2, transport.prompts.size)
        assertTrue(transport.prompts[1].contains(LabelVision.REFINE_REMINDER_RU))
        assertTrue("первый запрос — без напоминания", !transport.prompts[0].contains(LabelVision.REFINE_REMINDER_RU))
    }

    @Test
    fun `second consecutive parse failure is final reject without third request`() = runTest {
        val (client, transport) = clientWith(
            LabelVisionSend.Answer("мусор"),
            LabelVisionSend.Answer("снова мусор"),
        )
        val flow = client.recognize(byteArrayOf(1))
        assertTrue(flow is LabelVisionFlow.Recognized)
        val outcome = (flow as LabelVisionFlow.Recognized).outcome
        assertTrue(outcome is LabelVision.LabelVisionOutcome.Reject)
        assertEquals(2, transport.prompts.size)
    }

    @Test
    fun `model refusal is not retried`() = runTest {
        val (client, transport) = clientWith(
            LabelVisionSend.Answer("Я не могу разобрать это фото"),
        )
        val flow = client.recognize(byteArrayOf(1))
        val outcome = (flow as LabelVisionFlow.Recognized).outcome
        assertEquals(LabelVision.REFUSAL_RU, (outcome as LabelVision.LabelVisionOutcome.Reject).reasonRu)
        assertEquals(1, transport.prompts.size)
    }

    @Test
    fun `http 413 retried once with lower quality plan`() = runTest {
        val transport = FakeTransport(
            mutableListOf(
                LabelVisionSend.Error(413, "too large"),
                LabelVisionSend.Answer(okJson),
            ),
        )
        val seenQuality = mutableListOf<Int>()
        val client = LabelVisionClient(
            config = visionConfig(),
            transport = transport,
            encoder = { bytes, plan -> seenQuality += plan.quality; bytes },
        )
        val flow = client.recognize(byteArrayOf(1))
        assertTrue(flow is LabelVisionFlow.Recognized)
        assertEquals(listOf(LabelVisionClient.JPEG_QUALITY, 65), seenQuality)
    }

    @Test
    fun `non 413 server error becomes failure without retry`() = runTest {
        val (client, transport) = clientWith(LabelVisionSend.Error(401, "Ключ отклонён"))
        val flow = client.recognize(byteArrayOf(1))
        assertEquals(LabelVisionFlow.Failure("Ключ отклонён"), flow)
        assertEquals(1, transport.prompts.size)
    }

    @Test
    fun `needs vision reason covers unprobed endpoint too`() {
        assertNull(LabelVisionClient.needsVisionReasonRu(visionConfig()))
        assertEquals(
            LabelVision.NEEDS_VISION_RU,
            LabelVisionClient.needsVisionReasonRu(
                EndpointConfig(baseUrl = "https://a.test", apiKey = "k", model = "m"),
            ),
        )
    }
}
