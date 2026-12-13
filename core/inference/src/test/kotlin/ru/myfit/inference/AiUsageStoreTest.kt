package ru.myfit.inference

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.sql.Connection

/**
 * AiUsageStore на реальном SQLite (sqlite-jdbc) поверх того же MyFitSchemaV01,
 * что исполняет MyFitDb.onCreate (паттерн WaterRepositoryTest/JdbcSqlGateway):
 * запись строки, SUM по периоду, изоляция периодов, детализация по origin.
 */
class AiUsageStoreTest {

    private class Fixture {
        val conn: Connection = openSchemaV01Connection()
        val store = AiUsageStore(JdbcSqlGateway(conn), nowMs = { 1_765_000_000_000L })

        fun insert(
            period: String,
            prompt: Long,
            completion: Long,
            origin: String = AiOrigin.CHAT,
            estimated: Boolean = false,
        ) = store.record(
            ts = 1_765_000_000_000L,
            periodKey = period,
            endpointId = 7L,
            promptTokens = prompt,
            completionTokens = completion,
            requestBytes = 100,
            responseBytes = 50,
            promptEstimated = estimated,
            completionEstimated = estimated,
            origin = origin,
        )
    }

    @Test
    fun `пустой период даёт ноль`() {
        val f = Fixture()
        assertEquals(0L, f.store.usedInPeriod("2026-12"))
    }

    @Test
    fun `usedInPeriod суммирует prompt и completion`() {
        val f = Fixture()
        f.insert("2026-12", prompt = 100, completion = 40)
        f.insert("2026-12", prompt = 200, completion = 60)
        assertEquals(400L, f.store.usedInPeriod("2026-12"))
    }

    @Test
    fun `периоды изолированы`() {
        val f = Fixture()
        f.insert("2026-12", prompt = 100, completion = 0)
        f.insert("2027-01", prompt = 500, completion = 0)
        assertEquals(100L, f.store.usedInPeriod("2026-12"))
        assertEquals(500L, f.store.usedInPeriod("2027-01"))
    }

    @Test
    fun `periodSumByOrigin разбивает по источникам`() {
        val f = Fixture()
        f.insert("2026-12", prompt = 100, completion = 0, origin = AiOrigin.CHAT)
        f.insert("2026-12", prompt = 30, completion = 0, origin = AiOrigin.PROBE)
        f.insert("2026-12", prompt = 20, completion = 10, origin = AiOrigin.MEAL_PLAN)
        f.insert("2027-01", prompt = 999, completion = 0, origin = AiOrigin.CHAT)
        val byOrigin = f.store.periodSumByOrigin("2026-12")
        assertEquals(
            mapOf(
                AiOrigin.CHAT to 100L,
                AiOrigin.PROBE to 30L,
                AiOrigin.MEAL_PLAN to 30L,
            ),
            byOrigin,
        )
    }

    @Test
    fun `строка хранит байты флаги оценки и endpoint`() {
        val f = Fixture()
        f.insert("2026-12", prompt = 10, completion = 5, origin = AiOrigin.MCP_CYCLE, estimated = true)
        val row = f.conn.createStatement().use { s ->
            s.executeQuery(
                "SELECT endpoint_id, request_bytes, response_bytes, prompt_estimated, " +
                    "completion_estimated, origin, created_at FROM ai_usage",
            ).let { rs -> rs.next(); List(rs.metaData.columnCount) { i -> rs.getObject(i + 1) } }
        }
        assertEquals(7L, (row[0] as Number).toLong())
        assertEquals(100L, (row[1] as Number).toLong())
        assertEquals(50L, (row[2] as Number).toLong())
        assertEquals(1, (row[3] as Number).toInt())
        assertEquals(1, (row[4] as Number).toInt())
        assertEquals(AiOrigin.MCP_CYCLE, row[5])
        assertEquals(1_765_000_000_000L, (row[6] as Number).toLong())
    }

    @Test
    fun `usedCurrentPeriod берёт локальный ключ месяца`() {
        // Период провайдера фиксируем — детерминизм без зависимости от часов CI.
        val conn = openSchemaV01Connection()
        val store = AiUsageStore(
            JdbcSqlGateway(conn),
            nowMs = { 1L },
            periodOf = { "2026-12" },
        )
        store.record(
            ts = 1L, periodKey = "2026-12", endpointId = null,
            promptTokens = 12, completionTokens = 3,
            requestBytes = 0, responseBytes = 0,
            promptEstimated = false, completionEstimated = false,
            origin = AiOrigin.CHAT,
        )
        assertEquals(15L, store.usedCurrentPeriod())
    }

    @Test
    fun `индекс по периоду создан схемой`() {
        val f = Fixture()
        val names = f.conn.createStatement().use { s ->
            s.executeQuery("SELECT name FROM sqlite_master WHERE type='index' AND name='idx_ai_usage_period'")
                .let { rs -> buildList { while (rs.next()) add(rs.getString(1)) } }
        }
        assertTrue("нет idx_ai_usage_period", names.contains("idx_ai_usage_period"))
    }
}
