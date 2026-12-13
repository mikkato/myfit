package ru.myfit.inference

/**
 * Журнал inference-контура (порт MaLog донора, упрощённый).
 *
 * `android.util.Log` в host-тестах — заглушка, бросающая исключение, поэтому
 * журнал идёт через переносимый приёмник: приложение навешивает sink на
 * logcat/файл, host-тесты подставляют свою функцию. Значения секретов в
 * журнал не пишут (политика ТЗ §10).
 */
object MfLog {

    /** (level, tag, message, cause) — приёмник журнала; null — журнал в никуда. */
    @Volatile
    var sink: ((String, String, String, Throwable?) -> Unit)? = null

    fun i(tag: String, message: String) = emit("I", tag, message, null)
    fun w(tag: String, message: String, error: Throwable? = null) = emit("W", tag, message, error)
    fun e(tag: String, message: String, error: Throwable? = null) = emit("E", tag, message, error)

    private fun emit(level: String, tag: String, message: String, error: Throwable?) {
        // При отсутствии приёмника — тихий no-op: библиотека не обязана
        // печатать в stdout пользователя; приложение включает вывод само.
        runCatching { sink?.invoke(level, tag, message, error) }
    }
}
