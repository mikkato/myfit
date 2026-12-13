package ru.myfit.health

/**
 * Узкая абстракция исполнения SQL (паттерн `:core:nutrition.SqlGateway`,
 * продублирована сюда сознательно: health не зависит от nutrition, а общие
 * файлы/чужие модули трогать нельзя — отклонение зафиксировано в отчёте).
 * Production-адаптер — [AndroidSqlGateway] поверх MyFitDb, host-тесты — sqlite-jdbc.
 */
interface SqlGateway {
    fun exec(sql: String, args: List<Any?> = emptyList())

    /** Строки результата как списки колонок в порядке SELECT. */
    fun query(sql: String, args: List<Any?> = emptyList()): List<List<Any?>>
}
