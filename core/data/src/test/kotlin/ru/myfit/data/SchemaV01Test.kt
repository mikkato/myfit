package ru.myfit.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.sql.Connection
import java.sql.DriverManager

/**
 * Схема MyFitSchemaV01 на реальном SQLite (sqlite-jdbc) — паттерн донора
 * RagMigrationV10Test: Android-путь (MyFitDb.onCreate) и этот тест исполняют
 * ОДИН И ТОТ ЖЕ SQL, поэтому проверка защищает регресс схемы (ТЗ §11.2/§15).
 */
class SchemaV01Test {

    private fun open(): Connection {
        Class.forName("org.sqlite.JDBC")
        val c = DriverManager.getConnection("jdbc:sqlite::memory:")
        c.autoCommit = true
        return c
    }

    private fun applyAll(c: Connection) {
        c.createStatement().use { s ->
            MyFitSchemaV01.statements.forEach { s.execute(it) }
        }
    }

    private fun tableNames(c: Connection): Set<String> =
        c.createStatement().use { s ->
            s.executeQuery(
                "SELECT name FROM sqlite_master WHERE type IN ('table','view')"
            ).let { rs ->
                buildSet {
                    while (rs.next()) add(rs.getString(1))
                }
            }
        }

    private fun objectNames(c: Connection, type: String): Set<String> =
        c.createStatement().use { s ->
            s.executeQuery("SELECT name FROM sqlite_master WHERE type = '$type'").let { rs ->
                buildSet {
                    while (rs.next()) add(rs.getString(1))
                }
            }
        }

    @Test
    fun `all spec tables are created`() {
        open().use { c ->
            applyAll(c)
            val tables = tableNames(c)
            val expected = setOf(
                "products", "products_fts", "user_products", "product_sources",
                "off_cache", "food_entries", "steps_daily", "weight_log",
                "body_photos",
                "profiles", "norms_daily", "mcp_servers", "llm_endpoints",
                "write_queue", "ai_messages", "step_counter_state",
                "scan_miss_queue", "mf_reminders",
                "sleep_daily", "vitals_daily", // M4.5 (DATA-SOURCES §4.2)
                "water_log", // V3 (13.12): вода за сутки (Дашборд Дневника)
                "ai_usage", // V4 (13.12): учёт токенов ИИ (research token-budget §7.2)
            )
            val missing = expected - tables
            assertTrue("нет таблиц: $missing", missing.isEmpty())
        }
    }

    @Test
    fun `indexes and fts triggers are created`() {
        open().use { c ->
            applyAll(c)
            val indexes = objectNames(c, "index")
            assertTrue(indexes.contains("idx_products_source"))
            assertTrue(indexes.contains("idx_user_products_gtin"))
            assertTrue(indexes.contains("idx_entries_day"))
            assertTrue(indexes.contains("idx_entries_product"))
            assertTrue(indexes.contains("idx_entries_batch"))
            // V4 (13.12): индекс периода учёта ИИ (research token-budget §7.2).
            assertTrue(indexes.contains("idx_ai_usage_period"))
            val triggers = objectNames(c, "trigger")
            assertEquals(
                setOf("products_fts_ai", "products_fts_ad", "products_fts_au"),
                triggers,
            )
        }
    }

    @Test
    fun `schema re_run is idempotent`() {
        open().use { c ->
            applyAll(c)
            // Пользовательские данные до второго прогона (эмуляция onUpgrade
            // поверх V01): строки обязаны выжить — DDL не destructive.
            c.createStatement().use { s ->
                s.execute(
                    "INSERT INTO products(gtin, source, name, kcal_100g, fetched_at) " +
                        "VALUES ('4600000000008','off','Сгущёнка',328,1)"
                )
                s.execute(
                    "INSERT INTO scan_miss_queue(code, gtin_norm, scanned_at) VALUES ('4600000000009','4600000000009',1)"
                )
            }
            applyAll(c)
            val after = objectNames(c, "trigger")
            assertEquals(3, after.size)
            val survivors = c.createStatement().use { s ->
                s.executeQuery(
                    "SELECT (SELECT COUNT(*) FROM products WHERE gtin='4600000000008') + " +
                        "(SELECT COUNT(*) FROM scan_miss_queue WHERE code='4600000000009')"
                ).let { it.next(); it.getInt(1) }
            }
            assertEquals("строки пропали при повторном прогоне DDL", 2, survivors)
        }
    }

