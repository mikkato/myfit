package ru.myfit.health

import java.time.LocalDateTime

/**
 * Строка mf_reminders (ТЗ §4.15) + хранилище поверх [SqlGateway].
 * Дефолты тумблеров по ТЗ выключены до явного включения (UI §8.6 — тумблеры
 * в Настройках); время — 'HH:MM' локального.
 */
data class ReminderRow(val kind: ReminderKind, val enabled: Boolean, val timeLocal: String?)

class ReminderStore(private val gateway: SqlGateway) {

    fun all(): List<ReminderRow> =
        gateway.query("SELECT kind, enabled, time_local FROM mf_reminders")
            .mapNotNull { row ->
                val kind = ReminderKind.fromKey(row[0] as String) ?: return@mapNotNull null
                ReminderRow(kind, (row[1] as Number).toInt() != 0, row[2] as String?)
            }

    fun find(kind: ReminderKind): ReminderRow? =
        gateway.query(
            "SELECT kind, enabled, time_local FROM mf_reminders WHERE kind = ?",
            listOf(kind.dbKey),
        ).firstOrNull()?.let { row ->
            ReminderRow(kind, (row[1] as Number).toInt() != 0, row[2] as String?)
        }

    /** Upsert настройки напоминания (тумблер + время); timeLocal null → колонка NULL (дефолт kind). */
    fun set(kind: ReminderKind, enabled: Boolean, timeLocal: String?) {
        require(timeLocal == null || parseTimeLocal(timeLocal) != null) {
            "некорректное время напоминания: $timeLocal"
        }
        gateway.exec(
            "INSERT OR REPLACE INTO mf_reminders (kind, enabled, time_local) VALUES (?, ?, ?)",
            listOf(kind.dbKey, if (enabled) 1 else 0, timeLocal),
        )
    }
}

/**
 * Чистое правило срабатывания для daily-периодической доставки WorkManager
 * (ТЗ §4.15: периодический запуск, не exact alarm): сработать, если локальное
 * время уже наступило/настало сегодня И сегодня ещё не срабатывали.
 * [now] — локальное время момента; [lastFiredDay] — 'YYYY-MM-DD' последнего
 * срабатывания (или null).
 */
fun shouldFireToday(time: java.time.LocalTime, now: LocalDateTime, lastFiredDay: String?): Boolean {
    val triggerToday = LocalDateTime.of(now.toLocalDate(), time)
    if (now < triggerToday) return false
    return lastFiredDay != now.toLocalDate().toString()
}
