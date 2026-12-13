package ru.myfit.health

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import java.time.ZoneId

/**
 * Exact-гибрид доставки напоминаний (AMENDMENTS-V1.3 §C-2, research §7 вариант 2):
 * `setExactAndAllowWhileIdle(RTC_WAKEUP)` на точку + существующий WorkManager
 * periodic UNIQUE как резерв (ТЗ §4.15 допускает оба). `USE_EXACT_ALARM` не
 * используется. Гейт `canScheduleExactAlarms()` (API 31+, = minSdk): при
 * отказе системы — тихая деградация на periodic-окно, запрос разрешения
 * из кода не поднимается (решение родителя — проводка :app).
 *
 *Alarm будит процесс через [ReminderReceiver], тот немедленно ставит тот же
 * [ReminderWorker] once-воркером; дедуп «раз в сутки» — в воркере
 * ([ReminderLogic.shouldNotify], lastFired в SettingsKv :app).
 */
object ReminderAlarm {

    /** Действие «сработал exact-аларм вида» (эксплицитный broadcast себе). */
    const val ACTION_FIRE = "ru.myfit.health.action.REMINDER_FIRE"

    /** База requestCode PendingIntent, чтобы не коллизировать с прочими в :app. */
    private const val REQ_BASE = 4300

    /** Есть ли грант на exact (SCHEDULE_EXACT_ALARM); false — деградация на periodic. */
    fun canSchedule(context: Context): Boolean =
        alarmManager(context)?.canScheduleExactAlarms() == true

    /**
     * Постановка точного аларма на ближайший [nextTriggerMs] вида [kind]
     * (перепостановка идемпотентна — один PendingIntent на kind). Возвращает
     * false, если гейт `canScheduleExactAlarms()` не пройден (тихий резерв —
     * periodic-воркер, уже стоящий в [ReminderScheduler.schedule]).
     */
    fun scheduleAtNextTrigger(context: Context, kind: ReminderKind, timeLocal: String?): Boolean {
        val am = alarmManager(context) ?: return false
        if (!canSchedule(context)) return false
        val zone = ZoneId.systemDefault()
        val triggerAt = nextTriggerMs(kind, timeLocal, System.currentTimeMillis(), zone)
        runCatching {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent(context, kind))
        }.onFailure { return false }
        return true
    }

    /** Снятие аларма вида (выключение тумблера). */
    fun cancel(context: Context, kind: ReminderKind) {
        alarmManager(context)?.cancel(pendingIntent(context, kind))
    }

    private fun alarmManager(context: Context): AlarmManager? =
        context.getSystemService(AlarmManager::class.java)

    private fun pendingIntent(context: Context, kind: ReminderKind): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java)
            .setAction(ACTION_FIRE)
            .putExtra(ReminderWorker.KEY_KIND, kind.dbKey)
        return PendingIntent.getBroadcast(
            context,
            REQ_BASE + kind.ordinal,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
