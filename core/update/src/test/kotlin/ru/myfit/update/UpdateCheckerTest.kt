package ru.myfit.update

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Матрица UpdateChecker на фейковом транспорте: сравнение версий
 * (1.4.0>1.3.2, 1.10>1.9, равенство, пре-релиз), разбор JSON-релиза,
 * ошибки (сеть/404/rate-limit/битый JSON/нет APK-ассета).
 */
class UpdateCheckerTest {

    private fun fake(status: Int = 200, body: String = "") = HttpGet { HttpReply(status, body) }

    private fun releaseJson(
        tag: String,
        assets: String,
        name: String = "Сборка $tag",
        body: String = "Исправления",
        publishedAt: String = "2026-12-01T10:00:00Z",
    ) = """
        {"tag_name":"$tag","name":"$name","body":"$body","published_at":"$publishedAt",
         "assets":$assets}
    """.trimIndent()

    private val apkAsset =
        """[{"name":"app-release.apk","browser_download_url":"https://gh/myfit.apk","size":5242880}]"""

    // ── semver ───────────────────────────────────────────────────────────────

    @Test
    fun `версия 1-4-0 новее 1-3-2 — UpdateAvailable с поллями релиза`() = runTest {
        val checker = UpdateChecker(fake(body = releaseJson("v1.4.0", apkAsset)))
        val r = checker.check("1.3.2")
        assertTrue(r is UpdateCheckResult.UpdateAvailable)
        val up = r as UpdateCheckResult.UpdateAvailable
        assertEquals("1.4.0", up.version)
        assertEquals("Сборка v1.4.0", up.title)
        assertEquals("Исправления", up.notes)
        assertEquals("https://gh/myfit.apk", up.apkAssetUrl)
        assertEquals(5_242_880L, up.apkSizeBytes)
        assertEquals("2026-12-01T10:00:00Z", up.publishedAt)
    }

    @Test
    fun `версия 1-10 новее 1-9 — числовое сравнение частей`() = runTest {
        val checker = UpdateChecker(fake(body = releaseJson("v1.10.0", apkAsset)))
        assertTrue(checker.check("1.9.0") is UpdateCheckResult.UpdateAvailable)
    }

    @Test
    fun `равенство версий (v-префикс терпим) — UpToDate`() = runTest {
        val checker = UpdateChecker(fake(body = releaseJson("v1.3.2", apkAsset)))
        assertEquals(UpdateCheckResult.UpToDate, checker.check("1.3.2"))
        assertEquals(UpdateCheckResult.UpToDate, checker.check("v1.3.2"))
    }

    @Test
    fun `старый релиз не предлагаем — UpToDate`() = runTest {
        val checker = UpdateChecker(fake(body = releaseJson("v1.2.0", apkAsset)))
        assertEquals(UpdateCheckResult.UpToDate, checker.check("1.3.2"))
    }

    @Test
    fun `пре-релиз того же ядра не считается новее`() = runTest {
        val checker = UpdateChecker(fake(body = releaseJson("v1.4.0-beta1", apkAsset)))
        assertEquals(UpdateCheckResult.UpToDate, checker.check("1.4.0"))
        // но относительно 1.3.9 бета — всё же новее ядром
        assertTrue(checker.check("1.3.9") is UpdateCheckResult.UpdateAvailable)
    }

    @Test
    fun `SemVer-compare — части, длина, пре-релизы, мусор`() {
        assertTrue(SemVer.isUpdate("1.10", "1.9.5"))
        assertTrue(SemVer.isUpdate("v2.0.0", "1.99.99"))
        assertFalse(SemVer.isUpdate("1.4.0", "1.4"))
        assertFalse(SemVer.isUpdate("1.4.0-beta", "1.4.0"))
        assertTrue(SemVer.isUpdate("1.4.1-beta", "1.4.0"))
        assertFalse(SemVer.isUpdate("мусор", "1.4.0"))
        assertFalse(SemVer.isUpdate("1.4.0", "не версия"))
        assertEquals(listOf(1, 3, 2), SemVer.parse("v1.3.2+build7")?.numbers)
        assertEquals("beta1", SemVer.parse("1.3.2-beta1")?.preRelease)
        assertNull(SemVer.parse("1..3"))
        assertNull(SemVer.parse(""))
        // build-метаданные игнорируются (semver §10)
        assertEquals(0, SemVer.compare(SemVer.parse("1.0+7")!!, SemVer.parse("1.0+9")!!))
    }

    // ── ошибки ───────────────────────────────────────────────────────────────

    @Test
    fun `сетевое исключение — CheckFailed с русской причиной`() = runTest {
        val checker = HttpGet { throw java.io.IOException("no route") }.let { UpdateChecker(it) }
        val r = checker.check("1.0.0")
        assertTrue(r is UpdateCheckResult.CheckFailed)
        assertTrue((r as UpdateCheckResult.CheckFailed).reason.contains("интернет"))
    }

    @Test
    fun `404 — релизы не найдены`() = runTest {
        val r = UpdateChecker(fake(status = 404)).check("1.0.0")
        assertTrue(r is UpdateCheckResult.CheckFailed)
        assertTrue((r as UpdateCheckResult.CheckFailed).reason.contains("не найдены"))
    }

    @Test
    fun `rate-limit 403 — лимит запросов GitHub`() = runTest {
        val r = UpdateChecker(fake(status = 403, body = """{"message":"API rate limit exceeded"}"""))
            .check("1.0.0")
        assertTrue(r is UpdateCheckResult.CheckFailed)
        assertTrue((r as UpdateCheckResult.CheckFailed).reason.contains("лимит"))
    }

    @Test
    fun `битый JSON — CheckFailed без исключения`() = runTest {
        val r = UpdateChecker(fake(body = "<html>не JSON</html>")).check("1.0.0")
        assertTrue(r is UpdateCheckResult.CheckFailed)
        assertTrue((r as UpdateCheckResult.CheckFailed).reason.contains("некорректн"))
    }

    @Test
    fun `релиз без APK-ассета — CheckFailed`() = runTest {
        val body = releaseJson("v9.9.9", """[{"name":"notes.txt","browser_download_url":"https://gh/n.txt","size":10}]""")
        val r = UpdateChecker(fake(body = body)).check("1.0.0")
        assertTrue(r is UpdateCheckResult.CheckFailed)
        assertTrue((r as UpdateCheckResult.CheckFailed).reason.contains("APK"))
    }

    @Test
    fun `ассет без size — apkSizeBytes = минус1,прочие поля в порядке`() = runTest {
        val body = releaseJson(
            "v2.0.0",
            """[{"name":"myfit.apk","browser_download_url":"https://gh/a.apk"}]""",
        )
        val up = UpdateChecker(fake(body = body)).check("1.0.0") as UpdateCheckResult.UpdateAvailable
        assertEquals(-1L, up.apkSizeBytes)
    }

    // ── дата релиза ──────────────────────────────────────────────────────────

    @Test
    fun `дата релиза по-русски`() {
        assertEquals("1${'\u00A0'}декабря${'\u00A0'}2026", PublishedDateFormat.formatRu("2026-12-01T10:00:00Z"))
        assertEquals("13${'\u00A0'}декабря${'\u00A0'}2026", PublishedDateFormat.formatRu("2026-12-13T23:59:59Z"))
        assertNull(PublishedDateFormat.formatRu("вчера"))
        assertNull(PublishedDateFormat.formatRu("2026-13-01T10:00:00Z"))
    }
}
