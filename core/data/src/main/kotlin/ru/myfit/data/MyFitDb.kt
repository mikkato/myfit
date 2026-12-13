package ru.myfit.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Единственный владелец локальной БД myfit.db (ТЗ §4): raw SQLiteOpenHelper
 * без Room/SQLDelight (паттерн портируется из MyAssist AgentDb), WAL, все DDL —
 * идемпотентный [MyFitSchemaV01].
 */
class MyFitDb(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DATABASE_NAME, null, VERSION) {

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        // Читатели не блокируют писателей (паттерн MyAssist AgentDb).
        db.enableWriteAheadLogging()
    }

    override fun onCreate(db: SQLiteDatabase) {
        // Идемпотентность (IF NOT EXISTS) обязательна: один и тот же список
        // исполняют onCreate и onUpgrade (host-тест перепроверяет повтор).
        MyFitSchemaV01.statements.forEach { db.execSQL(it) }
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // V01 — базовая схема: прогон того же идемпотентного набора достраивает
        // таблицы, созданные более ранней V01 без destructive fallback.
        if (oldVersion < 1) {
            MyFitSchemaV01.statements.forEach { db.execSQL(it) }
        }
        // V2 (13.12): profiles.name для приветствия/отчётов. SQLite не знает
        // ADD COLUMN IF NOT EXISTS — повторяемая попытка ловится Duplicate column.
        if (oldVersion < 2) {
            try {
                db.execSQL("ALTER TABLE profiles ADD COLUMN name TEXT")
            } catch (_: android.database.sqlite.SQLiteException) {
                // колонка уже есть (например, свежая V01-таблица V2-приложения)
            }
        }
    }

    companion object {
        const val DATABASE_NAME = "myfit.db"
        const val VERSION = 2
    }
}
