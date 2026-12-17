package ru.myfit.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ru.myfit.data.MyFitSchemaV01
import ru.myfit.nutrition.SqlGateway
import java.io.ByteArrayInputStream
import java.sql.Connection
import java.sql.DriverManager

/** JDBC-адаптер SqlGateway (паттерн OffLayerTest: приватные хелперы не делятся между файлами). */
private class JdbcSqlGatewaySeed(private val c: Connection) : SqlGateway {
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

private fun openSeedDb(): Connection {
    Class.forName("org.sqlite.JDBC")
    val c = DriverManager.getConnection("jdbc:sqlite::memory:")
    c.autoCommit = true
    c.createStatement().use { s -> MyFitSchemaV01.statements.forEach { s.execute(it) } }
    return c
}

class CatalogSeedImporterTest {

    // Три элемента: второй с отрицательной kcal → skipped (0 теперь допустима —
    // вода). Категории seed-словаря: grains
    // канонизируется в grocery (products.category), сырьё остаётся в product_extra.
    private val seedJson = """
        [
          {"name":"Овсянка","category":"grains","kcal":366,"protein":12,"fat":6.2,
           "carbs":66,"gi":60,"contraindications":"целиак","allergens":["глютен","молоко"]},
          {"name":"Пустышка","category":"grains","kcal":-1,"protein":0,"fat":0,
           "carbs":0,"gi":null,"contraindications":"","allergens":[]},
          {"name":"Гречка","category":"grains","kcal":343,"protein":12.6,"fat":3.3,
           "carbs":68,"gi":null,"contraindications":"","allergens":[]}
        ]
    """.trimIndent()

    @Test
    fun `import three items with threshold skip`() {
        openSeedDb().use { c ->
            val gw = JdbcSqlGatewaySeed(c)
            val report = CatalogSeedImporter(gw).importJson(
                ByteArrayInputStream(seedJson.toByteArray(Charsets.UTF_8)), nowMs = 1000,
            )
            assertEquals(2, report.inserted)
            assertEquals(1, report.skipped)

            val rows = gw.query(
                "SELECT gtin, name, kcal_100g, source, external_id, nutrition_per, category, fetched_at " +
                    "FROM products WHERE source='dump' ORDER BY gtin",
            )
            assertEquals(2, rows.size)
            // индекс в массиве 0-based: 'seed:grains:0' и 'seed:grains:2'
            assertEquals("seed:grains:0", rows[0][0])
            assertEquals("Овсянка", rows[0][1])
            assertEquals(366.0, (rows[0][2] as Number).toDouble(), 1e-9)
            assertEquals("dump", rows[0][3])
            assertEquals(rows[0][0], rows[0][4]) // external_id = gtin
            assertEquals("100g", rows[0][5])
            assertEquals("grocery", rows[0][6]) // grains → канон grocery
            assertEquals(1000L, (rows[0][7] as Number).toLong())
            assertEquals("seed:grains:2", rows[1][0])

            // product_extra: сырая категория, склейка аллергенов через ',' и gi / NULL
            val extra0 = gw.query(
                "SELECT category, gi, contraindications, allergens FROM product_extra WHERE gtin='seed:grains:0'",
            ).first()
            assertEquals("grains", extra0[0]) // сырьё из JSON — как есть
            assertEquals(60L, (extra0[1] as Number).toLong())
            assertEquals("целиак", extra0[2])
            assertEquals("глютен,молоко", extra0[3])
            val extra2 = gw.query(
                "SELECT gi, allergens FROM product_extra WHERE gtin='seed:grains:2'",
            ).first()
            assertNull(extra2[0])
            assertNull(extra2[1]) // пустой список → не пишем пустую строку

            // skipped-элемент не оставил следов
            assertEquals(
                0L,
                (gw.query("SELECT COUNT(*) FROM products WHERE name='Пустышка'").first()[0] as Number).toLong(),
            )
        }
    }

    @Test
    fun `reimport same seed is idempotent`() {
        openSeedDb().use { c ->
            val gw = JdbcSqlGatewaySeed(c)
            val bytes = seedJson.toByteArray(Charsets.UTF_8)
            CatalogSeedImporter(gw).importJson(ByteArrayInputStream(bytes), nowMs = 1000)
            val r2 = CatalogSeedImporter(gw).importJson(ByteArrayInputStream(bytes), nowMs = 2000)
            assertEquals(2, r2.inserted)
            assertEquals(1, r2.skipped)
            assertEquals(
                2L,
                (gw.query("SELECT COUNT(*) FROM products").first()[0] as Number).toLong(),
            )
            assertEquals(
                2L,
                (gw.query("SELECT COUNT(*) FROM product_extra").first()[0] as Number).toLong(),
            )
            // ON CONFLICT DO UPDATE дожил fetched_at
            assertEquals(
                2000L,
                (gw.query("SELECT fetched_at FROM products WHERE gtin='seed:grains:0'")
                    .first()[0] as Number).toLong(),
            )
        }
    }
}
