package ru.myfit.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.sql.Connection
import java.sql.DriverManager

/**
 * BackupExportImport (ТЗ §9.1.5/A-M1, §10) на реальном SQLite: экспорт всего
 * дневника+справочников в один версионный JSON; round-trip «чистая БД после
 * импорта == снимок до»; идемпотентность повторного импорта (INSERT OR REPLACE
 * по PK); секретные llm_endpoints/mcp_servers в файле отсутствуют; русские
 * сообщения валидации format/version.
 */
class BackupExportImportTest {

    private fun freshDb(): Pair<Connection, JdbcGateway> {
        Class.forName("org.sqlite.JDBC")
        val c = DriverManager.getConnection("jdbc:sqlite::memory:")
        c.autoCommit = true
        c.createStatement().use { s -> MyFitSchemaV01.statements.forEach { s.execute(it) } }
        return c to JdbcGateway(c)
    }

    /** Наполняет БД по всем экспортным таблицам + секретным (их быть не должно в выводе). */
    private fun seed(g: JdbcGateway) {
        g.exec(
            """
            INSERT INTO profiles (id, sex, birth_date, height_cm, body_fat_pct, activity,
                                  formula, goal, kcal_delta_pct, updated_at)
            VALUES (1,'f','1990-05-12',182.0,18.5,'light','auto','loss',-15,1700000000000)
            """.trimIndent(),
        )
        g.exec(
            """
            INSERT INTO products (id, gtin, source, external_id, name, brand, kcal_100g,
                                  protein_100g, fat_100g, carb_100g, nutrition_per, fetched_at)
            VALUES (7,'4600000000008','off','4600000000008','Молоко 2.5%','Домик',52.0,2.9,2.5,4.7,'100g',1700000000001),
                   (3,null,'dump','D-3','Хлебцы ржаные',NULL,367.0,10.1,1.7,73.0,'100g',1700000000002)
            """.trimIndent(),
        )
        g.exec(
            """
            INSERT INTO user_products (id, gtin, name, brand, kcal_100g, protein_100g, fat_100g,
                                       carb_100g, nutrition_per, off_push_status, portion_unit,
                                       portion_g, created_at, updated_at)
            VALUES (11,'4600000000008','Моё молоко любимое','МойБренд',60.0,3.2,3.2,4.7,'100g',
                    'pending','стакан',250.0,1700000000003,1700000000004)
            """.trimIndent(),
        )
        g.exec(
            """
            INSERT INTO food_entries (id, day, meal_type, product_ref, product_name, grams, kcal,
                                      protein_g, fat_g, carb_g, per_100g_snapshot, created_at, batch_id)
            VALUES (5,'2026-12-12','dinner','usr:11','Моё молоко любимое',250.0,150.0,8.0,8.0,11.75,
                    100,1700000000005,'b-1'),
                   (2,'2026-12-13','snack','off:4600000000008','Молоко 2.5%',200.0,104.0,5.8,5.0,9.4,
                    100,1700000000006,NULL)
            """.trimIndent(),
        )
        g.exec(
            """
            INSERT INTO weight_log (id, day, weight_kg, source, created_at)
            VALUES (4,'2026-12-12',78.5,'manual',1700000000007)
            """.trimIndent(),
        )
        g.exec(
            "INSERT INTO steps_daily (day, source, steps, distance_m, active_kcal, updated_at) " +
                "VALUES ('2026-12-12','sensor',8500,6100.5,320.0,1700000000008)",
        )
        g.exec(
            "INSERT INTO water_log (day, ml, updated_at) VALUES ('2026-12-12',750,1700000000011)",
        )
        g.exec(
            "INSERT INTO sleep_daily (day, duration_min, deep_min, light_min, rem_min, awake_min, " +
                "bed_time, wake_time, source) " +
                "VALUES ('2026-12-12',452,96,268,72,16,'23:14','07:06','huawei')",
        )
        g.exec(
            "INSERT INTO vitals_daily (day, resting_hr, hrv_ms, spo2_avg, body_fat_pct, vo2max, " +
                "height_cm, source) VALUES ('2026-12-12',58,62.5,97.0,null,null,null,'huawei')",
        )
        g.exec(
            "INSERT INTO norms_daily (day, bmr, kfa, target_kcal, protein_g, fat_g, carb_g) " +
                "VALUES ('2026-12-12',1654.0,1.55,2179.0,163.4,72.6,217.9)",
        )
        g.exec(
            "INSERT INTO mf_reminders (kind, enabled, time_local) VALUES " +
                "('dinner',1,'21:30'),('weighing',0,'08:00')",
        )
        // Секретные таблицы (ТЗ §10): заполняем «маркерами» — их не должно
        // появиться в экспортном файле.
        g.exec(
            "INSERT INTO llm_endpoints (id, base_url, api_key_cipher, model, context_window, created_at) " +
                "VALUES (1,'https://example.invalid','ШИФР-НЕ-НАРУЖУ','gpt',128000,1700000000009)",
        )
        g.exec(
            "INSERT INTO mcp_servers (id, name, url, token_cipher, updated_at) " +
                "VALUES (1,'ВкусВилл','https://mcp.invalid','ТОКЕН-НЕ-НАРУЖУ',1700000000010)",
        )
    }

