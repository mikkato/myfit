package ru.myfit.reports

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.sql.DriverManager

/**
 * Схема reports на реальном SQLite (SchemaV01-паттерн донора): ensureSchema
 * дважды идемпотентен, CHECK по каталогу типов, CRUD-цикл репозитория (A-3).
 */
class ReportsSchemaTest {

    private fun gateway(): Pair<java.sql.Connection, JdbcGateway> = TestDb.gateway()

    @Test
    fun `ensureSchema creates table and index twice idempotent`() {
        val (connection, gateway) = gateway()
        connection.use {
            val repository = ReportsRepository(gateway)
            repository.ensureSchema()
            repository.ensureSchema()
            val objects = it.createStatement().use { s ->
                s.executeQuery("SELECT name, type FROM sqlite_master WHERE name LIKE '%reports%'")
                    .let { rs -> buildSet { while (rs.next()) add(rs.getString(1) to rs.getString(2)) } }
            }
            assertTrue("нет таблицы reports: $objects", objects.contains("reports" to "table"))
            assertTrue("нет индекса: $objects", objects.contains("idx_reports_created" to "index"))
            val columns = it.createStatement().use { s ->
                s.executeQuery("PRAGMA table_info(reports)").let { rs ->
                    buildList { while (rs.next()) add(rs.getString("name")) }
                }
            }
            assertEquals(
                listOf("id", "type", "period_start", "period_end", "created_at", "title", "dry", "md"),
                columns,
            )
        }
    }

    @Test
    fun `type check constraint rejects unknown report type`() {
        val (connection, gateway) = gateway()
        connection.use {
            ReportsRepository(gateway).ensureSchema()
            val failed = runCatching {
                gateway.exec(
                    "INSERT INTO reports(type, period_start, period_end, created_at, title, md) " +
                        "VALUES ('weekly','2026-12-07','2026-12-13',1,'т','м')",
                )
            }.isFailure
            assertTrue("CHECK type не сработал", failed)
        }
    }

    @Test
    fun `save get history updateMd delete cycle`() {
        val (connection, gateway) = gateway()
        connection.use {
            val repository = ReportsRepository(gateway)
            val id = repository.save(
                SavedReport(
                    type = "weekly_progress",
                    periodStart = "2026-12-07",
                    periodEnd = "2026-12-13",
                    createdAt = 1_000L,
                    title = "Неделя",
                    dry = true,
                    md = "# Неделя\n",
                ),
            )
            assertTrue("save не вернул id", id > 0)

            val stored = repository.get(id)!!
            assertEquals("weekly_progress", stored.type)
            assertEquals("Неделя", stored.title)
            assertTrue("dry не сохранился", stored.dry)
            assertEquals("# Неделя\n", stored.md)

            repository.updateMd(id, "# Обновлённый\n")
            assertEquals("# Обновлённый\n", repository.get(id)!!.md)

            val history = repository.history()
            assertEquals(1, history.size)
            assertEquals(id, history.first().id)
            assertTrue("dry в истории не поднят", history.first().dry)

            repository.delete(id)
            assertNull(repository.get(id))
            assertTrue(repository.history().isEmpty())
        }
    }

    @Test
    fun `history orders newest first and honors limit`() {
        val (connection, gateway) = gateway()
        connection.use {
            val repository = ReportsRepository(gateway)
            (1..3).forEach { n ->
                repository.save(
                    SavedReport("custom_range", "2026-11-01", "2026-11-30", n * 100L, "отчёт $n", false, "md$n"),
                )
            }
            val page = repository.history(limit = 2)
            assertEquals(2, page.size)
            assertEquals("отчёт 3", page.first().title)
            assertEquals("отчёт 2", page[1].title)
        }
    }

    @Test
    fun `catalog ids match schema check and byId round-trip`() {
        val expected = setOf(
            "weekly_progress", "monthly_nutrition", "weight_composition",
            "sleep_recovery", "activity_steps", "goal_progress", "custom_range",
        )
        assertEquals(expected, ReportTypeId.entries.map { it.id }.toSet())
        expected.forEach { assertEquals(it, ReportTypeId.byId(it)?.id) }
        assertNull(ReportTypeId.byId("weekly"))
        assertEquals(7, ReportTypeId.entries.size)
        assertEquals(8000, ReportCatalog.DEFAULT_STEP_GOAL)
        assertEquals(300, ReportCatalog.MAX_CUSTOM_PROMPT_CHARS)
    }
}
