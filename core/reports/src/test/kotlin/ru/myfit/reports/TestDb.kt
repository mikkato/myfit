package ru.myfit.reports

import ru.myfit.data.MyFitSchemaV01
import java.sql.Connection
import java.sql.DriverManager
import java.sql.Types

/**
 * SqlGateway поверх sqlite-jdbc in-memory (М1-паттерн хост-тестов: тот же SQL,
 * что гоняет AndroidSqlGateway поверх MyFitDb).
 */
class JdbcGateway(private val connection: Connection) : SqlGateway {

    override fun exec(sql: String, args: List<Any?>) {
        connection.prepareStatement(sql).use { statement ->
            bind(statement, args)
            statement.executeUpdate()
        }
    }

    override fun query(sql: String, args: List<Any?>): List<List<Any?>> =
        connection.prepareStatement(sql).use { statement ->
            bind(statement, args)
            statement.executeQuery().let { rs ->
                buildList {
                    while (rs.next()) {
                        add((1..rs.metaData.columnCount).map { rs.getObject(it) })
                    }
                }
            }
        }

    private fun bind(statement: java.sql.PreparedStatement, args: List<Any?>) {
        args.forEachIndexed { index, value ->
            when (value) {
                null -> statement.setNull(index + 1, Types.NULL)
                is Number -> statement.setObject(index + 1, value)
                else -> statement.setString(index + 1, value.toString())
            }
        }
    }
}

/** Открыть in-memory БД и наложить схему (опционально без sleep/vitals таблиц). */
object TestDb {

    fun open(withSleepVitals: Boolean = true): Connection {
        Class.forName("org.sqlite.JDBC")
        val connection = DriverManager.getConnection("jdbc:sqlite::memory:")
        connection.autoCommit = true
        val statements = MyFitSchemaV01.statements.filterNot {
            !withSleepVitals && it.contains("sleep_daily") || !withSleepVitals && it.contains("vitals_daily")
        }
        connection.createStatement().use { s -> statements.forEach { s.execute(it) } }
        return connection
    }

    fun gateway(withSleepVitals: Boolean = true): Pair<Connection, JdbcGateway> {
        val connection = open(withSleepVitals)
        return connection to JdbcGateway(connection)
    }

    /** Заполнить фикстуру недели 2026-12-07..2026-12-13 (golden-числа тестов). */
    fun seedWeek(gateway: SqlGateway) {
        val days = (7..13).map { "2026-12-" + it.toString().padStart(2, '0') }
        // Нормы: цель 2 000 ккал каждый день.
        days.forEach { day ->
            gateway.exec(
                "INSERT INTO norms_daily(day, bmr, kfa, target_kcal) VALUES (?,1500,1.55,2000)",
                listOf(day),
            )
        }
        // Дневник: один обед в день (ккал по списку); ниже — топы-дописи,
        // срывы считаются по СУММЕ дня (см. CollectorsTest).
        val kcalByDay = listOf(2500, 2000, 2600, 1800, 1800, 1800, 1900)
        days.forEachIndexed { i, day ->
            gateway.exec(
                "INSERT INTO food_entries(day, meal_type, product_ref, product_name, grams, kcal, " +
                    "protein_g, fat_g, carb_g, per_100g_snapshot, created_at) " +
                    "VALUES (?, 'lunch', 'usr:1', 'Каша', 300, ?, 60, 40, 200, 1, ?)",
                listOf(day, kcalByDay[i], 1000L + i),
            )
        }
        // Топ продуктов: Гречка 3 000 ккал суммарно (2 записи), Рис 2 000.
        gateway.exec(
            "INSERT INTO food_entries(day, meal_type, product_ref, product_name, grams, kcal, " +
                "protein_g, fat_g, carb_g, per_100g_snapshot, created_at) " +
                "VALUES ('2026-12-11','dinner','usr:2','Гречка',200,1000,20,5,150,1,2001)",
        )
        gateway.exec(
            "INSERT INTO food_entries(day, meal_type, product_ref, product_name, grams, kcal, " +
                "protein_g, fat_g, carb_g, per_100g_snapshot, created_at) " +
                "VALUES ('2026-12-12','dinner','usr:2','Гречка',200,1000,20,5,150,1,2002)",
        )
        gateway.exec(
            "INSERT INTO food_entries(day, meal_type, product_ref, product_name, grams, kcal, " +
                "protein_g, fat_g, carb_g, per_100g_snapshot, created_at) " +
                "VALUES ('2026-12-13','dinner','usr:3','Рис',300,2000,30,4,300,1,2003)",
        )
        // Вес: 80,0 → 77,0 (EMA-7 на конец = 78,4 — golden из BodyAssess.ema7).
        val weights = listOf(80.0, 80.0, 79.0, 79.0, 78.0, 78.0, 77.0)
        days.forEachIndexed { i, day ->
            gateway.exec(
                "INSERT INTO weight_log(day, weight_kg, source, created_at) VALUES (?,?,'manual',?)",
                listOf(day, weights[i], 3000L + i),
            )
        }
        // Шаги: сумма 52 500, среднее 7 500, у цели (8 000) — 4 дня.
        val steps = listOf(9000, 5000, 8000, 12000, 3000, 8500, 7000)
        days.forEachIndexed { i, day ->
            gateway.exec(
                "INSERT INTO steps_daily(day, source, steps, distance_m, active_kcal, updated_at) " +
                    "VALUES (?, 'hc', ?, 5000, 200, ?)",
                listOf(day, steps[i], 4000L + i),
            )
        }
    }
}
