package ru.myfit.nutrition

/**
 * Узкая абстракция исполнения SQL (М1): production-адаптер — поверх
 * android SQLiteDatabase ([AndroidSqlGateway]), host-тесты — поверх sqlite-jdbc.
 * Благодаря ей DiaryRepository и его тесты живут в одном plain-модуле без
 * Robolectric (заморожено ТЗ §3.3: plain android.library, чистые функции JVM-тестируемы).
 */
interface SqlGateway {
    fun exec(sql: String, args: List<Any?> = emptyList())

    /** Строки результата как списки колонок в порядке SELECT. */
    fun query(sql: String, args: List<Any?> = emptyList()): List<List<Any?>>

    fun lastInsertRowId(): Long =
        (query("SELECT last_insert_rowid()").first().first() as Number).toLong()
}
