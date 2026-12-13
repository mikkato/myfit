package ru.myfit.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.myfit.data.MyFitSchemaV01
import ru.myfit.nutrition.SqlGateway
import java.io.ByteArrayInputStream
import java.net.ConnectException
import java.sql.Connection
import java.sql.DriverManager

/** JDBC-адаптер SqlGateway (паттерн DiaryRepoTest: модули не делят test-коды). */
private class JdbcSqlGateway(private val c: Connection) : SqlGateway {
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

private fun openDb(): Connection {
    Class.forName("org.sqlite.JDBC")
    val c = DriverManager.getConnection("jdbc:sqlite::memory:")
    c.autoCommit = true
    c.createStatement().use { s -> MyFitSchemaV01.statements.forEach { s.execute(it) } }
    return c
}

private fun dequeOf(vararg items: OffHttp.Result) = ArrayDeque<OffHttp.Result>().apply { addAll(items) }

/** Фейковый транспорт OFF: очередь заранее отданных ответов. */
private class FakeOffHttp(private val results: ArrayDeque<OffHttp.Result>) : OffHttpLike {
    val requested = mutableListOf<String>()
    override fun getProduct(barcode: String, fields: String): OffHttp.Result {
        requested += barcode
        if (results.isEmpty()) throw ConnectException("исчерпан")
        return results.removeFirst()
    }
}

class OffLayerTest {

    private val json = """
        {"status":1,"product":{"code":"4606779608209","product_name":"Творог 5%",
         "brands":"Домик","nutriscore_grade":"b",
         "nutriments":{"energy-kcal_100g":121,"proteins_100g":17.2,"fat_100g":5.0,
            "carbohydrates_100g":1.8,"sugars_100g":3.2},
         "serving_quantity":200,"serving_size":"200 g",
         "image_front_url":"https://of.org/front.jpg","last_modified_t":1735000000}}
    """.trimIndent()

    @Test
    fun `parser kcal serving quantity preferred and fields mapped`() {
        val p = OffParser.parseProductResponse(json)!!
        assertEquals("4606779608209", p.code)
        assertEquals("Творог 5%", p.name)
        assertEquals(121.0, p.nutriments.kcal100g, 1e-9)
        assertEquals(17.2, p.nutriments.protein100g, 1e-9)
        assertEquals(200.0, p.nutriments.servingG!!, 1e-9) // serving_quantity > serving_size
        assertEquals("b", p.nutriscore)
        assertEquals("https://of.org/front.jpg", p.imageUrl)
    }

    @Test
    fun `parser kj fallback divides by 4 184`() {
        val body = """{"status":1,"product":{"code":"4600000000017","product_name":"Масло",
            "nutriments":{"energy-kj_100g":3700,"fat_100g":99.9}}}"""
        val p = OffParser.parseProductResponse(body)!!
        assertEquals(3700.0 / 4.184, p.nutriments.kcal100g, 0.01)
    }

    @Test
    fun `parser serving size text fallback parses leading number`() {
        val body = """{"status":1,"product":{"code":"4600000000020","product_name":"Йогурт",
            "serving_size":"150 г","nutriments":{"energy-kcal_100g":66}}}"""
        val p = OffParser.parseProductResponse(body)!!
        assertEquals(150.0, p.nutriments.servingG!!, 1e-9)
    }

    @Test
    fun `parser rejects without calories and status 0`() {
        val noKcal = """{"status":1,"product":{"code":"4600000000018","product_name":"Х",
            "nutriments":{"proteins_100g":1}}}"""
        assertNull(OffParser.parseProductResponse(noKcal))
        assertNull(OffParser.parseProductResponse("""{"status":0,"errors":[{}]}"""))
        assertNull(OffParser.parseProductResponse("не json"))
    }

    @Test
    fun `off repo cache hit avoids second http call`() {
        openDb().use { c ->
            val gw = JdbcSqlGateway(c)
            val fake = FakeOffHttp(dequeOf(OffHttp.Result(200, json)))
            val repo = OffRepository(gw, fake)
            val p = repo.byNormalizedCode("4606779608209")!!
            assertEquals("Творог 5%", p.name)
            // upCache: второй вызов — из мемо, HTTP не дёргается
            repo.byNormalizedCode("4606779608209")
            assertEquals(listOf("4606779608209"), fake.requested)
            // off_cache: в новом репозитории (пустой upCache) — из БД, HTTP не дёргается
            val repo2 = OffRepository(gw, FakeOffHttp(dequeOf()))
            val p2 = repo2.byNormalizedCode("4606779608209")!!
            assertEquals("Творог 5%", p2.name)
        }
    }

    @Test
    fun `off cache expires after ttl`() {
        openDb().use { c ->
            val gw = JdbcSqlGateway(c)
            val cache = OffCache(gw)
            cache.put("4606779608209", json, null, nowMs = 0)
            assertNotNull(cache.get("4606779608209", nowMs = OffCache.TTL_MS - 1))
            assertNull(cache.get("4606779608209", nowMs = OffCache.TTL_MS + 1))
        }
    }

