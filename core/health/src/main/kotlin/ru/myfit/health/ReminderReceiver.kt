package ru.myfit.health

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf

/**
 * Приёмник напоминаний (:core:health манифест, AMENDMENTS-V1.3 §C-2):
 * - [ReminderAlarm.ACTION_FIRE] — сработал exact-аларм: немедленно ставим тот
 *   же [ReminderWorker] once-воркером (unique `kind_exact`, REPLACE — повторный
 *   alarm за те же сутки дедупится в воркере по lastFired);
 * - `BOOT_COMPLETED` — AlarmManager-алармы после перезагрузки теряются,
 *   перепостановка отсюда по строкам ReminderStore (exact — только если
 *   пройдёт гейт [ReminderAlarm.canSchedule]; periodic-резерв WorkManager
 *   переживает reboot сам и здесь не переставляется).
 */
class ReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ReminderAlarm.ACTION_FIRE -> {
                val key = intent.getStringExtra(ReminderWorker.KEY_KIND) ?: return
                val kind = ReminderKind.fromKey(key) ?: return
                val request = OneTimeWorkRequestBuilder<ReminderWorker>()
                    .setInputData(workDataOf(ReminderWorker.KEY_KIND to kind.dbKey))
                    .build()
                WorkManager.getInstance(context)
                    .enqueueUniqueWork(kind.dbKey + "_exact", ExistingWorkPolicy.REPLACE, request)
            }
            Intent.ACTION_BOOT_COMPLETED -> rescheduleFromStore(context)
        }
    }

    /**
     * Boot-перепостановка exact-алармов по включённым строкам. Требует
     * gatewayProvider, установленный :app при boot; если проводки ещё нет —
     * тихо выходим (periodic-резерв живёт сам, точный догонится при следующем
     * старте приложения).
     */
    private fun rescheduleFromStore(context: Context) {
        val gateway = ReminderWorker.gatewayProvider?.invoke() ?: return
        runCatching {
            val store = ReminderStore(gateway)
            for (row in store.all()) {
                if (row.enabled) {
                    ReminderAlarm.scheduleAtNextTrigger(context, row.kind, row.timeLocal)
                }
            }
        }
    }
}
