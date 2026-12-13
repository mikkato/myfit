package ru.myfit.health

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Парсер РЕАЛЬНОГО GDPR-ZIP дампа Huawei Health (M4-fix/BLOCKER) на golden-
 * фикстуре tests/golden/huawei/build_golden.py (huawei_gdpr_golden.zip):
 * схема по docs/DATA-SOURCES.md §2 + MIT-фикстуры JordyThien/Huawei-Health-
 * Importer (tests/golden/huawei/upstream_mit/). Ожидаемые значения считаются
 * вручную по фикстуре; зона дампа +0300, порог суток 04:00 (DayKeys).
 */
class HuaweiHealthZipImporterTest {

    private class Fixture(writer: HuaweiMetricsWriter? = null) {
        val conn = openSchemaV01Connection()
        val gateway = JdbcSqlGateway(conn)
        val store = StepStateStore(gateway)
        val importer = HuaweiHealthZipImporter(
            gateway,
            profile = { HuaweiHealthZipImporter.ImportProfile(heightCm = 175.0, weightKg = 80.0) },
            zone = ZoneId.of("UTC"), // намеренно «чужая» зона: записи несут timeZone +0300
            metricsWriter = writer,
        )

        fun importGolden(): HuaweiHealthZipImporter.ImportReport =
            importer.import(resource("huawei_gdpr_golden.zip"), nowMs = 1_000L)

        fun weightOn(day: String, source: String = "zip"): Double? =
            gateway.query("SELECT weight_kg FROM weight_log WHERE day=? AND source=?", listOf(day, source))
                .firstOrNull()?.firstOrNull() as Double?
    }

    companion object {
        fun resource(name: String) = checkNotNull(
            HuaweiHealthZipImporterTest::class.java.classLoader.getResourceAsStream(name),
        ) { "нет фикстуры $name в test/resources" }
    }

    @Test
    fun `golden dump fills steps and weight with real schema`() {
        val f = Fixture()
        val r = f.importGolden()
        // Шаги — из Sport per minute merged (дедуп триплов: 3× одинаковых записей
        // → 1; без дедупа было бы 900/3300).
        assertEquals(2, r.stepDays)
        assertEquals(300, f.store.dailySteps("2026-12-01")) // 120+100+80
        assertEquals(1_100, f.store.dailySteps("2026-12-02")) // 500+600
        assertEquals("zip", f.store.dailySource("2026-12-01"))
        // Дистанция и калории — из дампа (distance м; calorie условные единицы ÷100).
        val row = f.gateway.query(
            "SELECT distance_m, active_kcal FROM steps_daily WHERE day='2026-12-01'",
        ).first()
        assertEquals(214.0, (row[0] as Number).toDouble(), 1e-9) // 85+72+57
        assertEquals(7.5, (row[1] as Number).toDouble(), 1e-9) // (269+250+231)/100
        // Вес — embedded JSON {bodyWeight} в WEIGHT_BODYFAT_BROAD; битый JSON и
        // 5150 «кг» пропущены, день 2 = 77.9.
        assertEquals(2, r.weightDays)
        assertEquals(78.4, f.weightOn("2026-12-01")!!, 1e-9)
        assertEquals(77.9, f.weightOn("2026-12-02")!!, 1e-9)
        // Распознаны 3 JSON-набора; битый и пустой JSON — в unrecognized.
        assertEquals(3, r.recognizedFiles.size)
        assertEquals(
            listOf(
                "HUAWEI_HEALTH_20261203/Health detail data & description/broken_part.json",
                "HUAWEI_HEALTH_20261203/Health detail data & description/empty_part.json",
            ).sorted(),
            r.unrecognized.sorted(),
        )
    }

