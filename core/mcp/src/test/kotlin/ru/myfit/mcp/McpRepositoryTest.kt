package ru.myfit.mcp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.myfit.data.MyFitSchemaV01
import java.sql.Connection
import java.sql.DriverManager

/** JDBC-адаптер SqlGateway (паттерн DiaryRepoTest; тестовые исходники модулей изолированы). */
class JdbcSqlGateway(private val c: Connection) : ru.myfit.nutrition.SqlGateway {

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

/** In-memory SQLite с полным MyFitSchemaV01 (DDL тот же, что в MyFitDb.onCreate). */
fun openSchemaV01Connection(): Connection {
    Class.forName("org.sqlite.JDBC")
    val c = DriverManager.getConnection("jdbc:sqlite::memory:")
    c.autoCommit = true
    c.createStatement().use { s -> MyFitSchemaV01.statements.forEach { s.execute(it) } }
    return c
}

/** Фейк SecretCipher: `enc:v1:` + base64 (java.util.Base64); failures — сбой Keystore. */
class FakeSecretStore(
    var encodeFails: Boolean = false,
    var decodeFails: Boolean = false,
) : SecretStore {

    override fun encode(plaintext: String): String? {
        if (plaintext.isEmpty()) return ""
        if (encodeFails) return null
        return "enc:v1:" + java.util.Base64.getEncoder()
            .encodeToString(plaintext.toByteArray(Charsets.UTF_8))
    }

    override fun decode(stored: String): String? {
        if (stored.isEmpty()) return ""
        if (!stored.startsWith("enc:v1:")) return stored
        if (decodeFails) return null
        return runCatching {
            String(java.util.Base64.getDecoder().decode(stored.removePrefix("enc:v1:")), Charsets.UTF_8)
        }.getOrNull()
    }

    override fun mask(plaintext: String): String =
        if (plaintext.length <= 4) "…" else plaintext.take(4) + "…"
}

/**
 * Хранилище mcp_servers (ТЗ §4.9): CRUD на реальном SQLite, шифрование токена
 * (enc:v1:), сохранение шифротекста при сбое Keystore, предзаполнение пресетов.
 */
class McpRepositoryTest {

    private class Fixture {
        val conn: Connection = openSchemaV01Connection()
        val gateway = JdbcSqlGateway(conn)
        val secrets = FakeSecretStore()
        val repo = McpRepository(gateway, secrets, nowMs = { 7L })
    }

    @Test
    fun `add хранит только шифротокен а наружу отдаёт plaintext`() {
        val f = Fixture()
        val server = f.repo.add(name = "1С", url = "https://erp.example/mcp", token = "top-secret")
        val stored = f.gateway
            .query("SELECT token_cipher FROM mcp_servers WHERE id=?", listOf(server.id.toLong()))
            .single().single() as String
        assertTrue(stored.startsWith("enc:v1:"))
        assertFalse("plaintext в БД", stored.contains("top-secret"))
        assertEquals("top-secret", f.repo.servers().single().token)
    }

    @Test
    fun `анонимный сервер — token_cipher NULL`() {
        val f = Fixture()
        f.repo.add(name = "ВВ", url = "https://mcp.vkusvill.ru/mcp", token = "")
        val stored = f.gateway.query("SELECT token_cipher FROM mcp_servers").single().single()
        assertEquals(null, stored)
        assertEquals("", f.repo.servers().single().token)
    }

    @Test
    fun `v1_1 пресеты ВкусВилл включён DaData выключена`() {
        val f = Fixture()
        f.repo.prefillPresets()
        f.repo.prefillPresets() // идемпотентность

        val servers = f.repo.servers()
        assertEquals(2, servers.size)
        val vv = servers.first { it.url == McpRepository.VKUSVILL_URL }
        assertEquals("https://mcp.vkusvill.ru/mcp", vv.url)
        assertTrue("ВВ включён", vv.enabled)
        assertEquals("", vv.token)
        assertTrue("read-only", vv.chatReadToolsOnly)
        assertTrue("в чат", vv.exposedToChat)
        assertEquals("2025-03-26", vv.protocolVersion)

        val dadata = servers.first { it.url == McpRepository.DADATA_URL }
        assertFalse("DaData предзаполнена ВЫКЛ (ТЗ §6.5)", dadata.enabled)

        // В enabled() входит только ВкусВилл.
        assertEquals(listOf("ВкусВилл"), f.repo.enabled().map { it.name })
    }

    @Test
    fun `setToolsCache обновляет кэш без сети`() {
        val f = Fixture()
        val server = f.repo.add(name = "ВВ", url = "https://mcp.vkusvill.ru/mcp", token = "")
        f.repo.setToolsCache(server.id, """[{"name":"vkusvill_products_search"}]""")
        assertEquals(
            """[{"name":"vkusvill_products_search"}]""",
            f.repo.servers().single().toolsCache,
        )
    }

    @Test
    fun `setEnabled и remove`() {
        val f = Fixture()
        val a = f.repo.add(name = "A", url = "https://a/mcp", token = "")
        val b = f.repo.add(name = "B", url = "https://b/mcp", token = "")
        f.repo.setEnabled(a.id, false)
        assertEquals(listOf(b.name), f.repo.enabled().map { it.name })
        f.repo.remove(b.id)
        assertEquals(listOf(a.name), f.repo.servers().map { it.name })
    }

    @Test
    fun `setToken шифрует а пустая строка очищает`() {
        val f = Fixture()
        val server = f.repo.add(name = "S", url = "https://s/mcp", token = "one")
        f.repo.setToken(server.id, "two")
        assertEquals("two", f.repo.servers().single().token)
        f.repo.setToken(server.id, "")
        assertEquals("", f.repo.servers().single().token)
        assertEquals(null, f.gateway.query("SELECT token_cipher FROM mcp_servers").single().single())
    }

    @Test
    fun `сбой Keystore при чтении не затирает шифр при update`() {
        val f = Fixture()
        val server = f.repo.add(name = "S", url = "https://s/mcp", token = "keep-me")
        // Имитация потери ключа: достать токен нельзя.
        f.secrets.decodeFails = true
        val loaded = f.repo.servers().single()
        assertEquals("", loaded.token) // в память пустой не отдаём как заданный
        // Редактирование имени (без ввода нового токена) не должна стереть шифр.
        f.repo.update(loaded.copy(name = "S renamed"))
        f.secrets.decodeFails = false
        assertEquals("keep-me", f.repo.servers().single().token)
        assertEquals("S renamed", f.repo.servers().single().name)
    }

    @Test
    fun `update сохраняет protocol_version и схему`() {
        val f = Fixture()
        val server = f.repo.add(
            name = "S", url = "https://s/mcp", token = "",
            authScheme = "oauth", protocolVersion = "2024-11-05",
        )
        val loaded = f.repo.servers().single()
        assertEquals("oauth", loaded.authScheme)
        assertEquals("2024-11-05", loaded.protocolVersion)
        f.repo.update(loaded.copy(enabled = false))
        val after = f.repo.servers().single()
        assertEquals("2024-11-05", after.protocolVersion)
        assertFalse(after.enabled)
    }
}
