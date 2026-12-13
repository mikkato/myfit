package ru.myfit.log

import java.io.PrintWriter
import java.io.StringWriter
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Кольцевой файл-логгер (отладка, debug-only): два файла по [maxFileBytes]
 * в каталоге [dir] — активный `log/current.log` и архив `log/prev.log`;
 * переполнение активa ротацией (активный → архив, старый архив стирается).
 *
 * Строка: `2026-12-13 19:30:01.234 D/SKAN: текст` (локальное время, уровень
 * V/D/I/W/E, тег). Исключение дописывается стектрейсом продолжением записи.
 *
 * Вызывающий НЕ блокируется записью: строки уходят в неблокирующую очередь,
 * отдельный демон-поток пишет пачками. [flush] ждёт опустошения очереди
 * (тесты/перед чтением), [clear] сбрасывает и очередь, и файлы.
 * Потокобезопасен: запись/ротация/очистка сериализуются одним замком.
 */
class RingFileLogger(
    private val dir: Path,
    private val maxFileBytes: Long = DEFAULT_MAX_BYTES,
    /** Часы для метки времени (тесты подставляют детерминированные). */
    private val clock: () -> LocalDateTime = LocalDateTime::now,
) {

    private val queue = LinkedBlockingQueue<Runnable>()
    private val writerRunning = AtomicBoolean(false)

    /** true, пока писатель-поток жив (для корректного ожидания в [close]). */
    private val writerAlive = AtomicBoolean(false)
    private val writeLock = Any()

    @Volatile
    private var currentBytes = 0L

    private val activeFile: Path get() = dir.resolve(ACTIVE_NAME)
    private val archivedFile: Path get() = dir.resolve(ARCHIVED_NAME)

    /** Записать строку уровня [level] (`V`/`D`/`I`/`W`/`E`) с тегом и текстом. */
    fun append(level: Char, tag: String, message: String, throwable: Throwable? = null) {
        val entry = formatEntry(clock(), level, tag, message, throwable)
        ensureWriter()
        // Неблокирующая постановка: вызывающий никогда не ждёт диск.
        queue.offer(Runnable { writeEntry(entry) })
    }

    /** Дождаться, пока очередь будет записана на диск (для тестов и чтений). */
    fun flush(timeoutMs: Long = 5_000L) {
        val latch = CountDownLatch(1)
        ensureWriter()
        if (queue.offer(Runnable { latch.countDown() })) {
            latch.await(timeoutMs, TimeUnit.MILLISECONDS)
        }
        synchronized(writeLock) {
            // барьер в очереди гарантирует: всё, что было раньше него, записано;
            // этот захват закрывает гонку «писатель ещё внутри writeEntry».
        }
    }

    /** Весь журнал старым → новым (архив перед активным). */
    fun readAll(): String {
        flush()
        synchronized(writeLock) {
            val sb = StringBuilder()
            readInto(sb, archivedFile)
            readInto(sb, activeFile)
            return sb.toString()
        }
    }

    /** Сброс: очередь и оба файла в ноль. */
    fun clear() {
        queue.clear()
        synchronized(writeLock) {
            runCatching { Files.deleteIfExists(activeFile) }
            runCatching { Files.deleteIfExists(archivedFile) }
            currentBytes = 0L
        }
    }

    /** Суммарный размер журнала на диске, байт (после [flush]). */
    fun totalBytes(): Long {
        flush()
        synchronized(writeLock) {
            return sizeOf(activeFile) + sizeOf(archivedFile)
        }
    }

    /** Остановить писатель (тесты/выключение). Повторный [append] возобновит. */
    fun close() {
        if (!writerRunning.compareAndSet(true, false)) return
        queue.offer(Runnable { /* барьер: писатель допишет очередь и выйдет */ })
        // Ждём фактического выхода потока (writerAlive), а не сброса флага записи.
        val deadline = System.currentTimeMillis() + 2_000L
        while (writerAlive.get() && System.currentTimeMillis() < deadline) {
            Thread.sleep(5L)
        }
    }

    // ── внутреннее ───────────────────────────────────────────────────────────

    private fun ensureWriter() {
        if (writerRunning.get()) return
        synchronized(writeLock) {
            if (writerRunning.get()) return
            writerRunning.set(true)
            writerAlive.set(true)
            currentBytes = sizeOf(activeFile)
            Thread({
                try {
                    while (writerRunning.get()) {
                        val task = try {
                            queue.take()
                        } catch (e: InterruptedException) {
                            break
                        }
                        runCatching { task.run() }
                    }
                } finally {
                    writerRunning.set(false)
                    writerAlive.set(false)
                }
            }, "mf-ring-log").apply {
                isDaemon = true
                start()
            }
        }
    }

    private fun writeEntry(entry: String) = synchronized(writeLock) {
        val bytes = (entry + "\n").toByteArray(StandardCharsets.UTF_8)
        if (currentBytes > 0L && currentBytes + bytes.size > maxFileBytes) {
            rotateLocked()
        }
        runCatching {
            Files.createDirectories(dir)
            Files.write(activeFile, bytes, StandardOpenOption.CREATE, StandardOpenOption.APPEND)
            currentBytes += bytes.size
        }
    }

    /** Активный файл → архив; старый архив стирается. Вызывать под [writeLock]. */
    private fun rotateLocked() {
        runCatching { Files.deleteIfExists(archivedFile) }
        runCatching {
            Files.move(activeFile, archivedFile, StandardCopyOption.REPLACE_EXISTING)
        }
        currentBytes = 0L
    }

    private fun readInto(sb: StringBuilder, file: Path) {
        runCatching {
            if (Files.exists(file)) {
                sb.append(Files.readString(file, StandardCharsets.UTF_8))
            }
        }
    }

    private fun sizeOf(file: Path): Long =
        runCatching { if (Files.exists(file)) Files.size(file) else 0L }.getOrDefault(0L)

    companion object {
        /** ~512 КБ на файл, два файла — суммарный «кольцевой» бюджет ~1 МБ. */
        const val DEFAULT_MAX_BYTES = 512L * 1024L

        const val ACTIVE_NAME = "current.log"
        const val ARCHIVED_NAME = "prev.log"

        private val TIMESTAMP_FORMAT: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")

        /** `2026-12-13 19:30:01.234 D/SKAN: текст` (+ стектрейс, если есть). */
        fun formatEntry(
            at: LocalDateTime,
            level: Char,
            tag: String,
            message: String,
            throwable: Throwable? = null,
        ): String {
            val sb = StringBuilder(64)
            sb.append(TIMESTAMP_FORMAT.format(at)).append(' ').append(level)
                .append('/').append(tag).append(": ").append(message)
            if (throwable != null) {
                val sw = StringWriter()
                throwable.printStackTrace(PrintWriter(sw))
                sb.append('\n').append(sw.toString().trimEnd())
            }
            return sb.toString()
        }
    }
}
