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
import ru.myfit.data.SettingsKv
import ru.myfit.health.ReminderKind
import ru.myfit.health.ReminderLastFiredStore
import ru.myfit.health.ReminderLogic
import ru.myfit.health.ReminderNotifier
import ru.myfit.health.ReminderScheduler
import ru.myfit.health.ReminderStore
import ru.myfit.health.ReminderWorker
import ru.myfit.health.SqlGateway

/**
 * Проводка напоминаний mf_reminders из :app (ТЗ §4.15, AMENDMENTS-V1.3 §C):
 * gatewayProvider и lastFiredStore (SettingsKv — дедуп переживает kill, §C-2)
 * воркера, notifier (два канала: обычный `mf_reminders` для «Ужин»/«Взвеситься»
 * и мягкий `mf_reminders_soft` IMPORTANCE_LOW для воды/движения, §C-4) и
 * дефолтная постановка расписания (periodic-резерв + exact-гибрид внутри
 * ReminderScheduler.schedule). Нейтральные тексты без трек-фрейминга (§4.15),
 * POST_NOTIFICATIONS-гейт (Android 13+) — тихий skip, не краш.
 */
object ReminderWiring {

    const val CHANNEL_ID = ReminderLogic.CHANNEL_DEFAULT
    const val SOFT_CHANNEL_ID = ReminderLogic.CHANNEL_SOFT

    fun install(context: Context, gateway: SqlGateway, container: AppContainer) {
        ReminderWorker.gatewayProvider = { gateway }
        ReminderWorker.lastFiredStore = KvLastFiredStore(container.settings)
        ReminderScheduler.notifier = NotificationReminderNotifier(context)
        runCatching {
            val store = ReminderStore(gateway)
            ensureDefaults(store)
            ReminderScheduler.scheduleDefaults(context, store)
        }
    }

    /**
     * Дефолты ТЗ §4.15 + §C-3: все строки выключены до явного включения
     * (UI-DOC §8.6), время — дефолт kind. Идемпотентно (INSERT OR REPLACE по
     * отсутствующим kind — так новые WATER_LOG/WORKOUT_LOG появляются и у
     * существующих установок без миграции схемы, CHECK в mf_reminders нет).
     */
    fun ensureDefaults(store: ReminderStore) {
        for (kind in ReminderKind.entries) {
            if (store.find(kind) == null) store.set(kind, enabled = false, timeLocal = null)
        }
    }

    /** Оба канала идемпотентно (паттерн StepCounterService.ensureChannel). */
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
        if (nm.getNotificationChannel(SOFT_CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    SOFT_CHANNEL_ID,
                    "Мягкие напоминания myfit",
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
        }
    }
}

/** Дедуп lastFired в SettingsKv (`reminder_last_fired_<kind>` = 'YYYY-MM-DD'). */
class KvLastFiredStore(private val kv: SettingsKv) : ReminderLastFiredStore {
    override fun day(kind: ReminderKind): String? =
        kv.getString(ReminderLogic.lastFiredKey(kind), null)

    override fun mark(kind: ReminderKind, day: String) {
        kv.putString(ReminderLogic.lastFiredKey(kind), day)
    }
}

/**
 * Показ уведомлений напоминаний (реализует [ReminderNotifier], интерфейс из
 * :core:health): канал по виду ([ReminderLogic.channelFor], §C-4), тап —
 * MainActivity с EXTRA_OPEN_DIARY (Дневник) или EXTRA_OPEN_WEIGH_IN
 * (диалог «Взвеситься»), гейт POST_NOTIFICATIONS.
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
            // (отдельная экстра); вода/движение — Дневник, как ужин.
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
            // §C-3: мягкие ритуалы без давления (учёта воды/тренировок в v1 нет).
            ReminderKind.WATER_LOG -> "Не забудьте про воду" to NOTIF_WATER
            ReminderKind.WORKOUT_LOG -> "Время немного подвигаться" to NOTIF_WORKOUT
        }
        val notification: Notification =
            NotificationCompat.Builder(context, ReminderLogic.channelFor(kind))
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
        const val NOTIF_WATER = 4303
        const val NOTIF_WORKOUT = 4304
    }
}