    @Test
    fun `epoch-ms and record timezone fix the day key`() {
        // RHR 06:00 +03:00 = 03:00 UTC: при игнорировании timeZone (и пороге
        // 04:00 в UTC) уехал бы в 2026-11-30. HR 01:00 3-го +03:00 — в сутки 2-го.
        val m = Fixture().importGolden().metrics
        assertEquals(setOf("2026-12-01", "2026-12-02"), m.restingHeartRateByDay.keys)
        assertEquals(54.0, m.restingHeartRateByDay["2026-12-01"]!!, 1e-9)
        assertEquals(52.0, m.restingHeartRateByDay["2026-12-02"]!!, 1e-9)
        assertEquals(setOf("2026-12-01", "2026-12-02"), m.heartRateByDay.keys)
    }

    @Test
    fun `sample point dedup collapses triplets`() {
        // HR: первая точка дня 1 продублирована (key+startTime+endTime) →
        // 4 уникальных, avg (60+80+100+120)/4 = 90. Без дедупа avg = 84.
        val hr = Fixture().importGolden().metrics.heartRateByDay["2026-12-01"]!!
        assertEquals(90.0, hr.avgBpm, 1e-9)
        assertEquals(60, hr.minBpm)
        assertEquals(120, hr.maxBpm)
        // Сон: DEEP-спан 23:00→00:45 и SHALLOW 00:30→02:30 продублированы.
        val sleep = Fixture().importGolden().metrics.sleepByDay["2026-12-01"]!!
        assertEquals(150, sleep.deepMin) // (23:00→00:45)=105 + (00:15→01:00)=45, дубль схлопнут
        assertEquals(120, sleep.shallowMin)
        assertEquals(60, sleep.remMin)
        assertEquals(20, sleep.awakeMin)
        assertEquals(510, sleep.mainSleepMin) // SLEEP_RECORD 23:00→07:30
        assertEquals(30, Fixture().importGolden().metrics.sleepByDay["2026-12-02"]!!.napMin)
    }

    @Test
    fun `embedded json metrics parsed per key`() {
        val m = Fixture().importGolden().metrics
        // SpO2 {avgSaturation}: (96+92)/2, битый «{"avg» пропущен.
        assertEquals(94.0, m.spo2ByDay["2026-12-01"]!!, 1e-9)
        // Вода {drinkWater} — сумма мл.
        assertEquals(550.0, m.waterMlByDay["2026-12-01"]!!, 1e-9)
        assertEquals(180.0, m.waterMlByDay["2026-12-02"]!!, 1e-9)
        // Стресс: алиасы STRESS_DATA {score} и STRESS {stressScore}.
        assertEquals(42.0, m.stressByDay["2026-12-01"]!!, 1e-9)
        // % жира из weight-embedded JSON.
        assertEquals(18.5, m.bodyFatPctByDay["2026-12-01"]!!, 1e-9)
        // Motion path: трипlice → 1 тренировка, kcal = 15230/100.
        assertEquals(1, m.workouts.size)
        assertEquals(4200, m.workouts[0].steps)
        assertEquals(152.3, m.workouts[0].kcal!!, 1e-6)
        assertTrue(m.provenanceNotes.any { "/100" in it })
    }

    @Test
    fun `xls summary is deliberately ignored and warned`() {
        val r = Fixture().importGolden()
        assertTrue(r.unrecognized.none { it.endsWith(".xls") })
        assertTrue(r.recognizedFiles.none { it.endsWith(".xls") })
        assertTrue(r.warnings.any { ".xls" in it })
    }

    @Test
    fun `metrics writer hook receives typed metrics`() {
        var written: HuaweiImportMetrics? = null
        val r = Fixture(writer = { written = it }).importGolden()
        assertNotNull(written)
        assertTrue(written!!.heartRateByDay.isNotEmpty())
        assertEquals(r.metrics, written)
    }

    @Test
    fun `zip does not override manual steps but fills empty days`() {
        val f = Fixture()
        f.store.upsertDaily("2026-12-01", "manual", 999, null, null, nowMs = 1)
        val r = f.importGolden()
        assertEquals(999, f.store.dailySteps("2026-12-01")) // manual сильнее zip
        assertEquals(1_100, f.store.dailySteps("2026-12-02")) // пустой день заполнен
        assertEquals(1, r.stepDays) // день manual не засчитан
        assertTrue(r.warnings.any { "2026-12-01" in it })
    }

