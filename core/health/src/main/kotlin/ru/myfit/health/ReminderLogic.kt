package ru.myfit.health

import java.time.LocalDateTime
import java.time.LocalTime

/**
 * Чистая логика напоминаний (AMENDMENTS-V1.3 §C): выбор канала по виду,
 * дефолтные времена, дедуп «не чаще раза в сутки» и ключ lastFired для
 * SettingsKv. Никакого Android-кода — хост-тестуемо ([ReminderLogicTest]).
 */
object ReminderLogic {

    /** Существующий канал :app (IMPORTANCE_DEFAULT) — «Взвеситься»/«Ужин». */
    const val CHANNEL_DEFAULT = "mf_reminders"

    /** Мягкий канал gentle-ритуалов (IMPORTANCE_LOW, без звука) — C-4. */
    const val CHANNEL_SOFT = "mf_reminders_soft"

    /** Префикс ключа SharedPreferences для дедупа (C-2, TODO(M4) закрыт). */
    const val LAST_FIRED_KEY_PREFIX = "reminder_last_fired_"

    /** Вода и движение — ритуальные мягкие напоминания (C-3/C-4): тихий канал. */
    fun channelFor(kind: ReminderKind): String = when (kind) {
        ReminderKind.WATER_LOG, ReminderKind.WORKOUT_LOG -> CHANNEL_SOFT
        else -> CHANNEL_DEFAULT
    }

    /** Канал — строковый id (выше); мягкий ли он (для выбора поведения показа). */
    fun isSoft(kind: ReminderKind): Boolean = channelFor(kind) == CHANNEL_SOFT

    /** Дефолтное время вида (из [ReminderKind.defaultTime]; формат 'HH:MM'). */
    fun defaultTime(kind: ReminderKind): LocalTime = LocalTime.parse(kind.defaultTime)

    /** Ключ SettingsKv «последний день срабатывания» для вида. */
    fun lastFiredKey(kind: ReminderKind): String = LAST_FIRED_KEY_PREFIX + kind.dbKey

    /**
     * Чистое правило дедупа (C-2): сработал alarm + periodic-резерв дважды за
     * сутки — уведомление один раз. Условие: локальное время наступило И
     * [lastFiredDay] ('YYYY-MM-DD') не равен суткам [now].
     */
    fun shouldNotify(time: LocalTime, now: LocalDateTime, lastFiredDay: String?): Boolean {
        val triggerToday = LocalDateTime.of(now.toLocalDate(), time)
        if (now < triggerToday) return false
        return lastFiredDay != now.toLocalDate().toString()
    }
}

/**
 * Хранилище «последний день срабатывания» (C-2): переживает kill приложения.
 * Реализацию поверх SettingsKv ставит :app в [ReminderWorker.lastFiredStore]
 * (паттерн зависимости как [ReminderWorker.gatewayProvider]); без проводки
 * воркер живёт in-process резервом (как до C-2).
 */
interface ReminderLastFiredStore {
    fun day(kind: ReminderKind): String?
    fun mark(kind: ReminderKind, day: String)
}
