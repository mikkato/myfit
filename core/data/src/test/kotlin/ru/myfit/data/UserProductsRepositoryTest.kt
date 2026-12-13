package ru.myfit.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.sql.Connection
import java.sql.DriverManager

/**
 * Общие фикстуры хост-тестов :core:data (паттерн ProfileRepositoryTest):
 * JDBC-адаптер локального SqlGateway поверх sqlite-jdbc + одна БД на тест,
 * схема — тот же MyFitSchemaV01, что исполняет MyFitDb.onCreate.
 */
internal class JdbcGateway(private val c: Connection) : SqlGateway {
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

/**
 * UserProductsRepository (CRUD «Мои товары», ТЗ §4.2/§9.1.5) и
 * MissQueueRepository (§4.14) на реальном SQLite: поиск LIKE по имени,
 * сортировка name, чтение по gtin для override-правила, off_push_status
 * 'pending' при создании/правке, заполнение MISS-очереди.
 */
class UserProductsRepositoryTest {

    private class Fixture {
        val conn: Connection = run {
            Class.forName("org.sqlite.JDBC")
            val c = DriverManager.getConnection("jdbc:sqlite::memory:")
            c.autoCommit = true
            c.createStatement().use { s -> MyFitSchemaV01.statements.forEach { s.execute(it) } }
            c
        }
        val gateway = JdbcGateway(conn)
        val repo = UserProductsRepository(gateway)
        val missQueue = MissQueueRepository(gateway)
    }

    // ── CRUD ────────────────────────────────────────────────────────────────

    @Test
    fun `create returns id and pending push status`() {
        val f = Fixture()
        val id = f.repo.create(
            name = "Творог 5 процентов",
            kcal100g = 121.0,
            protein100g = 17.2,
            fat100g = 5.0,
            carb100g = 1.8,
            gtin = "4600000000008",
            brand = "Домик",
            portionUnit = "шт",
            portionG = 200.0,
            nowMs = 1_700_000_000_000L,
        )
        val p = f.repo.get(id)!!
        assertEquals("Творог 5 процентов", p.name)
        assertEquals("4600000000008", p.gtin)
        assertEquals(121.0, p.kcal100g, 1e-9)
        assertEquals(17.2, p.protein100g, 1e-9)
        assertEquals("100g", p.nutritionPer)
        assertEquals("pending", p.offPushStatus)
        assertEquals("шт", p.portionUnit)
        assertEquals(200.0, p.portionG!!, 1e-9)
        assertEquals(p.createdAt, p.updatedAt)
        assertEquals("usr:$id", f.repo.ref(id))
    }

    @Test
    fun `blank gtin and brand stored as null`() {
        val f = Fixture()
        val id = f.repo.create(name = "Каша", kcal100g = 340.0, gtin = "   ", brand = "")
        val p = f.repo.get(id)!!
        assertNull(p.gtin)
        assertNull(p.brand)
    }

    @Test
    fun `create rejects non positive kcal`() {
        val f = Fixture()
        val e = runCatching { f.repo.create(name = "X", kcal100g = 0.0) }.exceptionOrNull()
        assertTrue(e is IllegalArgumentException)
        assertEquals("Калорийность должна быть больше нуля", e!!.message)
    }

    @Test
    fun `update rewrites fields and resets push status`() {
        val f = Fixture()
        val id = f.repo.create(name = "Йогурт", kcal100g = 60.0, nowMs = 1L)
        f.repo.update(id, name = "Йогурт греческий", kcal100g = 97.0, nowMs = 2L)
        val p = f.repo.get(id)!!
        assertEquals("Йогурт греческий", p.name)
        assertEquals(97.0, p.kcal100g, 1e-9)
        assertEquals(2L, p.updatedAt)
        assertEquals(1L, p.createdAt)
        assertEquals("pending", p.offPushStatus)
    }

