package ru.myfit.health

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/**
 * Напоминания mf_reminders (ТЗ §4.15, AMENDMENTS-V1.3 §C): доставка — гибрид
 * `AlarmManager.setExactAndAllowWhileIdle` на точку ([ReminderAlarm]) через
 * [ReminderReceiver] + WorkManager daily-periodic как резерв (окно ~15 мин).
 * Оба пути приходят сюда; правило [ReminderLogic.shouldNotify] с lastFired в
 * [lastFiredStore] (SettingsKv из :app) даёт ровно ОДНО уведомление за сутки,
 * даже если alarm и periodic-резерв разбудили воркер дважды.
 *
 * После срабатывания exact-будильник переставляется на следующие сутки
 * ([ReminderAlarm.scheduleAtNextTrigger]); без гранта exact гейт тихо
 * возвращает false и остаётся periodic-резерв (запрос разрешения — не здесь).
 *
 * Показ уведомления и клик-навигация — ответственность :app через
 * [ReminderNotifier] (паттерн зависимости как [ReminderLastFiredStore]).
 */
class ReminderWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val kind = inputData.getString(KEY_KIND)?.let { ReminderKind.fromKey(it) } ?: return Result.failure()
        val notifier = ReminderScheduler.notifier ?: return Result.retry()
        val store = gatewayProvider?.let { ReminderStore(it()) } ?: return Result.retry()
        val row = store.find(kind) ?: return Result.success() // напоминание удалено
        if (!row.enabled) return Result.success()
        val time = parseTimeLocal(row.timeLocal) ?: java.time.LocalTime.parse(kind.defaultTime)
        val zone = ZoneId.systemDefault()
        val now = LocalDateTime.now(zone)
        val today = now.toLocalDate().toString()
        if (ReminderLogic.shouldNotify(time, now, lastFiredDay(kind))) {
            notifier.show(kind)
            markFired(kind, today)
        }
        // Exact-цикл: после суточного срабатывания будимся завтра в то же время
        // (periodic UNIQUE остаётся резервом и переставляется ReminderScheduler).
        ReminderAlarm.scheduleAtNextTrigger(applicationContext, kind, row.timeLocal)
        return Result.success()
    }

    /** lastFired: SettingsKv (:app) переживает kill; in-process — резерв. */
    private fun lastFiredDay(kind: ReminderKind): String? =
        lastFiredStore?.day(kind) ?: lastFired[kind]

    private fun markFired(kind: ReminderKind, day: String) {
        lastFired[kind] = day
        lastFiredStore?.mark(kind, day)
    }

    companion object {
        const val KEY_KIND = "kind"

        /**
         * In-process резерв дедупа, если :app не поставил [lastFiredStore]
         * (TODO(M4) закрыт переносом в SettingsKv — §C-2; карта осталась
         * fallback'ом для тестов/ранней проводки).
         */
        internal val lastFired = java.util.concurrent.ConcurrentHashMap<ReminderKind, String>()

        /** Провайдер SqlGateway — устанавливает :app (AppContainer). */
        @Volatile
        var gatewayProvider: (() -> SqlGateway)? = null

        /** Хранилище lastFired (SettingsKv `reminder_last_fired_<kind>`) — :app. */
        @Volatile
        var lastFiredStore: ReminderLastFiredStore? = null
    }
}

/**
 * Интерфейс показа уведомления: реализует :app (канал по [ReminderLogic.channelFor],
 * клик → Дневник для dinner_log / диалог «Взвеситься» для weigh_in, нейтральные
 * заголовки ТЗ §4.15, POST_NOTIFICATIONS-гейт).
 */
fun interface ReminderNotifier {
    fun show(kind: ReminderKind)
}

/** Проводка напоминаний (вызывает :app: при старте и при смене настроек). */
object ReminderScheduler {

    /** Устанавливает :app до первого [schedule]. */
    @Volatile
    var notifier: ReminderNotifier? = null

    /**
     * Постановка/пересчёт расписания вида [kind] (идемпотентно): периодический
     * воркер — UPDATE (резерв), поверх — exact-аларм на ближайшую точку
     * (§C-2 гибрид; без гранта exact — тихая деградация, periodic остаётся).
     * Выключенное напоминание — cancel того и другого.
     */
    fun schedule(context: Context, kind: ReminderKind, enabled: Boolean, timeLocal: String?) {
        val wm = WorkManager.getInstance(context)
        if (!enabled) {
            wm.cancelUniqueWork(kind.dbKey)
            ReminderAlarm.cancel(context, kind)
            return
        }
        // timeLocal участвует в idempotency-ключе лишь опосредованно: период фиксирован
        // (1 день), а время читается из mf_reminders в самом воркере — поэтому
        // перепостановка UPDATE достаточно «будит» планировщик (пересчёт окна).
        val request = PeriodicWorkRequestBuilder<ReminderWorker>(1, TimeUnit.DAYS)
            .setInitialDelay(initialDelayMs(kind, timeLocal), TimeUnit.MILLISECONDS)
            .setInputData(
                androidx.work.workDataOf(ReminderWorker.KEY_KIND to kind.dbKey),
            )
            .build()
        wm.enqueueUniquePeriodicWork(kind.dbKey, ExistingPeriodicWorkPolicy.UPDATE, request)
        ReminderAlarm.scheduleAtNextTrigger(context, kind, timeLocal)
    }

    fun cancel(context: Context, kind: ReminderKind) {
        WorkManager.getInstance(context).cancelUniqueWork(kind.dbKey)
        ReminderAlarm.cancel(context, kind)
    }

    /** Задержка до ближайшего срабатывания (чистая [nextTriggerMs]). */
    fun initialDelayMs(kind: ReminderKind, timeLocal: String?): Long {
        val zone = ZoneId.systemDefault()
        val next = nextTriggerMs(kind, timeLocal, System.currentTimeMillis(), zone)
        return (next - System.currentTimeMillis()).coerceAtLeast(0L)
    }

    /** Дефолтная постановка всех строк ТЗ §4.15 + §C-3 (четыре вида). */
    fun scheduleDefaults(context: Context, store: ReminderStore) {
        for (kind in ReminderKind.entries) {
            val row = store.find(kind)
            schedule(context, kind, row?.enabled == true, row?.timeLocal ?: kind.defaultTime)
        }
    }
}
