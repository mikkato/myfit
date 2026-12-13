package ru.myfit.health

import java.sql.Connection
import java.sql.DriverManager
import ru.myfit.data.MyFitSchemaV01

/**
 * JDBC-адаптер [SqlGateway] для host-тестов на реальном SQLite
 * (паттерн :core:nutrition DiaryRepoTest / :core:data SchemaV01Test).
 */
class JdbcSqlGateway(private val c: Connection) : SqlGateway {

    override fun exec(sql: String, args: List<Any?>) {
        c.prepareStatement(sql).use { ps ->
            args.forEachIndexed { i, v -> ps.setObject(i + 1, v) }
            ps.executeUpdate()
        }
    }

    override fun query(sql: String, args: List<Any?>): List<List<Any?>> =
        c.prepareStatement(sql).use { ps ->
            args.forEachIndexed { i, v -> ps.setObject(i + 1, v) }
            ps.executeQuery().let { rs ->
                val n = rs.metaData.columnCount
                buildList {
                    while (rs.next()) add(List(n) { i -> rs.getObject(i + 1) })
                }
            }
        }
}

/** JDBC-адаптер ru.myfit.data.SqlGateway (двойник типа: в :core:data свой
 *  интерфейс с той же сигнатурой — репозитории сна/витальных просят его). */
class DataJdbcSqlGateway(private val c: Connection) : ru.myfit.data.SqlGateway {

    override fun exec(sql: String, args: List<Any?>) {
        c.prepareStatement(sql).use { ps ->
            args.forEachIndexed { i, v -> ps.setObject(i + 1, v) }
            ps.executeUpdate()
        }
    }

    override fun query(sql: String, args: List<Any?>): List<List<Any?>> =
        c.prepareStatement(sql).use { ps ->
            args.forEachIndexed { i, v -> ps.setObject(i + 1, v) }
            ps.executeQuery().let { rs ->
                val n = rs.metaData.columnCount
                buildList {
                    while (rs.next()) add(List(n) { i -> rs.getObject(i + 1) })
                }
            }
        }
}

/** In-memory SQLite c полным MyFitSchemaV01. */
fun openSchemaV01Connection(): Connection {
    Class.forName("org.sqlite.JDBC")
    val c = DriverManager.getConnection("jdbc:sqlite::memory:")
    c.autoCommit = true
    c.createStatement().use { s -> MyFitSchemaV01.statements.forEach { s.execute(it) } }
    return c
}
