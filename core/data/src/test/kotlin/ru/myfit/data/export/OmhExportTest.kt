package ru.myfit.data.export

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.myfit.data.JdbcGateway
import ru.myfit.data.MyFitSchemaV01
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.zip.ZipFile

/**
 * OmhExporter (DATA-SOURCES.md §3.1, OMH/IEEE 1752.1-слой, exit-стратегия) на
 * реальном SQLite: ZIP из manifest.json + omh/measurements.csv +
 * omh/measurements.jsonl; профиль timestamp_iso,value,unit,source_app,provenance,loinc;
 * ISO-8601 с зоной; UCUM step/kg/kcal/g; LOINC 55423-8/29463-7; сырой дамп
 * без dedup; пустые таблицы → валидный ZIP со счётчиками 0; NULL-колонки →
 * graceful-пропуск; детерминированность байтов; распаковка java.util.zip.ZipFile.
 */
class OmhExportTest {

    private val zone: ZoneId = ZoneId.of("Europe/Moscow") // +03:00 — фиксируем зону тестов
    private val now: ZonedDateTime =
        ZonedDateTime.of(LocalDate.of(2026, 12, 13), java.time.LocalTime.NOON, zone)

    private inner class Fixture(dir: File) {
        val conn: Connection = run {
            Class.forName("org.sqlite.JDBC")
            val c = DriverManager.getConnection("jdbc:sqlite::memory:")
            c.autoCommit = true
            c.createStatement().use { s -> MyFitSchemaV01.statements.forEach { s.execute(it) } }
            c
        }
        val gateway = JdbcGateway(conn)
        val exporter = OmhExporter(gateway, dir, zone)
    }

    private fun export(tempDir: File, gatewaySeed: (JdbcGateway) -> Unit, since: LocalDate? = null): ZipFile {
        val f = Fixture(tempDir)
        gatewaySeed(f.gateway)
        val zip = f.exporter.exportZip(since, now)
        assertTrue("файл не создан: ${zip.absolutePath}", zip.isFile)
        return ZipFile(zip)
    }

    private fun read(z: ZipFile, name: String): String =
        z.getInputStream(z.getEntry(name))!!.reader(Charsets.UTF_8).use { it.readText() }

    private fun seedRich(g: JdbcGateway) {
        g.exec(
            "INSERT INTO steps_daily (day, source, steps, distance_m, active_kcal, updated_at) VALUES " +
                "('2026-12-12','sensor',8500,6100.5,320.0,1700000000008)," +
                "('2026-12-13','manual',1200,NULL,NULL,1700000000009)",
        )
        g.exec(
            "INSERT INTO weight_log (id, day, weight_kg, source, created_at) VALUES " +
                "(4,'2026-12-12',78.5,'manual',1700000000007)," +
                "(9,'2026-12-12',78.2,'hc',1700000000107)",
        )
        g.exec(
            "INSERT INTO food_entries (id, day, meal_type, product_ref, product_name, grams, kcal, " +
                "protein_g, fat_g, carb_g, per_100g_snapshot, created_at, deleted_at) VALUES " +
                "(5,'2026-12-12','dinner','usr:11','Моё молоко',250.0,150.0,8.0,8.0,11.75,100,1700000000005,NULL)," +
                "(2,'2026-12-13','snack','off:4600000000008','Молоко 2.5%',200.0,104.0,5.8,5.0,9.4,100,1700000000006,NULL)," +
                "(7,'2026-12-13','snack','off:1','Удалённое',10.0,1.0,0.0,0.0,0.0,100,1700000000106,1700000000199)",
        )
    }

    // ── структура ZIP ───────────────────────────────────────────────────────