    @Test
    fun `weight import keeps manual rows separate`() {
        val f = Fixture()
        f.gateway.exec(
            "INSERT INTO weight_log (day, weight_kg, source, created_at) VALUES ('2026-12-01', 90.0, 'manual', 1)",
        )
        f.importGolden()
        assertEquals(90.0, f.weightOn("2026-12-01", "manual")!!, 1e-9) // manual не тронут
        assertEquals(78.4, f.weightOn("2026-12-01", "zip")!!, 1e-9) // day-collision — своя строка zip
    }

    @Test
    fun `repeat import is idempotent`() {
        val f = Fixture()
        f.importGolden()
        f.importGolden()
        assertEquals(300, f.store.dailySteps("2026-12-01"))
        val n = (f.gateway.query("SELECT COUNT(*) FROM weight_log WHERE source='zip'")
            .first().first() as Number).toInt()
        assertEquals(2, n)
    }

    @Test
    fun `corrupted archive degrades gracefully in russian`() {
        val f = Fixture()
        // Не-архив вообще.
        val r1 = f.importer.import(ByteArrayInputStream("это не zip".toByteArray()), nowMs = 1)
        assertEquals(0, r1.stepDays)
        assertTrue(r1.warnings.any { "Не удалось прочитать архив" in it })
        // ZIP с паролем AES, а пароль не передан.
        val encrypted = aesZipOf("a/health_detail_data_x.json", healthJson())
        val r2 = f.importer.import(ByteArrayInputStream(encrypted), nowMs = 1)
        assertEquals(0, r2.stepDays)
        assertTrue(r2.warnings.any { "Не удалось прочитать архив" in it })
    }

    @Test
    fun `password protected aes dump opens with password`() {
        val f = Fixture()
        val zip = aesZipOf(
            "HUAWEI_HEALTH/Health detail data & description/health_detail_data_1.json",
            healthJson(),
        )
        val r = f.importer.import(ByteArrayInputStream(zip), nowMs = 1, password = "secret")
        assertEquals(1, r.weightDays)
        assertEquals(78.4, f.weightOn("2026-12-01")!!, 1e-9)
        assertTrue(r.warnings.isEmpty())
    }

    @Test
    fun `empty and junk json never throw`() {
        val f = Fixture()
        val zip = zipOf(
            "x/ok.json" to """[{"samplePoints":"не массив"}]""",
            "x/empty.json" to "   ",
            "x/broken.json" to "[{oops",
            "x/binary.txt" to "не json",
            "x/shape.json" to """[{"foo":1}]""",
        )
        val r = f.importer.import(zip, nowMs = 1)
        assertEquals(0, r.stepDays)
        assertEquals(0, r.weightDays)
        assertTrue(r.metrics.isEmpty)
        assertEquals(
            listOf("x/broken.json", "x/empty.json", "x/ok.json", "x/shape.json").sorted(),
            r.unrecognized.sorted(),
        )
        assertTrue(r.warnings.any { "повреждённый JSON" in it })
    }

    // ── конструкторы фикстур в памяти ────────────────────────────────────────

    /** Один валидный health-detail файл (вес 78.4, 2026-12-01 09:00 +0300). */
    private fun healthJson(): String = """
        [{"appType":1,"deviceCode":100000001,"type":8,"startTime":1796104800000,
          "endTime":1796104800000,"timeZone":"+0300",
          "samplePoints":[{"key":"WEIGHT_BODYFAT_BROAD","startTime":1796104800000,
            "endTime":1796104800000,"unit":"0",
            "value":"{\"bodyWeight\": 78.4, \"bodyFatRate\": 18.5}"}]}]
    """.trimIndent()

    private fun zipOf(vararg entries: Pair<String, String>): ByteArrayInputStream {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { z ->
            entries.forEach { (name, text) ->
                z.putNextEntry(ZipEntry(name))
                z.write(text.toByteArray(Charsets.UTF_8))
                z.closeEntry()
            }
        }
        return ByteArrayInputStream(bos.toByteArray())
    }

