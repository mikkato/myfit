package ru.myfit.health

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase

/**
 * Android-адаптер [SqlGateway] поверх SQLiteDatabase из MyFitDb
 * (копия паттерна `:core:nutrition.AndroidSqlGateway` — тот же контракт, свой тип).
 */
class AndroidSqlGateway(private val db: SQLiteDatabase) : SqlGateway {

    override fun exec(sql: String, args: List<Any?>) {
        db.execSQL(sql, args.toTypedArray())
    }

    override fun query(sql: String, args: List<Any?>): List<List<Any?>> =
        db.rawQuery(sql, args.map { it?.toString() }.toTypedArray()).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(List(c.columnCount) { i -> c.typedValue(i) })
                }
            }
        }

    /** Типизированное чтение колонки (у Android Cursor нет getObject). */
    private fun Cursor.typedValue(index: Int): Any? = when (getType(index)) {
        Cursor.FIELD_TYPE_NULL -> null
        Cursor.FIELD_TYPE_INTEGER -> getLong(index)
        Cursor.FIELD_TYPE_FLOAT -> getDouble(index)
        Cursor.FIELD_TYPE_STRING -> getString(index)
        Cursor.FIELD_TYPE_BLOB -> getBlob(index)
        else -> null
    }
}