    @Test
    fun `column sets stable after second full pass`() {
        // Состав колонок всех таблиц после двойного прогона identical —
        // доказательство, что второй прогон не пересоздаёт/не портит таблицы.
        fun snapshot(conn: Connection): Map<String, List<String>> =
            conn.createStatement().use { s ->
                val tables = buildList {
                    val rs = s.executeQuery(
                        "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%'"
                    )
                    while (rs.next()) add(rs.getString(1))
                }
                tables.associateWith { t ->
                    s.executeQuery("PRAGMA table_info(\"$t\")").let { rs ->
                        buildList { while (rs.next()) add(rs.getString("name")) }
                    }
                }
            }
        open().use { c ->
            applyAll(c)
            val first = snapshot(c)
            applyAll(c)
            val second = snapshot(c)
            assertEquals(first.keys, second.keys)
            first.forEach { (table, cols) ->
                assertEquals("колонки $table поехали после 2-го прогона", cols, second[table])
            }
            // sanity: ожидаемые новые объекты на месте
            assertTrue(first.containsKey("scan_miss_queue"))
            assertTrue(first.containsKey("mf_reminders"))
            // M4.5: контракты колонок sleep_daily/vitals_daily на месте
            assertTrue(first.getValue("sleep_daily") == listOf(
                "day", "duration_min", "deep_min", "light_min", "rem_min",
                "awake_min", "bed_time", "wake_time", "source",
            ))
            assertTrue(first.getValue("vitals_daily") == listOf(
                "day", "resting_hr", "hrv_ms", "spo2_avg", "body_fat_pct",
                "vo2max", "height_cm", "source",
            ))
            assertTrue(first.getValue("body_photos").contains("prompt_ver"))
            // анкета владельца (v1.2, 13.12) — колонки profiles на месте
            assertTrue(first.getValue("profiles").containsAll(listOf(
                "activity_type", "typical_meals", "meal_freq", "snack_habit",
                "water_cups", "sleep_hours", "alcohol", "smoking", "diet_style",
                "food_dislikes", "cooking_style",
            )))
        }
    }

    @Test
    fun `fts4 sync triggers follow products`() {
        open().use { c ->
            applyAll(c)
            c.createStatement().use { s ->
                s.execute(
                    "INSERT INTO products(gtin, source, name, kcal_100g, fetched_at) " +
                        "VALUES ('4600000000000','off','Творог 5%',121,1)"
                )
            }
            fun ftsCount(term: String): Int = c.createStatement().use { s ->
                // NB: unicode61 фолдит регистр только в ASCII — кириллицу ищем
                // токеном ровно как проиндексировано ('Творог'/'Творог 9%').
                s.executeQuery("SELECT count(*) FROM products_fts WHERE products_fts MATCH '$term'").let {
                    it.next(); it.getInt(1)
                }
            }
            assertEquals(1, ftsCount("Творог"))
            c.createStatement().use { s ->
                s.execute("UPDATE products SET name='Творог 9%' WHERE gtin='4600000000000'")
            }
            // После UPDATE индекс указывает на новое имя, старый токен живёт до удаления.
            assertEquals(1, ftsCount("Творог"))
            c.createStatement().use { s ->
                s.execute("DELETE FROM products WHERE gtin='4600000000000'")
            }
            assertEquals(0, ftsCount("Творог"))
        }
    }

    @Test
    fun `check constraints reject bad rows`() {
        open().use { c ->
            applyAll(c)
            // meal_type вне CHECK
            runCatching {
                c.createStatement().use { s ->
                    s.execute(
                        "INSERT INTO food_entries(day, meal_type, product_ref, product_name, grams, " +
                            "kcal, protein_g, fat_g, carb_g, per_100g_snapshot, created_at) " +
                            "VALUES ('2026-12-13','brunch','usr:1','X',100,100,1,1,1,100,1)"
                    )
                }
            }.onSuccess { error("CHECK meal_type не сработал") }
            // grams <= 0
            runCatching {
                c.createStatement().use { s ->
                    s.execute(
                        "INSERT INTO food_entries(day, meal_type, product_ref, product_name, grams, " +
                            "kcal, protein_g, fat_g, carb_g, per_100g_snapshot, created_at) " +
                            "VALUES ('2026-12-13','lunch','usr:1','X',0,100,1,1,1,100,1)"
                    )
                }
            }.onSuccess { error("CHECK grams>0 не сработал") }
            // profiles не-синглтон
            runCatching {
                c.createStatement().use { s ->
                    s.execute(
                        "INSERT INTO profiles(id, sex, birth_date, height_cm, activity, updated_at) " +
                            "VALUES (2,'m','2000-01-01',180,'a17',1)"
                    )
                }
            }.onSuccess { error("CHECK id=1 не сработал") }
        }
    }

