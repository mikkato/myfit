package ru.myfit.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ru.myfit.data.MyFitSchemaV01
import ru.myfit.nutrition.SqlGateway
import java.sql.Connection
import java.sql.DriverManager

/** JDBC-адаптер (паттерн OffLayerTest: тестовые классы модуля не делят коды). */
private class JdbcGateway(private val c: Connection) : SqlGateway {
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
                buildList { while (rs.next()) add(List(n) { i -> rs.getObject(i + 1) }) }
            }
        }
}

/**
 * Регрессия 15.12: LIKE-выдача user_products. Прежняя выборка ссылалась на
 * несуществующую колонку image_url — весь searchLocal падал SQL-ошибкой,
 * а вызывающие глотали её через runCatching («Ничего не найдено» при живых
 * товарах). Тест обязан упасть при возврате битого SELECT.
 */
class CatalogSearchLocalTest {

    @Test
    fun `searchLocal returns user_products and dump products`() {
        Class.forName("org.sqlite.JDBC")
        val c = DriverManager.getConnection("jdbc:sqlite::memory:")
        c.autoCommit = true
        c.createStatement().use { s -> MyFitSchemaV01.statements.forEach { s.execute(it) } }
        val g = JdbcGateway(c)
        g.exec(
            "INSERT INTO user_products (name, kcal_100g, protein_100g, fat_100g, carb_100g, " +
                "nutrition_per, created_at, updated_at) " +
                "VALUES ('Grechka yaderka',343,12,2.6,62.1,'100g',1,1)",
        )
        g.exec(
            "INSERT INTO products (gtin, source, name, kcal_100g, protein_100g, fat_100g, " +
                "carb_100g, nutrition_per, fetched_at) " +
                "VALUES ('4600000000001','dump','Grechka tarifnaya',343,12,2.6,62.1,'100g',1)",
        )
        val repo = CatalogRepository(g)
        val hits = repo.searchLocal("grechka")
        assertEquals(2, hits.size)
        val usr = hits.first { it.source == "usr" }
        assertEquals("Grechka yaderka", usr.name)
        assertEquals(343.0, usr.nutriments.kcal100g, 0.001)
        assertNull(usr.imageUrl) // user_products картинок не хранят
        val dump = hits.first { it.source == "dump" }
        assertEquals("4600000000001", dump.gtin)
        c.close()
    }
}
