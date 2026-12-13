package ru.myfit.log

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.time.LocalDateTime
import java.util.Comparator
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Хост-тесты кольцевого логгера и фасада: формат строки, порядок, ротация,
 * clear, параллельная запись, no-op при enabled=false, fan-out MfLog.
 */
class RingFileLoggerTest {

    private val dirs = mutableListOf<java.nio.file.Path>()

    @After
    fun tearDown() {
        dirs.forEach { d ->
            runCatching {
                Files.walk(d).sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
            }
        }
        MfDebugLog.shutdown()
        ru.myfit.inference.MfLog.sink = null
    }

    private fun tempDir(): java.nio.file.Path =
        Files.createTempDirectory("mf-ring-log").also { dirs.add(it) }

    /** Часы, шагающие на миллисекунду — детерминированный порядок меток. */
    private class Ticker(start: LocalDateTime) {
        private var t = start
        fun next(): LocalDateTime = t.also { t = it.plusNanos(1_000_000L) }
    }

    @Test
    fun `формат строки уровня тега и текста`() {
        val entry = RingFileLogger.formatEntry(
            LocalDateTime.of(2026, 12, 13, 19, 30, 1, 234_000_000),
            'D', "SKAN", "текст",
        )
        assertEquals("2026-12-13 19:30:01.234 D/SKAN: текст", entry)
    }

    @Test
    fun `throwable дописывается стектрейсом`() {
        val dir = tempDir()
        val logger = RingFileLogger(dir)
        logger.append('E', "СЕТЬ", "сбой", IllegalStateException("нет связи"))
        logger.flush()
        val text = logger.readAll()
        assertTrue(text.contains("E/СЕТЬ: сбой"))
        assertTrue(text.contains("IllegalStateException: нет связи"))
        assertTrue(text.contains("at "))
    }

    @Test
    fun `порядок строк старый новым`() {
        val dir = tempDir()
        val ticker = Ticker(LocalDateTime.of(2026, 12, 13, 10, 0))
        val logger = RingFileLogger(dir, clock = { ticker.next() })
        repeat(50) { logger.append('D', "ПОР", "запись $it") }
        val lines = logger.readAll().trim().lines()
        assertEquals(50, lines.size)
        assertEquals("запись 0", lines.first().substringAfter(": "))
        assertEquals("запись 49", lines.last().substringAfter(": "))
    }

    @Test
    fun `ротация — архив older, лимит соблюдён`() {
        val dir = tempDir()
        val ticker = Ticker(LocalDateTime.of(2026, 12, 13, 10, 0))
        // Крошечный лимит — много ротаций на длинной строке.
        val logger = RingFileLogger(dir, maxFileBytes = 400L, clock = { ticker.next() })
        repeat(20) { logger.append('I', "РОТ", "многомиллионная строка номер $it для ротации") }
        logger.flush()

        val active = dir.resolve(RingFileLogger.ACTIVE_NAME)
        val archived = dir.resolve(RingFileLogger.ARCHIVED_NAME)
        assertTrue("активный файл существует", Files.exists(active))
        assertTrue("после переполнения есть архив", Files.exists(archived))
        assertTrue(Files.size(active) <= 400L)
        assertTrue(Files.size(archived) <= 400L)

        // oldest-first: последняя запись — в активном, причём архив идёт раньше.
        val text = logger.readAll()
        assertTrue(text.contains("номер 19"))
        val archivedText = Files.readString(archived)
        val activeText = Files.readString(active)
        val firstInActive = activeText.trim().lines().first()
        val lastInArchived = archivedText.trim().lines().last()
        assertTrue(
            "архив старее активного",
            lastInArchived < firstInActive, // метки времени возрастают лексикографически
        )
    }

    @Test
    fun `clear обнуляет журнал`() {
        val dir = tempDir()
        val logger = RingFileLogger(dir)
        repeat(10) { logger.append('W', "ЧИСТ", "мусор $it") }
        logger.flush()
        assertTrue(logger.readAll().isNotBlank())
        logger.clear()
        assertEquals("", logger.readAll())
        assertEquals(0L, logger.totalBytes())
        // После очистки запись продолжается.
        logger.append('D', "ЧИСТ", "после очистки")
        assertEquals("после очистки", logger.readAll().trim().substringAfter(": "))
    }

    @Test
    fun `параллельная запись — ни одна строка не потеряна`() {
        val dir = tempDir()
        val logger = RingFileLogger(dir, maxFileBytes = Long.MAX_VALUE / 2L)
        val pool = Executors.newFixedThreadPool(8)
        repeat(8) { thread ->
            pool.execute {
                repeat(100) { i -> logger.append('D', "ПАРА", "т$thread-и$i") }
            }
        }
        pool.shutdown()
        assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS))
        val lines = logger.readAll().trim().lines()
        assertEquals(800, lines.size)
        // Каждый поток оставил ровно свои 100 записей.
        repeat(8) { thread ->
            assertEquals(100, lines.count { it.contains("т$thread-") })
        }
    }

    @Test
    fun `фасад — no-op при enabled false и запись при true`() {
        val off = tempDir()
        MfDebugLog.init(off, enabled = false)
        MfDebugLog.d("ТЕСТ", "не должно попасть")
        MfDebugLog.flush()
        assertEquals("", MfDebugLog.readAll())
        assertFalse(Files.exists(off.resolve(RingFileLogger.ACTIVE_NAME)))

        val on = tempDir()
        MfDebugLog.init(on, enabled = true)
        MfDebugLog.w("ТЕСТ", "записано", null)
        MfDebugLog.e("ТЕСТ", "сбой", RuntimeException("авария"))
        MfDebugLog.flush()
        val text = MfDebugLog.readAll()
        assertTrue(text.contains("W/ТЕСТ: записано"))
        assertTrue(text.contains("E/ТЕСТ: сбой"))
        assertTrue(text.contains("RuntimeException: авария"))
    }

    @Test
    fun `fan-out — строки MfLog попадают в файл без потери прежнего sink`() {
        val dir = tempDir()
        val forwarded = mutableListOf<String>()
        ru.myfit.inference.MfLog.sink = { level, tag, message, _ ->
            forwarded += "$level/$tag: $message"
        }
        MfDebugLog.init(dir, enabled = true)
        ru.myfit.inference.MfLog.i("СЕТЬ", "запрос отправлен")
        ru.myfit.inference.MfLog.e("СЕТЬ", "ответ не пришёл", null)
        MfDebugLog.flush()

        val text = MfDebugLog.readAll()
        assertTrue(text.contains("I/СЕТЬ: запрос отправлен"))
        assertTrue(text.contains("E/СЕТЬ: ответ не пришёл"))
        // Прежний приёмник приложения продолжает вызываться.
        assertEquals(listOf("I/СЕТЬ: запрос отправлен", "E/СЕТЬ: ответ не пришёл"), forwarded)
    }

    @Test
    fun `повторный init не множит слои fan-out`() {
        val dir = tempDir()
        val forwarded = mutableListOf<String>()
        ru.myfit.inference.MfLog.sink = { _, _, message, _ -> forwarded += message }
        MfDebugLog.init(dir, enabled = true)
        MfDebugLog.init(tempDir(), enabled = true)
        ru.myfit.inference.MfLog.i("ФАН", "один раз")
        MfDebugLog.flush()
        assertEquals(listOf("один раз"), forwarded)
    }
}