    @Test
    fun `profiles has training and body_composition columns per spec 4_8 rev 13_12`() {
        open().use { c ->
            applyAll(c)
            val cols = c.createStatement().use { s ->
                s.executeQuery("PRAGMA table_info(profiles)").let { rs ->
                    buildSet { while (rs.next()) add(rs.getString("name")) }
                }
            }
            val expected = setOf(
                "body_fat_pct", "neck_cm", "waist_cm", "hip_cm",
                "train_experience", "train_goal", "equipment",
                "train_days_pref", "health_notes", "problem_zones",
            )
            val missing = expected - cols
            assertTrue("нет колонок profiles: $missing", missing.isEmpty())

            // DEFAULT 'auto' без явного указания formula.
            c.createStatement().use { s ->
                s.execute(
                    "INSERT INTO profiles(id, sex, birth_date, height_cm, activity, updated_at) " +
                        "VALUES (1,'m','1996-01-01',180,'a17',1)"
                )
            }
            val formula = c.createStatement().use { s ->
                s.executeQuery("SELECT formula FROM profiles WHERE id=1").let {
                    it.next(); it.getString(1)
                }
            }
            assertEquals("auto", formula)

            // CHECK formula IN ('auto','msj','hb','katch'): легаси-значение 'mifflin' недопустимо.
            runCatching {
                c.createStatement().use { s ->
                    s.execute("UPDATE profiles SET formula='mifflin' WHERE id=1")
                }
            }.onSuccess { error("CHECK formula не сработал") }
            // katch — допустим.
            c.createStatement().use { s ->
                s.execute("UPDATE profiles SET formula='katch', body_fat_pct=20.0 WHERE id=1")
            }
        }
    }

    @Test
    fun `body_photos created unique kind taken_at and idempotent rerun`() {
        open().use { c ->
            applyAll(c)
            assertTrue(tableNames(c).contains("body_photos"))
            // v1.1 cut-лист: kind CHECK ('front','back'), est_* колонок больше нет,
            // prompt_ver есть.
            val cols = c.createStatement().use { s ->
                s.executeQuery("PRAGMA table_info(body_photos)").let { rs ->
                    buildSet { while (rs.next()) add(rs.getString("name")) }
                }
            }
            assertTrue(cols.contains("prompt_ver"))
            assertTrue(!cols.contains("est_somatype"))
            assertTrue(!cols.contains("est_measurements_json"))
            c.createStatement().use { s ->
                s.execute(
                    "INSERT INTO body_photos(kind, photo_path, taken_at) " +
                        "VALUES ('front','/f/front.jpg',100)"
                )
            }
            runCatching {
                c.createStatement().use { s ->
                    s.execute(
                        "INSERT INTO body_photos(kind, photo_path, taken_at) " +
                            "VALUES ('front','/f/front2.jpg',100)"
                    )
                }
            }.onSuccess { error("UNIQUE(kind, taken_at) не сработал") }
            runCatching {
                c.createStatement().use { s ->
                    s.execute(
                        "INSERT INTO body_photos(kind, photo_path, taken_at) " +
                            "VALUES ('face','/f/face.jpg',200)"
                    )
                }
            }.onSuccess { error("CHECK kind (face вырезан) не сработал") }
            // Идемпотентность без destructive-пересоздания: повтор всего
            // statements-листа не бросает, вставленная строка ВЫЖИВАЕТ.
            c.createStatement().use { s ->
                MyFitSchemaV01.statements.forEach { s.execute(it) }
            }
            val n = c.createStatement().use { s ->
                s.executeQuery("SELECT COUNT(*) FROM body_photos").let { it.next(); it.getInt(1) }
            }
            assertEquals(1, n)
        }
    }