    @Test
    fun `zip has fixed entry names and manifest counters`() {
        Fixture(tmp()).let { f ->
            seedRich(f.gateway)
            val file = f.exporter.exportZip(null, now)
            ZipFile(file).use { z ->
                assertEquals(
                    listOf(
                        OmhExporter.ENTRY_MANIFEST,
                        OmhExporter.ENTRY_CSV,
                        OmhExporter.ENTRY_JSONL,
                    ),
                    z.entries().toList().map { it.name },
                )
                val m = JSONObject(read(z, OmhExporter.ENTRY_MANIFEST))
                assertEquals("myfit-omh-export", m.getString("format"))
                assertEquals(1, m.getInt("version"))
                assertTrue(m.getString("exported_at").endsWith("+03:00"))
                assertEquals("2026-12-13", file.name.removePrefix("myfit-omh-export-").removeSuffix(".zip"))
                // 2 шага + 2 веса + (2 записи × 4 КБЖУ; удалённая не считается)
                assertEquals(2, m.getJSONObject("counts").getInt("steps_daily"))
                assertEquals(2, m.getJSONObject("counts").getInt("weight_log"))
                assertEquals(8, m.getJSONObject("counts").getInt("food_entries"))
                assertEquals(12, m.getJSONObject("counts").getInt("measurements_total"))
            }
        }
    }

    // ── CSV: заголовок, порядок колонок, значения ───────────────────────────

    @Test
    fun `csv header profile and row content`() {
        val z = export(tmp(), ::seedRich)
        z.use {
            val lines = read(z, OmhExporter.ENTRY_CSV).trimEnd('\n').lines()
            assertEquals("timestamp_iso,value,unit,source_app,provenance,loinc", lines[0])
            assertEquals(13, lines.size) // заголовок + 12 измерений
            // шаги: timestamp = начало суток дня в зоне теста, LOINC 55423-8
            val steps = lines.first { it.endsWith(",step,myfit,sensor,55423-8") }
            assertEquals("2026-12-12T00:00:00+03:00,8500,step,myfit,sensor,55423-8", steps)
            // вес: timestamp из created_at (1700000000007 = 2023-11-15T01:13:20.007+03:00), LOINC 29463-7
            val weight = lines.first { it.endsWith(",kg,myfit,manual,29463-7") }
            assertEquals("2023-11-15T01:13:20.007+03:00,78.5,kg,myfit,manual,29463-7", weight)
            // kcal-запись приёма пищи: provenance=префикс product_ref, loinc пуст (допустимо профилем)
            assertTrue(lines.contains("2023-11-15T01:13:20.005+03:00,150,kcal,myfit,usr,"))
            // граммы Б/Ж/У: unit g, loinc пуст
            assertTrue(lines.contains("2023-11-15T01:13:20.005+03:00,11.75,g,myfit,usr,"))
            // все timestamp'ы содержат зону (+03:00)
            lines.drop(1).forEach { assertTrue("нет зоны: $it", it.startsWith("20") && it.contains("+03:00")) }
        }
    }

    @Test
    fun `raw dump without dedup - both same-day weights exported`() {
        val z = export(tmp(), ::seedRich)
        z.use {
            val kg = read(z, OmhExporter.ENTRY_CSV).lines().filter { it.endsWith(",kg,myfit,manual,29463-7") || it.endsWith(",kg,myfit,hc,29463-7") }
            assertEquals("dedup нет: обе однодневные записи веса", 2, kg.size)
        }
    }

    @Test
    fun `since filters by day`() {
        val z = export(tmp(), ::seedRich, since = LocalDate.of(2026, 12, 13))
        z.use {
            val lines = read(z, OmhExporter.ENTRY_CSV).trimEnd('\n').lines()
            // 2026-12-13: шаги 1 + food id=2 (4 КБЖУ); вес 2026-12-12 отсечён
            assertEquals(5, lines.size - 1)
            assertTrue(lines.none { it.contains(",kg,") })
            val m = JSONObject(read(z, OmhExporter.ENTRY_MANIFEST))
            assertEquals("2026-12-13", m.getString("since"))
            assertEquals(0, m.getJSONObject("counts").getInt("weight_log"))
        }
    }

    // ── JSONL-дуал ──────────────────────────────────────────────────────────

