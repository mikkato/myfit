package ru.myfit

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import ru.myfit.health.ReminderKind
import ru.myfit.health.ReminderNotifier
import ru.myfit.health.ReminderScheduler
import ru.myfit.health.ReminderStore
import ru.myfit.health.ReminderWorker
import ru.myfit.health.SqlGateway

/**
 * Проводка напоминаний mf_reminders из :app (ТЗ §4.15): gatewayProvider воркера,
 * notifier (уведомления «Запишите ужин» / «Взвеситесь», тап → Дневник) и дефолтная
 * постановка расписания WorkManager. Нейтральные тексты без трек-фрейминга
 * (§4.15), POST_NOTIFICATIONS-гейт (Android 13+) — тихий skip, не краш.
 */
object ReminderWiring {

    const val CHANNEL_ID = "mf_reminders"

    fun install(context: Context, gateway: SqlGateway, container: AppContainer) {
        ReminderWorker.gatewayProvider = { gateway }
        ReminderScheduler.notifier = NotificationReminderNotifier(context)
        runCatching {
            val store = ReminderStore(gateway)
            ensureDefaults(store)
            ReminderScheduler.scheduleDefaults(context, store)
        }
    }

    /**
     * Дефолты ТЗ §4.15: обе строки выключены до явного включения (UI-DOC §8.6),
     * время — дефолт kind. Идемпотентно (INSERT OR REPLACE по отсутствующим kind).
     */
    fun ensureDefaults(store: ReminderStore) {
        for (kind in ReminderKind.entries) {
            if (store.find(kind) == null) store.set(kind, enabled = false, timeLocal = null)
        }
    }

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService<NotificationManager>() ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Напоминания myfit",
                    NotificationManager.IMPORTANCE_DEFAULT,
                ),
            )
        }
    }
}

/**
 * Показ уведомлений напоминаний (реализует [ReminderNotifier], интерфейс из
 * :core:health): канал `mf_reminders`, тап — MainActivity с EXTRA_OPEN_DIARY
 * (Дневник), гейт POST_NOTIFICATIONS.
 */
class NotificationReminderNotifier(private val context: Context) : ReminderNotifier {

    override fun show(kind: ReminderKind) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        ReminderWiring.ensureChannel(context)
        val intent = Intent(context, MainActivity::class.java)
            // M4-A: тап weigh_in открывает Дневник + диалог «Взвеситься»
            // (отдельная экстра), dinner_log — как раньше, Дневник.
            .putExtra(
                if (kind == ReminderKind.WEIGH_IN) {
                    MainActivity.EXTRA_OPEN_WEIGH_IN
                } else {
                    MainActivity.EXTRA_OPEN_DIARY
                },
                true,
            )
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val pi = PendingIntent.getActivity(context, kind.ordinal, intent, flags)
        val (title, id) = when (kind) {
            ReminderKind.DINNER_LOG -> "Запишите ужин" to NOTIF_DINNER
            ReminderKind.WEIGH_IN -> "Взвесьтесь" to NOTIF_WEIGH_IN
        }
        val notification: Notification = NotificationCompat.Builder(context, ReminderWiring.CHANNEL_ID)
            .setContentTitle(title)
            .setSmallIcon(ru.myfit.health.R.drawable.mf_health_notification_icon)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .build()
        context.getSystemService<NotificationManager>()
            ?.notify(id, notification)
    }

    companion object {
        const val NOTIF_DINNER = 4301
        const val NOTIF_WEIGH_IN = 4302
    }
}
