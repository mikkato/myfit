package ru.myfit.log

import ru.myfit.inference.MfLog
import java.nio.file.Path

/**
 * Фасад отладочного журнала (debug-only). Флаг [enabled] ПЕРЕДАЁТСЯ в [init]
 * извне (`BuildConfig.DEBUG` живёт в :app и здесь не упоминается): когда
 * false — v/d/i/w/e читают один @Volatile Boolean и выходят, О(1) без
 * аллокаций.
 *
 * [init] дополнительно навешивает fan-out на журнал inference-контура
 * ([MfLog.sink]) цепочкой: прежний приёмник (logcat-приёмник приложения)
 * сохраняется и вызывается первым — сигнатуры вызовов MfLog не меняются.
 *
 * Точки встраивания, куда родитель может вести тем же фасадом: сеть
 * RemoteChatClient.post, probe эндпоинта, миграции БД, каскад товара,
 * распознавание сканера, синхронизация.
 */
object MfDebugLog {

    /** Кольцевый журнал на диске; null до [init] или при enabled=false. */
    @Volatile
    private var logger: RingFileLogger? = null

    /** гейт О(1): false — все методы no-op. */
    @Volatile
    private var enabled: Boolean = false

    /**
     * Включить журнал в каталоге [dir] (например `File(context.filesDir, "log").toPath()`).
     * [enabled] = `BuildConfig.DEBUG` из :app; false — no-op, файлы не создаются.
     * Повторный вызов пересоздаёт журнал (смена каталога/флага).
     */
    @Synchronized
    fun init(dir: Path, enabled: Boolean) {
        logger?.close()
        logger = if (enabled) RingFileLogger(dir) else null
        this.enabled = enabled
        unchainInferenceSink()
        if (enabled) chainInferenceSink()
    }

    /** Выключить (тесты/остановка): писатель останавливается, файл цел. */
    @Synchronized
    fun shutdown() {
        enabled = false
        logger?.close()
        logger = null
        unchainInferenceSink()
    }

    fun v(tag: String, msg: String, throwable: Throwable? = null) = log('V', tag, msg, throwable)
    fun d(tag: String, msg: String, throwable: Throwable? = null) = log('D', tag, msg, throwable)
    fun i(tag: String, msg: String, throwable: Throwable? = null) = log('I', tag, msg, throwable)
    fun w(tag: String, msg: String, throwable: Throwable? = null) = log('W', tag, msg, throwable)
    fun e(tag: String, msg: String, throwable: Throwable? = null) = log('E', tag, msg, throwable)

    /** Весь журнал старым → новым ('' когда выключен/пуст). */
    fun readAll(): String = logger?.readAll().orEmpty()

    /** Очистить журнал (файлы и очередь). */
    fun clear() {
        logger?.clear()
    }

    /** Суммарный размер журнала, байт. */
    fun totalBytes(): Long = logger?.totalBytes() ?: 0L

    /** Только что очередь на диск (тесты). */
    fun flush() {
        logger?.flush()
    }

    private fun log(level: Char, tag: String, msg: String, throwable: Throwable?) {
        if (!enabled) return
        logger?.append(level, tag, msg, throwable)
    }

    /** fan-out: прежний sink MfLog вызывается первым, файл — вторым. */
    private fun chainInferenceSink() {
        val previous = MfLog.sink
        val wrapper: (String, String, String, Throwable?) -> Unit = { level, tag, message, error ->
            runCatching { previous?.invoke(level, tag, message, error) }
            log(level[0], tag, message, error)
        }
        chainedPrevious = previous
        ourSink = wrapper
        MfLog.sink = wrapper
    }

    /** Снять свою обёртку с MfLog.sink, вернуть прежний приёмник (если он наш). */
    private fun unchainInferenceSink() {
        val ours = ourSink ?: return
        if (MfLog.sink === ours) MfLog.sink = chainedPrevious
        ourSink = null
        chainedPrevious = null
    }

    @Volatile
    private var ourSink: ((String, String, String, Throwable?) -> Unit)? = null

    @Volatile
    private var chainedPrevious: ((String, String, String, Throwable?) -> Unit)? = null
}