    @Test
    fun `jsonl dual mirrors csv rows with schema field`() {
        val z = export(tmp(), ::seedRich)
        z.use {
            val csvData = read(z, OmhExporter.ENTRY_CSV).trimEnd('\n').lines().drop(1)
            val jsonLines = read(z, OmhExporter.ENTRY_JSONL).trimEnd('\n').lines()
            assertEquals(csvData.size, jsonLines.size)
            jsonLines.forEachIndexed { i, line ->
                val o = JSONObject(line)
                assertNotNull("нет schema-поля в строке $i", o.opt("schema_id") ?: o.opt("schema"))
                val obj = o.getJSONObject("schema_id")
                assertEquals("omh", obj.getString("namespace"))
                val ts = o.getJSONObject("effective_time_frame").getString("date_time")
                val body = o.getJSONObject("body")
                // тот же timestamp/unit, что в CSV-строке (сравнение по i-й паре)
                val csv = csvData[i]
                assertTrue("ts расходится: $csv vs $ts", csv.startsWith(ts))
                assertTrue(csv.contains("," + body.getString("unit") + ","))
                assertEquals("myfit", o.getString("source_app"))
            }
            // конкретное измерение: шаги sensor первого дня
            val stepsObj = JSONObject(
                jsonLines.first { JSONObject(it).optString("loinc") == "55423-8" &&
                    JSONObject(it).optString("provenance") == "sensor" },
            )
            assertEquals(8500.0, stepsObj.getJSONObject("body").getDouble("value"), 1e-9)
            assertEquals("step", stepsObj.getJSONObject("body").getString("unit"))
        }
    }

    // ── пустые таблицы ──────────────────────────────────────────────────────

    @Test
    fun `empty tables yield valid zip with header-only csv and zero counters`() {
        val z = export(tmp(), gatewaySeed = {})
        z.use {
            assertEquals("timestamp_iso,value,unit,source_app,provenance,loinc", read(z, OmhExporter.ENTRY_CSV).trimEnd('\n'))
            assertEquals("", read(z, OmhExporter.ENTRY_JSONL))
            val m = JSONObject(read(z, OmhExporter.ENTRY_MANIFEST))
            val c = m.getJSONObject("counts")
            for (k in listOf("steps_daily", "weight_log", "food_entries", "measurements_total")) {
                assertEquals("$k != 0", 0, c.getInt(k))
            }
        }
    }

    // ── битые NULL-колонки → graceful-пропуск ───────────────────────────────

    @Test
    fun `broken null columns skip rows gracefully`() {
        val dir = tmp()
        val f = Fixture(dir)
        // Ослабляем NOT NULL/CHECK в копиях таблиц (битые строки в реальную
        // схему не вставить — тестируем устойчивость читателя, а не схему).
        f.gateway.exec("DELETE FROM steps_daily")
        f.gateway.exec("DROP TABLE steps_daily")
        f.gateway.exec(
            "CREATE TABLE steps_daily (day TEXT PRIMARY KEY, source TEXT, steps INTEGER, " +
                "distance_m REAL, active_kcal REAL, updated_at INTEGER)",
        )
        f.gateway.exec(
            "INSERT INTO steps_daily VALUES " +
                "('2026-12-10','sensor',NULL,1,1,1), " +   // steps NULL → пропуск
                "('2026-12-11',NULL,42,1,1,1)",            // source NULL → пустой provenance
        )
        // food: NULL kcal → kcal-строки нет, но КБЖУ-граммы экспортятся
        // (ккал NOT NULL в реальной схеме — ослабляем копию таблицы, как steps выше)
        f.gateway.exec("DELETE FROM food_entries")
        f.gateway.exec("DROP TABLE food_entries")
        f.gateway.exec(
            "CREATE TABLE food_entries (id INTEGER PRIMARY KEY, day TEXT NOT NULL, " +
                "meal_type TEXT, product_ref TEXT, product_name TEXT, grams REAL, kcal REAL, " +
                "protein_g REAL, fat_g REAL, carb_g REAL, per_100g_snapshot INTEGER, " +
                "created_at INTEGER, deleted_at INTEGER, batch_id TEXT)",
        )
        f.gateway.exec(
            "INSERT INTO food_entries (id, day, meal_type, product_ref, product_name, grams, kcal, " +
                "protein_g, fat_g, carb_g, per_100g_snapshot, created_at) VALUES " +
                "(1,'2026-12-11','snack','off:9','Х',10.0,NULL,3.0,1.0,2.0,100,1700000000000)",
        )
        val file = f.exporter.exportZip(null, now)
        ZipFile(file).use { z ->
            val lines = read(z, OmhExporter.ENTRY_CSV).trimEnd('\n').lines()
            // заголовок + шаги 1 + КБЖУ 3 (kcal NULL → строки kcal нет);
            // сутки форматируются с секундами (паттерн HH:mm:ss[.SSS]).
            assertEquals(5, lines.size)
            assertTrue(lines.contains("2026-12-11T00:00:00+03:00,42,step,myfit,,55423-8"))
            assertTrue(lines.none { it.contains(",kcal,") })
            val m = JSONObject(read(z, OmhExporter.ENTRY_MANIFEST))
            assertEquals(1, m.getJSONObject("counts").getInt("steps_daily"))
            assertEquals(3, m.getJSONObject("counts").getInt("food_entries"))
        }
    }