    @Test
    fun `v1_1 columns per task 0`() {
        open().use { c ->
            applyAll(c)
            fun cols(table: String): Set<String> = c.createStatement().use { s ->
                s.executeQuery("PRAGMA table_info($table)").let { rs ->
                    buildSet { while (rs.next()) add(rs.getString("name")) }
                }
            }
            assertTrue("food_entries.batch_id", cols("food_entries").contains("batch_id"))
            assertTrue("user_products.portion_unit", cols("user_products").contains("portion_unit"))
            assertTrue("user_products.portion_g", cols("user_products").contains("portion_g"))
            val p = cols("profiles")
            assertTrue("profiles.bf_source", p.contains("bf_source"))
            assertTrue("profiles.goal_weight_kg", p.contains("goal_weight_kg"))

            // bf_source: DEFAULT 'manual', CHECK ('manual','photo')
            c.createStatement().use { s ->
                s.execute(
                    "INSERT INTO profiles(id, sex, birth_date, height_cm, activity, updated_at) " +
                        "VALUES (1,'m','1996-01-01',180,'a17',1)"
                )
            }
            val bf = c.createStatement().use { s ->
                s.executeQuery("SELECT bf_source, goal_weight_kg FROM profiles WHERE id=1").let {
                    it.next(); it.getString(1) to it.getObject(2)
                }
            }
            assertEquals("manual", bf.first)
            assertEquals(null, bf.second)
            runCatching {
                c.createStatement().use { s -> s.execute("UPDATE profiles SET bf_source='llm' WHERE id=1") }
            }.onSuccess { error("CHECK bf_source не сработал") }
            c.createStatement().use { s ->
                s.execute("UPDATE profiles SET bf_source='photo', goal_weight_kg=78.5 WHERE id=1")
            }

            // scan_miss_queue: PRIMARY KEY code, filled DEFAULT 0
            c.createStatement().use { s ->
                s.execute("INSERT INTO scan_miss_queue(code, gtin_norm, scanned_at) VALUES ('4600000000007','4600000000007',1)")
            }
            val filled = c.createStatement().use { s ->
                s.executeQuery("SELECT filled FROM scan_miss_queue").let { it.next(); it.getInt(1) }
            }
            assertEquals(0, filled)
            runCatching {
                c.createStatement().use { s ->
                    s.execute("INSERT INTO scan_miss_queue(code, scanned_at) VALUES ('4600000000007',2)")
                }
            }.onSuccess { error("PRIMARY KEY scan_miss_queue.code не сработал") }

            // mf_reminders: PRIMARY KEY kind, enabled NOT NULL
            c.createStatement().use { s ->
                s.execute("INSERT INTO mf_reminders(kind, enabled, time_local) VALUES ('dinner_log',1,'21:30')")
            }
            runCatching {
                c.createStatement().use { s ->
                    s.execute("INSERT INTO mf_reminders(kind, enabled) VALUES ('dinner_log',0)")
                }
            }.onSuccess { error("PRIMARY KEY mf_reminders.kind не сработал") }
            runCatching {
                c.createStatement().use { s ->
                    s.execute("INSERT INTO mf_reminders(kind) VALUES ('weigh_in')")
                }
            }.onSuccess { error("NOT NULL mf_reminders.enabled не сработал") }
        }
    }

    @Test
    fun `partial unique index on user_products gtin allows nulls`() {
        open().use { c ->
            applyAll(c)
            c.createStatement().use { s ->
                s.execute(
                    "INSERT INTO user_products(name, kcal_100g, created_at, updated_at) " +
                        "VALUES ('Без штрихкода А',100,1,1)"
                )
                s.execute(
                    "INSERT INTO user_products(name, kcal_100g, created_at, updated_at) " +
                        "VALUES ('Без штрихкода Б',200,1,1)"
                )
            }
            // А вот дубль непустого gtin обязан упасть.
            runCatching {
                c.createStatement().use { s ->
                    s.execute(
                        "INSERT INTO user_products(gtin, name, kcal_100g, created_at, updated_at) " +
                            "VALUES ('4600000000000','А',100,1,1)"
                    )
                    s.execute(
                        "INSERT INTO user_products(gtin, name, kcal_100g, created_at, updated_at) " +
                            "VALUES ('4600000000000','Б',100,1,1)"
                    )
                }
            }.onSuccess { error("частичный UNIQUE по gtin не сработал") }
        }
    }
}
