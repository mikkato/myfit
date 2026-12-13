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
 * Напоминания mf_reminders (ТЗ §4.15, A-M2): доставка — WorkManager,
 * daily-периодический запуск (exact-канал не обязателен, решение родителя для
 * M4-подготовки; `ExistingPeriodicWorkPolicy.UPDATE` = «replacement» — при смене
 * времени пересчёт расписания одним повторным [ReminderScheduler.schedule]).
 *
 * Один периодический воркер на вид напоминания (unique name = kind.dbKey): каждое
 * пробуждение проверяет чистым правилом [shouldFireToday], наступило ли локальное
 * время и не срабатывали ли сегодня; показ уведомления и клик-навигация
 * (Дневник / «Взвеситься») — ответственность :app через [ReminderNotifier],
 * который устанавливает приложение (паттерн зависимости как в StepCounterService).
 *
 * TODO(M4): точность до минуты требует exact alarm (SCHEDULE_EXACT_ALARM) —
 *   ТЗ §4.15 допускает и его; здесь сознательно EXISTING_PERIODIC_UPDATE
 *   (окно запуска WorkManager ~15 мин), решение о переходе — на вехе M4.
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
        if (!shouldFireToday(time, now, lastFiredDay(kind))) return Result.success()
        notifier.show(kind)
        lastFired[kind] = today
        return Result.success()
    }

    private fun lastFiredDay(kind: ReminderKind): String? = lastFired[kind]

    companion object {
        const val KEY_KIND = "kind"

        /**
         * «Последний день срабатывания» — in-process кэш (перезапуск приложения
         * допускается как одно лишнее срабатывание только если время ещё не
         * прошло повторно за сутки — приемлемо для daily-напоминаний;
         * TODO(M4): перенести в SettingsKv при проводке в :app).
         */
        internal val lastFired = java.util.concurrent.ConcurrentHashMap<ReminderKind, String>()

        /** Провайдер SqlGateway — устанавливает :app (AppContainer). */
        @Volatile
        var gatewayProvider: (() -> SqlGateway)? = null
    }
}

/**
 * Интерфейс показа уведомления: реализует :app (канал, клик → Дневник для
 * dinner_log / диалог «Взвеситься» для weigh_in, нейтральные заголовки ТЗ §4.15,
 * POST_NOTIFICATIONS-гейт).
 */
fun interface ReminderNotifier {
    fun show(kind: ReminderKind)
}

/** Проводка периодических воркеров напоминаний (вызывает :app: при старте и при смене настроек). */
object ReminderScheduler {

    /** Устанавливает :app до первого [schedule]. */
    @Volatile
    var notifier: ReminderNotifier? = null

    /**
     * Постановка/пересчёт расписания вида [kind] (идемпотентно):
     * UPDATE перезаписывает период по актуальной настройке (ТЗ §4.15 «при смене
     * времени — пересчёт расписания»). Выключенное напоминание — cancel.
     */
    fun schedule(context: Context, kind: ReminderKind, enabled: Boolean, timeLocal: String?) {
        val wm = WorkManager.getInstance(context)
        if (!enabled) {
            wm.cancelUniqueWork(kind.dbKey)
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
    }

    fun cancel(context: Context, kind: ReminderKind) {
        WorkManager.getInstance(context).cancelUniqueWork(kind.dbKey)
    }

    /** Задержка до ближайшего срабатывания (чистая [nextTriggerMs]). */
    fun initialDelayMs(kind: ReminderKind, timeLocal: String?): Long {
        val zone = ZoneId.systemDefault()
        val next = nextTriggerMs(kind, timeLocal, System.currentTimeMillis(), zone)
        return (next - System.currentTimeMillis()).coerceAtLeast(0L)
    }

    /** Дефолтная постановка обеих строк ТЗ §4.15 (dinner_log 21:30, weigh_in 08:00). */
    fun scheduleDefaults(context: Context, store: ReminderStore) {
        for (kind in ReminderKind.entries) {
            val row = store.find(kind)
            schedule(context, kind, row?.enabled == true, row?.timeLocal ?: kind.defaultTime)
        }
    }
}