    // ── детерминированность ─────────────────────────────────────────────────

    @Test
    fun `export is deterministic for same inputs`() {
        val f = Fixture(tmp())
        seedRich(f.gateway)
        val a = f.exporter.exportZip(null, now).readBytes()
        val b = f.exporter.exportZip(null, now).readBytes()
        assertTrue("байты ZIP разошлись", a.contentEquals(b))
    }

    @Test
    fun `row order is stable across insertion order`() {
        // тот же набор, вставленный в другом порядке, даёт тот же CSV
        val f1 = Fixture(tmp()); seedRich(f1.gateway)
        val f2 = Fixture(tmp())
        f2.gateway.exec(
            "INSERT INTO food_entries (id, day, meal_type, product_ref, product_name, grams, kcal, " +
                "protein_g, fat_g, carb_g, per_100g_snapshot, created_at, deleted_at) VALUES " +
                "(2,'2026-12-13','snack','off:4600000000008','Молоко 2.5%',200.0,104.0,5.8,5.0,9.4,100,1700000000006,NULL)",
        )
        f2.gateway.exec(
            "INSERT INTO weight_log (id, day, weight_kg, source, created_at) VALUES " +
                "(9,'2026-12-12',78.2,'hc',1700000000107)," +
                "(4,'2026-12-12',78.5,'manual',1700000000007)",
        )
        f2.gateway.exec(
            "INSERT INTO steps_daily (day, source, steps, distance_m, active_kcal, updated_at) VALUES " +
                "('2026-12-13','manual',1200,NULL,NULL,1700000000009)," +
                "('2026-12-12','sensor',8500,6100.5,320.0,1700000000008)",
        )
        f2.gateway.exec(
            "INSERT INTO food_entries (id, day, meal_type, product_ref, product_name, grams, kcal, " +
                "protein_g, fat_g, carb_g, per_100g_snapshot, created_at, deleted_at) VALUES " +
                "(5,'2026-12-12','dinner','usr:11','Моё молоко',250.0,150.0,8.0,8.0,11.75,100,1700000000005,NULL)," +
                "(7,'2026-12-13','snack','off:1','Удалённое',10.0,1.0,0.0,0.0,0.0,100,1700000000106,1700000000199)",
        )
        val csv1 = ZipFile(f1.exporter.exportZip(null, now)).use { read(it, OmhExporter.ENTRY_CSV) }
        val csv2 = ZipFile(f2.exporter.exportZip(null, now)).use { read(it, OmhExporter.ENTRY_CSV) }
        assertEquals(csv1, csv2)
    }

    // ── мягкое удаление ─────────────────────────────────────────────────────

    @Test
    fun `soft-deleted food entries are not exported`() {
        val z = export(tmp(), ::seedRich)
        z.use {
            assertTrue(!read(z, OmhExporter.ENTRY_CSV).contains("Удалённое"))
            // единственный kcal с id=7 (1.0 → "1") отсутствует
            assertTrue(read(z, OmhExporter.ENTRY_CSV).lines().none { it.startsWith("2023-11-15T01:13:20.106+03:00,1,kcal") })
        }
    }

    private fun tmp(): File =
        File(System.getProperty("java.io.tmpdir"), "omh-test-${System.nanoTime()}").apply { mkdirs() }
}
