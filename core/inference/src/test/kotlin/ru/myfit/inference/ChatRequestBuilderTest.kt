package ru.myfit.inference

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Хост-тест мини-билдера payload (ТЗ §7.2/§7.3): messages, response_format,
 * температура извне, tools опционально, overlay перекрывает json_object на
 * json_schema, служебные «_»-ключи в payload не едут, `toString()` не протекает
 * ключ (паттерн маски LlmEndpoint: первые 4 + «…»).
 */
class ChatRequestBuilderTest {

    private val config = EndpointConfig(
        baseUrl = "https://example.test/v1",
        apiKey = "sk-TESTMASK-0123456789",
        model = "qwen-test",
        maxTokens = 2048,
    )

    @Test
    fun `payload — базовый json_object без tools`() {
        val payload = ChatRequestBuilder.build(
            config = config,
            system = "системная часть",
            user = "остаток 900 ккал",
            temperature = 0.0,
        ).toPayload()
        assertEquals("qwen-test", payload.getString("model"))
        assertEquals(0.0, payload.getDouble("temperature"), 1e-9)
        assertEquals(2048, payload.getInt("max_tokens"))
        assertFalse("одноразовый запрос не стримит", payload.getBoolean("stream"))
        assertEquals("json_object", payload.getJSONObject("response_format").getString("type"))
        assertFalse("tools нет — поля нет", payload.has("tools"))
        val messages = payload.getJSONArray("messages")
        assertEquals(2, messages.length())
        assertEquals("system", messages.getJSONObject(0).getString("role"))
        assertEquals("системная часть", messages.getJSONObject(0).getString("content"))
        assertEquals("user", messages.getJSONObject(1).getString("role"))
    }

    @Test
    fun `overlay перекрывает response_format, служебные ключи отсекаются`() {
        val overlay = mapOf(
            "response_format" to mapOf(
                "type" to "json_schema",
                "json_schema" to mapOf(
                    "name" to "myfit_meal_plan",
                    "strict" to true,
                    "schema" to mapOf("type" to "object", "required" to listOf("items")),
                ),
            ),
            "max_tokens" to 512,
            "_prompt_ver" to "mp-1",
            "_allowed_ids" to listOf(1, 2, 3),
            "_ignored_null" to null,
        )
        val payload = ChatRequestBuilder.build(
            config = config,
            system = "s",
            user = "u",
            temperature = 0.0,
            overlay = overlay,
        ).toPayload()
        val format = payload.getJSONObject("response_format")
        assertEquals("json_schema", format.getString("type"))
        assertEquals("myfit_meal_plan", format.getJSONObject("json_schema").getString("name"))
        assertTrue(format.getJSONObject("json_schema").getBoolean("strict"))
        assertEquals(
            JSONArray(listOf("items")).toString(),
            format.getJSONObject("json_schema").getJSONObject("schema").getJSONArray("required").toString(),
        )
        // Overlay может перекрыть и скалярное поле.
        assertEquals(512, payload.getInt("max_tokens"))
        assertFalse(payload.has("_prompt_ver"))
        assertFalse(payload.has("_allowed_ids"))
        assertFalse(payload.has("_ignored_null"))
    }

    @Test
    fun `tools и tool_choice попадают только при непустом массиве`() {
        val tools = JSONArray()
            .put(JSONObject().put("type", "function").put("function", JSONObject().put("name", "myfit_diary_get")))
        val withTools = ChatRequestBuilder.build(
            config = config, system = "s", user = "u", temperature = 0.3,
            jsonMode = false, tools = tools, toolChoice = "auto",
        ).toPayload()
        assertEquals("myfit_diary_get", withTools.getJSONArray("tools").getJSONObject(0).getJSONObject("function").getString("name"))
        assertEquals("auto", withTools.getString("tool_choice"))
        assertFalse(withTools.has("response_format"))

        val emptyTools = ChatRequestBuilder.build(
            config = config, system = "s", user = "u", temperature = 0.3,
            tools = JSONArray(), toolChoice = "auto",
        ).toPayload()
        assertFalse("пустой массив tools не едет", emptyTools.has("tools"))
        assertFalse(emptyTools.has("tool_choice"))
    }

    @Test
    fun `toString и apiKeyMasked — без открытого ключа`() {
        val request = ChatRequestBuilder.build(config = config, system = "s", user = "u", temperature = 0.0)
        assertEquals("sk-T…", request.apiKeyMasked)
        assertFalse(request.toString().contains("TESTMASK"))
        assertFalse(request.toString().contains("0123456789"))
        assertTrue(request.toString().contains("sk-T…"))
        // Короткий ключ маскируется целиком.
        val short = request.copy(apiKey = "abc")
        assertEquals("…", short.apiKeyMasked)
    }

    @Test
    fun `image-сообщения сериализуются мультимодально`() {
        val request = WirePayload(
            model = "vision-test",
            apiKey = "sk-x",
            messages = listOf(WireMessage.userWithImages("прочитай этикетку", listOf("data:image/jpeg;base64,QUJD"))),
            temperature = 0.0,
            maxTokens = 256,
        )
        val content = request.toPayload().getJSONArray("messages").getJSONObject(0).getJSONArray("content")
        assertEquals("text", content.getJSONObject(0).getString("type"))
        assertEquals("image_url", content.getJSONObject(1).getString("type"))
        assertEquals("data:image/jpeg;base64,QUJD", content.getJSONObject(1).getJSONObject("image_url").getString("url"))
    }
}