    @Test
    fun `round trip into clean db reproduces identical snapshot`() {
        val (c1, g1) = freshDb()
        seed(g1)
        val json = BackupExportImport.exportJson(g1, nowMs = 1700000000099L)
        val (_, g2) = freshDb()
        val counts = BackupExportImport.import(g2, json)
        assertEquals(
            BackupExportImport.snapshotCanonical(g1),
            BackupExportImport.snapshotCanonical(g2),
        )
        // счётчики по таблицам соответствуют сидам
        assertEquals(mapOf(
            "profiles" to 1, "products" to 2, "user_products" to 1, "food_entries" to 2,
            "weight_log" to 1, "steps_daily" to 1, "water_log" to 1, "sleep_daily" to 1,
            "vitals_daily" to 1, "norms_daily" to 1, "mf_reminders" to 2,
        ), counts.perTable)
        assertEquals(14, counts.total)
        c1.close()
    }

    @Test
    fun `reimport of same file is idempotent`() {
        val (c1, g1) = freshDb()
        seed(g1)
        val json = BackupExportImport.exportJson(g1)
        val (_, g2) = freshDb()
        BackupExportImport.import(g2, json)
        val afterFirst = BackupExportImport.snapshotCanonical(g2)
        BackupExportImport.import(g2, json) // повтор — не дублирует
        assertEquals(afterFirst, BackupExportImport.snapshotCanonical(g2))
        c1.close()
    }

    @Test
    fun `export contains no secret tables or columns`() {
        val (c1, g1) = freshDb()
        seed(g1)
        val json = BackupExportImport.exportJson(g1)
        for (needle in listOf("llm_endpoints", "mcp_servers", "api_key_cipher", "token_cipher")) {
            assertTrue("в экспорте попал секретный фрагмент: $needle", !json.contains(needle))
        }
        assertTrue(!json.contains("ШИФР-НЕ-НАРУЖУ"))
        assertTrue(!json.contains("ТОКЕН-НЕ-НАРУЖУ"))
        // экспорт остаётся валидным JSON нужной версии
        val root = org.json.JSONObject(json)
        assertEquals("myfit-backup", root.getString("format"))
        assertEquals(1, root.getInt("version"))
        assertTrue(root.has("exported_at"))
        c1.close()
    }

    @Test
    fun `export envelope has all table sections`() {
        val (c1, g1) = freshDb()
        val root = org.json.JSONObject(BackupExportImport.exportJson(g1))
        for ((table, _) in BackupExportImport.TABLES) {
            assertTrue("нет секции $table", root.has(table))
            assertEquals("пустая БД даёт пустые секции", 0, root.getJSONArray(table).length())
        }
        c1.close()
    }

    @Test
    fun `import rejects foreign format`() {
        val (_, g) = freshDb()
        val e = runCatching {
            BackupExportImport.import(g, """{"format":"other-app","version":1}""")
        }.exceptionOrNull()
        assertTrue(e is BackupExportImport.BackupFormatException)
        assertTrue(e!!.message!!.startsWith("Это не резервная копия MyFit"))
    }

    @Test
    fun `import rejects unsupported version`() {
        val (_, g) = freshDb()
        val e = runCatching {
            BackupExportImport.import(g, """{"format":"myfit-backup","version":2}""")
        }.exceptionOrNull()
        assertTrue(e is BackupExportImport.BackupFormatException)
        assertTrue(e!!.message!!.contains("версии"))
    }

    @Test
    fun `import rejects broken json`() {
        val (_, g) = freshDb()
        val e = runCatching { BackupExportImport.import(g, "{это не json") }
            .exceptionOrNull()
        assertTrue(e is BackupExportImport.BackupFormatException)
        assertTrue(e!!.message!!.contains("повреждён"))
    }

    @Test
    fun `snapshot does not depend on insertion order`() {
        // канон = порядок по PK: вставленные в разном порядке одинаковые данные
        // дают идентичный снимок (стабильный порядок ключей тоже покрыт здесь —
        // снимок побайтовый).
        val (ca, ga) = freshDb()
        val (cb, gb) = freshDb()
        ga.exec("INSERT INTO norms_daily(day,bmr,kfa,target_kcal) VALUES('2026-12-10',1.0,1.0,2.0)")
        ga.exec("INSERT INTO norms_daily(day,bmr,kfa,target_kcal) VALUES('2026-12-11',3.0,1.0,4.0)")
        gb.exec("INSERT INTO norms_daily(day,bmr,kfa,target_kcal) VALUES('2026-12-11',3.0,1.0,4.0)")
        gb.exec("INSERT INTO norms_daily(day,bmr,kfa,target_kcal) VALUES('2026-12-10',1.0,1.0,2.0)")
        assertEquals(BackupExportImport.snapshotCanonical(ga), BackupExportImport.snapshotCanonical(gb))
        ca.close()
        cb.close()
    }
}
