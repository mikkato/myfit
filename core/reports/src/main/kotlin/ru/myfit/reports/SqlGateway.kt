package ru.myfit.reports

/**
 * Узкая абстракция исполнения SQL (замороженный паттерн «свой тип на модуль»:
 * `core/nutrition/.../SqlGateway.kt`, `core/health/.../SqlGateway.kt`,
 * `core/data/.../ProfileRepository.kt`). Production-адаптер — поверх MyFitDb
 * (делегат AppContainer, §5.4 п.4), host-тесты — sqlite-jdbc: collectors и
 * репозиторий живут в одном модуле без Robolectric.
 */
interface SqlGateway {
    fun exec(sql: String, args: List<Any?> = emptyList())

    /** Строки результата как списки колонок в порядке SELECT. */
    fun query(sql: String, args: List<Any?> = emptyList()): List<List<Any?>>

    fun lastInsertRowId(): Long =
        (query("SELECT last_insert_rowid()").first().first() as Number).toLong()
}
