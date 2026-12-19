package ru.myfit.health.huawei

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Host-тесты разбора ответов облака и OAuth-хелперов (без сети, реальный
 * org.json — паттерн :core:sync). Фикстуры повторяют живые формы ответов
 * (sportStat/heartRateTotal/professionalSleepTotal/WEIGHT_BODYFAT_BROAD).
 */
class HuaweiParsersTest {

    @Test
    fun `dayKey accepts YYYYMMDD int and epoch millis`() {
        assertEquals("2026-12-19", dayKey(20261219))
        assertEquals("2026-12-19", dayKey("20261219"))
        // 2026-12-19T00:00:00Z+3 ≈ ms-штамп — должен читаться как дата.
        assertNotNull(dayKey(1797656400000L))
        assertNull(dayKey(-5))
    }

    @Test
    fun `sports stat picks aggregate row and converts millikcal`() {
        val answer = JSONObject(
            """
            {"sportStat":[
              {"recordDay":20261218,"sportType":0,
               "sportBasicInfo":{"steps":8123,"distance":5670,"calorie":345000},
               "activeHourBasic":{"countActiveHour":7}},
              {"recordDay":20261218,"sportType":4,
               "sportBasicInfo":{"steps":100,"distance":300,"calorie":9000}}
            ]}
            """.trimIndent(),
        )
        val days = parseSportsStat(answer)
        assertEquals(1, days.size)
        val day = days.getValue("2026-12-18")
        assertEquals(8123, day.steps)
        assertEquals(5670.0, day.distanceM!!, 0.001)
        assertEquals(345.0, day.kcal!!, 0.001) // милликилокалории → ккал
        assertEquals(7, day.activeHours)
    }

    @Test
    fun `health stat parses resting hr and sleep minutes`() {
        val answer = JSONObject(
            """
            {"heartRateTotal":[
              {"recordDay":20261218,"heartRateBasic":{"lastRestHeartRate":58,"maxHeartRate":0}}
            ],
             "professionalSleepTotal":[
              {"recordDay":20261218,"professionalSleep":{
                "allSleepTime":452,"deepSleepTime":96,"lightSleepTime":260,
                "dreamTime":80,"awakeTime":-1}}
            ]}
            """.trimIndent(),
        )
        val day = parseHealthStat(answer).getValue("2026-12-18")
        assertEquals(58, day.restingHr)
        assertEquals(452L, day.sleepDurationMin)
        assertEquals(96L, day.sleepDeepMin)
        assertNull(day.sleepAwakeMin) // -1 = «не измеряли», не значение
    }

    @Test
    fun `weigh ins parse dedupe and skip unassigned`() {
        val records = listOf(
            JSONObject(
                """
                {"recordId":1,"startTime":1797656400000,
                 "samplePoints":[{"key":"WEIGHT_BODYFAT_BROAD","startTime":1797656400000,
                   "value":"{\"bodyWeight\":81.25,\"bodyFatRate\":18.4,\"height\":180}"}]}
                """.trimIndent(),
            ),
            // Повтор того же взвешивания через минуту — склеивается.
            JSONObject(
                """
                {"recordId":2,"startTime":1797656460000,
                 "samplePoints":[{"key":"WEIGHT_BODYFAT_BROAD","startTime":1797656460000,
                   "value":"{\"bodyWeight\":81.25,\"height\":180}"}]}
                """.trimIndent(),
            ),
            // conflictFlag 3 — весы не узнали человека: пропуск.
            JSONObject(
                """
                {"recordId":3,"startTime":1797660000000,
                 "samplePoints":[{"key":"WEIGHT_BODYFAT_BROAD","startTime":1797660000000,
                   "value":"{\"bodyWeight\":70.0,\"conflictFlag\":3,\"height\":170}"}]}
                """.trimIndent(),
            ),
        )
        val rows = HuaweiWeighIn.parse(records)
        assertEquals(1, rows.size)
        assertEquals(81.25, rows[0].weightKg, 0.001)
        assertEquals(18.4, rows[0].bodyFatPct!!, 0.001)
        assertTrue(rows[0].day.isNotBlank())
    }

    @Test
    fun `redirect code requires matching state and hms prefix`() {
        val pending = HuaweiPending("verifier", "ab12cd34", 0L)
        val client = HuaweiAuthClient(HuaweiTransport { _, _, _ -> HuaweiResponse(200, "{}") })
        assertEquals(
            "SECRET",
            client.codeFromRedirect("hms://redirect_url?code=SECRET&state=ab12cd34", pending.state),
        )
        assertNull(client.codeFromRedirect("hms://redirect_url?code=SECRET&state=other", pending.state))
        assertNull(client.codeFromRedirect("https://example.com?code=SECRET&state=ab12cd34", pending.state))
    }

    @Test
    fun `ensure ok maps fatal and non fatal codes`() {
        val fatal = JSONObject("""{"resultCode":20020003,"resultDesc":"bad rt"}""")
        runCatching { HuaweiAuthClient.ensureOk(fatal, "вход") }
            .onSuccess { error("должно было бросить") }
            .onFailure { assertTrue(it is HuaweiAuthException) }
        val soft = JSONObject("""{"resultCode":1001,"resultDesc":"window"}""")
        runCatching { HuaweiAuthClient.ensureOk(soft, "запрос") }
            .onFailure {
                assertTrue(it is HuaweiCloudException)
                assertTrue(it.message!!.contains("1001"))
            }
            .onSuccess { error("должно было бросить") }
        HuaweiAuthClient.ensureOk(JSONObject("""{"resultCode":0}"""), "ok") // не бросает
        HuaweiAuthClient.ensureOk(JSONObject("""{}"""), "ok") // вердикта нет — не бросает
    }

    @Test
    fun `token repository roundtrip via fake kv`() {
        val map = mutableMapOf<String, String>()
        val longs = mutableMapOf<String, Long>()
        val kv = object : HuaweiKv {
            override fun getString(key: String, default: String?) = map[key] ?: default
            override fun putString(key: String, value: String?) {
                if (value == null) map.remove(key) else map[key] = value
            }

            override fun getLong(key: String, default: Long) = longs[key] ?: default
            override fun putLong(key: String, value: Long) { longs[key] = value }
            override fun remove(key: String) { map.remove(key); longs.remove(key) }
        }
        val base64ish = object : HuaweiSecretStore {
            override fun encode(plaintext: String) = "enc:v1:" + java.util.Base64.getEncoder()
                .encodeToString(plaintext.toByteArray())

            override fun decode(stored: String): String? =
                stored.removePrefix("enc:v1:").takeIf { stored.startsWith("enc:v1:") }
                    ?.let { String(java.util.Base64.getDecoder().decode(it)) }
        }
        val repo = HuaweiTokenRepository(kv, base64ish)
        assertTrue(!repo.isAuthorized())
        repo.save(
            HuaweiTokens("A", "R", 100L, 200L, "uid-1", 8L, HuaweiConst.SESSION_HOSTS[0]),
        )
        assertTrue(repo.isAuthorized())
        val loaded = repo.load()!!
        assertEquals("A", loaded.accessToken)
        assertEquals("R", loaded.refreshToken)
        assertEquals("uid-1", loaded.uid)
        assertEquals(8L, loaded.siteId)
        repo.logout()
        assertTrue(!repo.isAuthorized())
        assertNull(repo.load())
    }
}
