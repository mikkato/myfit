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
            val triggers = objectNames(c, "trigger")
            assertEquals(
                setOf("products_fts_ai", "products_fts_ad", "products_fts_au"),
                triggers,
            )
        }
    }

    @Test
    fun `schema re-run is idempotent`() {
        open().use { c ->
            applyAll(c)
            // Повторный прогон того же набора (эмуляция onUpgrade поверх V01)
            // не должен бросать и не должен плодить сущности.
            applyAll(c)
            val after = objectNames(c, "trigger")
            assertEquals(3, after.size)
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
    fun `profiles has training and body-composition columns per spec 4_8 rev 13_12`() {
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
            // kind CHECK + UNIQUE(kind, taken_at).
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
                            "VALUES ('side','/f/side.jpg',200)"
                    )
                }
            }.onSuccess { error("CHECK kind не сработал") }
            // Идемпотентность: повтор DDL body_photos не бросает и не дублирует строки.
            c.createStatement().use { s ->
                MyFitSchemaV01.statements
                    .filter { it.contains("body_photos") }
                    .forEach { s.execute(it) }
            }
            val n = c.createStatement().use { s ->
                s.executeQuery("SELECT COUNT(*) FROM body_photos").let { it.next(); it.getInt(1) }
            }
            assertEquals(1, n)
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