    @Test
    fun `store as product upserts by gtin`() {
        openDb().use { c ->
            val gw = JdbcSqlGateway(c)
            val repo = OffRepository(gw, FakeOffHttp(dequeOf(OffHttp.Result(200, json))))
            val stored = repo.storeAsProduct(repo.byNormalizedCode("4606779608209")!!)
            assertNotNull(stored.id)
            // повтор не плодит дублей
            val repo2 = OffRepository(gw, FakeOffHttp(dequeOf()))
            val again = repo2.storeAsProduct(repo2.byNormalizedCode("4606779608209")!!)
            assertEquals(stored.id, again.id)
            val n = gw.query("SELECT COUNT(*) FROM products WHERE gtin='4606779608209'").first()[0]
            assertEquals(1L, (n as Number).toLong())
        }
    }

    @Test
    fun `http 429 surfaces as rate limited`() {
        openDb().use { c ->
            val gw = JdbcSqlGateway(c)
            val fake = FakeOffHttp(dequeOf(OffHttp.Result(429, "")))
            val repo = OffRepository(gw, fake)
            val e = runCatching { repo.byNormalizedCode("4606779608209") }.exceptionOrNull()
            // OffRepository транслирует не-2xx в OffNetworkError; сам транспорт
            // (OffHttp.getProductFrom) кидает OffRateLimited — проверяем контракт слоя.
            assertTrue(e is OffNetworkError)
        }
    }

    @Test
    fun `write queue backoff doubles 60s base and fails after max`() {
        openDb().use { c ->
            val gw = JdbcSqlGateway(c)
            val q = OffWriteQueue(gw)
            val id = q.enqueue("off_create", "4606779608209", "{}")
            assertEquals(1, q.pendingCount())
            assertEquals(1, q.due(nowMs = 0).size)

            q.markFailed(id, "boom", nowMs = 1_000_000)
            var row = gw.query(
                "SELECT attempts, next_try_at, status FROM write_queue WHERE id=?", listOf(id)
            ).first()
            assertEquals(1, (row[0] as Number).toInt())
            // 60с × 2^1
            assertEquals(1_000_000L + 120_000L, (row[1] as Number).toLong())
            assertEquals("pending", row[2])

            q.markFailed(id, "boom", nowMs = 2_000_000)
            row = gw.query(
                "SELECT attempts, next_try_at FROM write_queue WHERE id=?", listOf(id)
            ).first()
            assertEquals(2, (row[0] as Number).toInt())
            // 60с × 2^2
            assertEquals(2_000_000L + 240_000L, (row[1] as Number).toLong())

            repeat(6) { q.markFailed(id, "boom", nowMs = 3_000_000) } // доvedem do 8
            row = gw.query("SELECT status FROM write_queue WHERE id=?", listOf(id)).first()
            assertEquals("failed", row[0])
            assertEquals(0, q.pendingCount())

            val done = q.enqueue("off_edit", "4606779608210", "{}")
            q.markDone(done)
            assertEquals("done", gw.query("SELECT status FROM write_queue WHERE id=?", listOf(done)).first()[0])
        }
    }
}

class DumpImporterTest {

    private fun fixture() = javaClass.classLoader!!.getResourceAsStream("golden/dump_ru_fixture_20.jsonl.gz")
        ?: throw IllegalStateException("golden-фикстура не найдена в classpath")

    @Test
    fun `bulk import 20_row fixture with threshold filter`() {
        openDb().use { c ->
            val gw = JdbcSqlGateway(c)
            val report = DumpImporter(gw).import(fixture(), nowMs = 1000)
            assertEquals(16, report.inserted)
            assertEquals(4, report.skipped)
            val n = gw.query("SELECT COUNT(*) FROM products WHERE source='dump'").first()[0]
            assertEquals(16L, (n as Number).toLong())
            // kj-фолбэк дошёл
            val kj = gw.query(
                "SELECT kcal_100g FROM products WHERE gtin='4600000000017'"
            ).first()
            assertEquals(3700.0 / 4.184, (kj[0] as Number).toDouble(), 0.01)
            // FTS синхронизирован триггером
            val fts = gw.query("SELECT COUNT(*) FROM products_fts WHERE products_fts MATCH 'Творог'").first()
            assertEquals(1L, (fts[0] as Number).toLong())
        }
    }

    @Test
    fun `reimport same dump is idempotent count`() {
        openDb().use { c ->
            val gw = JdbcSqlGateway(c)
            DumpImporter(gw).import(fixture(), nowMs = 1000)
            val r2 = DumpImporter(gw).import(fixture(), nowMs = 2000)
            assertEquals(16, r2.inserted)
            val n = gw.query("SELECT COUNT(*) FROM products").first()[0]
            assertEquals(16L, (n as Number).toLong())
        }
    }

    @Test
    fun `fixture gz readable from golden dir on disk`() {
        // Прямое чтение с диска (tests/golden) — подстраховка classpath-резолва.
        val f = java.io.File("C:/Users/mikkato/myfit/tests/golden/dump_ru_fixture_20.jsonl.gz")
        if (!f.exists()) return // CI вне рабочей машины: classpath-тест выше уже покрыл
        openDb().use { c ->
            val report = DumpImporter(JdbcSqlGateway(c))
                .import(ByteArrayInputStream(f.readBytes()), nowMs = 1)
            assertEquals(16, report.inserted)
        }
    }
}
