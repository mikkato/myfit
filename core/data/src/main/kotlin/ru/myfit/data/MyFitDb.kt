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
        // Идемпотентный прогон ВСЕГО набора statements при любом апгрейде:
        // таблицы, добавленные в MyFitSchemaV01 после релиза (sleep_daily,
        // vitals_daily, water_log…), достраиваются у всех существующих БД
        // (CREATE IF NOT EXISTS; раньше ветка oldVersion<1 их пропускала).
        MyFitSchemaV01.statements.forEach { db.execSQL(it) }
        // V2 (13.12): profiles.name для приветствия/отчётов. SQLite не знает
        // ADD COLUMN IF NOT EXISTS — повторяемая попытка ловится Duplicate column.
        if (oldVersion < 2) {
            try {
                db.execSQL("ALTER TABLE profiles ADD COLUMN name TEXT")
            } catch (_: android.database.sqlite.SQLiteException) {
                // колонка уже есть (например, свежая V01-таблица V2-приложения)
            }
        }
        // V3 (13.12): water_log — вода за сутки (Дашборд Дневника). Таблица новая,
        // CREATE IF NOT EXISTS идемпотентен — try/catch не нужен (в отличие от
        // ALTER-колонки V2). DDL дублирует MyFitSchemaV01 (прецедент V2-профиля).
        if (oldVersion < 3) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS water_log (
                    day        TEXT PRIMARY KEY,
                    ml         INTEGER NOT NULL DEFAULT 0 CHECK (ml >= 0),
                    updated_at INTEGER NOT NULL
                )
                """.trimIndent(),
            )
        }
        // V5 (17.12): products.category — ALTER не знает IF NOT EXISTS, повторяемая
        // попытка ловится SQLiteException (прецедент ALTER-колонки V2).
        if (oldVersion < 5) {
            try {
                db.execSQL("ALTER TABLE products ADD COLUMN category TEXT")
            } catch (_: android.database.sqlite.SQLiteException) {
                // колонка уже есть (например, свежая база добилась повторным прогоном)
            }
        }
    }

    companion object {
        const val DATABASE_NAME = "myfit.db"
        // V4 (13.12): ai_usage — учёт токенов ИИ. Таблица новая, CREATE IF NOT
        // EXISTS идемпотентен — полный прогон statements в onUpgrade достраивает
        // её у всех существующих БД (отдельная ветка oldVersion<4 не нужна,
        // в отличие от ALTER-колонки V2).
        const val VERSION = 5
    }
}
