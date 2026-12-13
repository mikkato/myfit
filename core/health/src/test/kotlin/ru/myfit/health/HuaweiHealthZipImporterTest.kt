package ru.myfit.health

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId

/** Парсер GDPR-ZIP Huawei Health на синтетической фикстуре (ТЗ §11.2). */
class HuaweiHealthZipImporterTest {

    private class Fixture {
        val conn = openSchemaV01Connection()
        val gateway = JdbcSqlGateway(conn)
        val store = StepStateStore(gateway)
        val importer = HuaweiHealthZipImporter(gateway) {
            HuaweiHealthZipImporter.ImportProfile(heightCm = 175.0, weightKg = 80.0)
        }

        fun importFixture(): HuaweiHealthZipImporter.ImportReport {
            val zip = checkNotNull(
                javaClass.classLoader.getResourceAsStream("huawei_fixture.zip"),
            ) { "нет фикстуры huawei_fixture.zip в test/resources" }
            return importer.import(zip, nowMs = 1_000L)
        }

        fun weightOn(day: String): Double? =
            gateway.query("SELECT weight_kg FROM weight_log WHERE day=? AND source='zip'", listOf(day))
                .firstOrNull()?.firstOrNull() as Double?
    }

    @Test
    fun `fixture import fills steps and weight`() {
        val f = Fixture()
        val report = f.importFixture()
        // 4 дня шагов: 2 из daily-steps (схема {date,steps}) + 2 из step-summary
        // (обёртка {"data":[...]}, схема {startDateTime, value[]} — value суммируется).
        assertEquals(4, report.stepDays)
        assertEquals(8123, f.store.dailySteps("2026-12-01"))
        assertEquals(10_500, f.store.dailySteps("2026-12-02"))
        assertEquals(5_500, f.store.dailySteps("2026-12-03")) // 3000+2500
        assertEquals(4_000, f.store.dailySteps("2026-12-04"))
        assertEquals("zip", f.store.dailySource("2026-12-01"))
        // Оценки из профиля: 8123 × 0.72625 м
        val row = f.gateway.query(
            "SELECT distance_m, active_kcal FROM steps_daily WHERE day='2026-12-01'",
        ).first()
        assertEquals(8123 * 0.72625, (row[0] as Number).toDouble(), 1e-6)
        assertNotNull(row[1])
        // Вес (схема {startTime, value})
        assertEquals(2, report.weightDays)
        assertEquals(78.4, f.weightOn("2026-12-01")!!, 1e-9)
        assertEquals(78.1, f.weightOn("2026-12-02")!!, 1e-9)
        // Нераспознанный json — в unrecognized (UI покажет список с ручным выбором),
        // не-json файл молча игнорируется.
        assertEquals(listOf("unknown/random.json"), report.unrecognized)
        assertEquals(3, report.recognizedFiles.size)
    }

    @Test
    fun `zip does not override manual rows but fills empty days`() {
        val f = Fixture()
        f.store.upsertDaily("2026-12-01", "manual", 999, null, null, nowMs = 1)
        f.importFixture()
        assertEquals(999, f.store.dailySteps("2026-12-01")) // manual сильнее zip
        assertEquals(10_500, f.store.dailySteps("2026-12-02")) // пустой день заполнен
    }

    @Test
    fun `repeat import is idempotent`() {
        val f = Fixture()
        f.importFixture()
        f.importFixture()
        assertEquals(8123, f.store.dailySteps("2026-12-01"))
        // weight UNIQUE(day,source)+UPSERT — не дубли
        val n = (f.gateway.query("SELECT COUNT(*) FROM weight_log WHERE source='zip'")
            .first().first() as Number).toInt()
        assertEquals(2, n)
    }

    @Test
    fun `weight outside schema range is skipped`() {
        // В фикстуре пульсовых value[]-массивов в weight-файле нет; проверяем
        // прямой функцией: граммы (78400 г) проходят фильтр 20..400 кг? нет.
        val f = Fixture()
        f.gateway.exec(
            "INSERT INTO weight_log (day, weight_kg, source, created_at) VALUES ('2026-01-01', 78.0, 'manual', 1)",
        )
        assertNull(f.weightOn("2026-01-01")) // источник manual, а мы читаем zip-срез
        // Прямой прогон записи вне диапазона веса: 5150 «кг» не проходит фильтр
        // 20..400 (защита от шагов/граммов в value[]) → файл в unrecognized, БД чиста.
        val report = f.importer.import(
            zipOf("weight/x.json", """[{"date":"2026-12-05","value":5150.0}]"""),
            nowMs = 2,
        )
        assertEquals(0, report.weightDays)
        assertEquals(listOf("weight/x.json"), report.unrecognized)
        assertEquals(null, f.weightOn("2026-12-05"))
    }

    private fun zipOf(name: String, json: String): java.io.ByteArrayInputStream {
        val bos = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(bos).use { z ->
            z.putNextEntry(java.util.zip.ZipEntry(name))
            z.write(json.toByteArray(Charsets.UTF_8))
            z.closeEntry()
        }
        return java.io.ByteArrayInputStream(bos.toByteArray())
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
