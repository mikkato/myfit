package ru.myfit.inference

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.myfit.data.MyFitSchemaV01
import java.sql.Connection
import java.sql.DriverManager

/** JDBC-адаптер SqlGateway — host-тесты репозиториев на реальном SQLite (паттерн DiaryRepoTest). */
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

/** In-memory SQLite c полным MyFitSchemaV01 (DDL — тот же, что в MyFitDb.onCreate). */
fun openSchemaV01Connection(): Connection {
    Class.forName("org.sqlite.JDBC")
    val c = DriverManager.getConnection("jdbc:sqlite::memory:")
    c.autoCommit = true
    c.createStatement().use { s -> MyFitSchemaV01.statements.forEach { s.execute(it) } }
    return c
}

/**
 * Фейковый SecretStore: `enc:v1:` + base64 (java.util.Base64, не android.util).
 * Режим failures имитирует сбой Keystore: encode/decode → null.
 */
class FakeSecretStore(
    var encodeFails: Boolean = false,
    var decodeFails: Boolean = false,
) : SecretStore {

    val encoded = mutableListOf<String>()

    override fun encode(plaintext: String): String? {
        if (encodeFails || plaintext.isEmpty()) return if (plaintext.isEmpty()) "" else null
        val cipher = "enc:v1:" + java.util.Base64.getEncoder()
            .encodeToString(plaintext.toByteArray(Charsets.UTF_8))
        encoded += cipher
        return cipher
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
 * Хранилище llm_endpoints (ТЗ §4.10): шифрование ключа, маска в toString,
 * «пустой ввод не затирает», сбой Keystore не теряет значение.
 */
class LlmEndpointRepositoryTest {

    private class Fixture {
        val conn: Connection = openSchemaV01Connection()
        val gateway = JdbcSqlGateway(conn)
        val secrets = FakeSecretStore()
        val repo = LlmEndpointRepository(gateway, secrets, nowMs = { 1_000L })
    }

    @Test
    fun `add шифрует ключ и отдаёт маску`() {
        val f = Fixture()
        val id = f.repo.add(
            baseUrl = "https://llm.example.ru/v1",
            apiKeyPlaintext = "sk-secret-9999",
            model = "mf-chat",
        )
        assertTrue(id.toLong() > 0)
        val endpoint = f.repo.endpoints().single()
        assertEquals("sk-s…", endpoint.apiKeyMasked)
        assertEquals("sk-secret-9999", f.repo.apiKey(id))
        // В БД лежит только шифр с префиксом enc:v1: — plaintext не светится.
        val stored = f.gateway
            .query("SELECT api_key_cipher FROM llm_endpoints WHERE id=?", listOf(id.toLong()))
            .single().single() as String
        assertTrue(stored.startsWith("enc:v1:"))
        assertTrue(!stored.contains("sk-secret-9999"))
    }

    @Test
    fun `toString не светит ключ`() {
        val f = Fixture()
        val id = f.repo.add("https://llm.example.ru", "sk-abcdef123", "m")
        val endpoint = f.repo.endpoints().single()
        val printed = endpoint.toString()
        assertTrue("маска на месте: $printed", printed.contains("sk-a…"))
        assertTrue("ключа нет в строке", !printed.contains("sk-abcdef123"))
        assertTrue(id.isNotEmpty())
    }

    @Test
    fun `пустой ключ при update не затирает прежний`() {
        val f = Fixture()
        val id = f.repo.add("https://a.ru", "sk-first", "m1")
        f.repo.update(id, "https://a.ru", "", "m2", 8192, 0.3, 4096, true)
        assertEquals("sk-first", f.repo.apiKey(id))
        assertEquals("m2", f.repo.endpoints().single().model)
    }

    @Test
    fun `сбой шифрования при update сохраняет прежний шифр`() {
        val f = Fixture()
        val id = f.repo.add("https://a.ru", "sk-first", "m1")
        f.secrets.encodeFails = true
        f.repo.update(id, "https://a.ru", "sk-new", "m2", 8192, 0.3, 4096, true)
        // Прежний ключ цел, новый не записан открытым текстом.
        assertEquals("sk-first", f.repo.apiKey(id))
    }

    @Test
    fun `сбой дешифровки не отдаёт пустоту как ключ`() {
        val f = Fixture()
        val id = f.repo.add("https://a.ru", "sk-first", "m1")
        f.secrets.decodeFails = true
        assertNull(f.repo.apiKey(id))
        val endpoint = f.repo.endpoints().single()
        // Маска при сбое — «не задан» (открытый ключ недоступен), но шифр в БД жив.
        assertEquals("не задан", endpoint.apiKeyMasked)
        f.secrets.decodeFails = false
        assertEquals("sk-first", f.repo.apiKey(id))
    }

    @Test
    fun `saveProbeResult пишет модель контекст и capabilities`() {
        val f = Fixture()
        val id = f.repo.add("https://a.ru", "k", "m1", contextWindow = 32768)
        val caps = org.json.JSONObject()
            .put("toolCalling", true).put("vision", true).put("jsonMode", true).toString()
        f.repo.saveProbeResult(id, "m1-probed", 131072, caps, """{"stages":[]}""")
        val endpoint = f.repo.endpoints().single()
        assertEquals("m1-probed", endpoint.model)
        assertEquals(131072, endpoint.contextWindow)
        val capabilities = endpoint.capabilities()
        assertTrue(capabilities.toolCalling)
        assertTrue(capabilities.vision)
        assertTrue(capabilities.probed)
        assertEquals(1_000L, endpoint.lastProbeAt)
    }

    @Test
    fun `enabled и remove`() {
        val f = Fixture()
        val keep = f.repo.add("https://a.ru", "k", "m")
        val gone = f.repo.add("https://b.ru", "k", "m")
        f.repo.setEnabled(gone, false)
        assertEquals(listOf(keep), f.repo.enabledEndpoints().map { it.id })
        f.repo.remove(gone)
        assertEquals(1, f.repo.endpoints().size)
    }

    @Test
    fun `эндпоинт без ключа — api ключ пустая строка`() {
        val f = Fixture()
        val id = f.repo.add("http://10.0.2.2:11434/v1", "", "llama")
        assertEquals("", f.repo.apiKey(id))
        assertEquals("не задан", f.repo.endpoints().single().apiKeyMasked)
    }
}