    @Test
    fun `duplicate makes a copy without gtin`() {
        val f = Fixture()
        val src = f.repo.create(name = "Хлебцы", kcal100g = 370.0, gtin = "4600000000007")
        val copy = f.repo.duplicate(src, nowMs = 999L)
        assertNotEquals(src, copy)
        val c = f.repo.get(copy)!!
        assertEquals("Хлебцы", c.name)
        assertEquals(370.0, c.kcal100g, 1e-9)
        assertNull("копия не наследует gtin (уникальный индекс)", c.gtin)
        assertEquals("pending", c.offPushStatus)
    }

    @Test
    fun `delete removes the row`() {
        val f = Fixture()
        val id = f.repo.create(name = "Удалить меня", kcal100g = 10.0)
        f.repo.delete(id)
        assertNull(f.repo.get(id))
        assertTrue(f.repo.list().isEmpty())
    }

    // ── список/поиск/сортировка ─────────────────────────────────────────────

    @Test
    fun `list sorts by name case insensitive`() {
        val f = Fixture()
        f.repo.create(name = "яблоко", kcal100g = 52.0)
        f.repo.create(name = "Апельсин", kcal100g = 43.0)
        f.repo.create(name = "Банан", kcal100g = 96.0)
        assertEquals(
            listOf("Апельсин", "Банан", "яблоко"),
            f.repo.list().map { it.name },
        )
    }

    @Test
    fun `search filters by name like`() {
        val f = Fixture()
        f.repo.create(name = "Творог 5 процентов", kcal100g = 121.0)
        f.repo.create(name = "Сыр российский", kcal100g = 363.0)
        val found = f.repo.list(query = "творог")
        assertEquals(1, found.size)
        assertEquals("Творог 5 процентов", found[0].name)
        // спец-символы LIKE вырезаются из запроса (паттерн searchLocal): строка
        // «%» не может стать джокером-инъекцией — после вырезания это пустой
        // LIKE-хвост, который совпадает со всем списком без ошибок.
        assertEquals(2, f.repo.list(query = "%").size)
    }

    // ── gtin для override-правила (§8.2) ────────────────────────────────────

    @Test
    fun `get by gtin returns user row or null`() {
        val f = Fixture()
        f.repo.create(name = "Молоко топлёное", kcal100g = 85.0, gtin = "4600000000009")
        assertEquals("Молоко топлёное", f.repo.getByGtin("4600000000009")?.name)
        assertNull(f.repo.getByGtin("4600000000000"))
    }

    @Test
    fun `unique partial index rejects duplicate non blank gtin`() {
        val f = Fixture()
        f.repo.create(name = "Первый", kcal100g = 50.0, gtin = "4600000000004")
        val e = runCatching {
            f.repo.create(name = "Второй", kcal100g = 60.0, gtin = "4600000000004")
        }.exceptionOrNull()
        assertTrue("частичный UNIQUE gtin не сработал", e != null)
        // …но две записи без gtin живут спокойно
        f.repo.create(name = "Без кода 1", kcal100g = 10.0)
        f.repo.create(name = "Без кода 2", kcal100g = 20.0)
        assertEquals(3, f.repo.list().size)
    }

    // ── MISS-очередь (§4.14) ────────────────────────────────────────────────

    @Test
    fun `miss queue enqueue list and fill`() {
        val f = Fixture()
        f.missQueue.enqueue("2004600000000", gtinNorm = "4600000000008", nowMs = 10L)
        f.missQueue.enqueue("2004600000001", gtinNorm = "4600000000007", nowMs = 20L)
        assertEquals(listOf("2004600000001", "2004600000000"), f.missQueue.unfilled().map { it.code })
        // повторный MISS того же кода — не дубль, а освежение
        f.missQueue.enqueue("2004600000000", nowMs = 30L)
        assertEquals(2, f.missQueue.unfilled().size)
        f.missQueue.markFilled("2004600000000")
        assertEquals(listOf("2004600000001"), f.missQueue.unfilled().map { it.code })
    }
}