    private fun aesZipOf(name: String, json: String): ByteArray {
        val bos = ByteArrayOutputStream()
        val params = net.lingala.zip4j.model.ZipParameters().apply {
            isEncryptFiles = true
            encryptionMethod = net.lingala.zip4j.model.enums.EncryptionMethod.AES
            aesKeyStrength = net.lingala.zip4j.model.enums.AesKeyStrength.KEY_STRENGTH_256
            fileNameInZip = "HUAWEI_HEALTH_20261203/$name"
        }
        net.lingala.zip4j.io.outputstream.ZipOutputStream(bos, "secret".toCharArray()).use { z ->
            z.putNextEntry(params)
            z.write(json.toByteArray(Charsets.UTF_8))
            z.closeEntry()
        }
        return bos.toByteArray()
    }
}

/** Граница суток 04:00 (ТЗ §5.1) — ключ дня для шагов. */
class DayKeysTest {
    private val utc = ZoneId.of("UTC")

    @Test
    fun `day flips at 04 00 not midnight`() {
        fun key(y: Int, mo: Int, d: Int, h: Int, mi: Int): String = DayKeys.dayKey(
            java.time.LocalDateTime.of(y, mo, d, h, mi).atZone(utc).toInstant().toEpochMilli(), utc,
        )
        assertEquals("2026-12-12", key(2026, 12, 13, 3, 59))
        assertEquals("2026-12-13", key(2026, 12, 13, 4, 0))
        assertEquals("2026-12-13", key(2026, 12, 13, 23, 59))
        assertEquals("2026-12-13", key(2026, 12, 14, 1, 30)) // поздний ужин 01:30 — вчерашний день
    }
}

/** Лестница приоритетов источников (ТЗ §6.2). */
class HealthRepositoryTest {

    private class FakeSource(
        override val sourceId: String,
        private val value: Int?,
        private val available: Boolean = true,
    ) : StepSource {
        override suspend fun dailySteps(day: String): Int? = value
        override fun isAvailable(context: android.content.Context): Boolean = available
    }

    @Test
    fun `strongest available source wins, fallbacks are consulted`() {
        val conn = openSchemaV01Connection()
        val store = StepStateStore(JdbcSqlGateway(conn))
        val repo = HealthRepository(
            sources = listOf(
                FakeSource("sensor", 111),
                FakeSource("hc", null), // доступен, но данных нет → следующий
                FakeSource("manual", 222),
            ),
            store = store,
        )
        val steps = kotlinx.coroutines.runBlocking { repo.dailySteps("2026-12-13") { true } }
        assertEquals(222, steps) // manual (ранг 3) сильнее sensor, hc пуст
    }

    @Test
    fun `unavailable hc falls down the ladder`() {
        val store = StepStateStore(JdbcSqlGateway(openSchemaV01Connection()))
        val repo = HealthRepository(
            sources = listOf(FakeSource("hc", 999, available = false), FakeSource("sensor", 500)),
            store = store,
        )
        val steps = kotlinx.coroutines.runBlocking {
            repo.dailySteps("2026-12-13") { it.sourceId != "hc" }
        }
        assertEquals(500, steps)
    }

    @Test
    fun `no live source falls back to canonical steps_daily row`() {
        val store = StepStateStore(JdbcSqlGateway(openSchemaV01Connection()))
        store.upsertDaily("2026-12-12", "zip", 6400, null, null, nowMs = 1)
        val repo = HealthRepository(
            sources = listOf(FakeSource("sensor", null)),
            store = store,
        )
        val steps = kotlinx.coroutines.runBlocking { repo.dailySteps("2026-12-12") { true } }
        assertEquals(6400, steps)
    }

    @Test
    fun `duplicate source ids rejected`() {
        val store = StepStateStore(JdbcSqlGateway(openSchemaV01Connection()))
        runCatching {
            HealthRepository(listOf(FakeSource("sensor", 1), FakeSource("sensor", 2)), store)
        }.onSuccess { error("дубли sourceId должны отклоняться") }
    }
}
