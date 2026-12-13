package ru.myfit.health

import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * Напоминания mf_reminders (ТЗ §4.15, веха M4): доставка — WorkManager
 * PeriodicWorkRequest (exact-канал не обязателен, EXISTING_PERIODIC_KEEP),
 * выбор момента срабатывания — чистая функция [nextTriggerMs] ниже.
 */

/** kind из CHECK(mf_reminders.kind). */
enum class ReminderKind(val dbKey: String, val defaultTime: String) {
    DINNER_LOG("dinner_log", "21:30"),
    WEIGH_IN("weigh_in", "08:00"),

    // AMENDMENTS-V1.3 §C-3: ritual-напоминания «по привычке» (учёта воды и
    // журнала тренировок в v1 нет) — нейтральные тексты, мягкий канал (§C-4).
    WATER_LOG("water_log", "15:00"),
    WORKOUT_LOG("workout_log", "18:00"),
    ;

    companion object {
        fun fromKey(key: String): ReminderKind? = entries.firstOrNull { it.dbKey == key }
    }
}

/** Разбор 'HH:MM'; null при мусоре (колонка time_local nullable — дефолт берёт вызывающий). */
fun parseTimeLocal(raw: String?): LocalTime? {
    val s = raw?.trim() ?: return null
    if (!TIME_RE.matches(s)) return null
    val parts = s.split(':')
    val hour = parts[0].toIntOrNull() ?: return null
    val min = parts[1].toIntOrNull() ?: return null
    return if (hour in 0..23 && min in 0..59) LocalTime.of(hour, min) else null
}

private val TIME_RE = Regex("""\d{1,2}:\d{2}""")

/**
 * Чистая функция выбора следующего срабатывания (ТЗ §4.15 «по локальному времени;
 * при смене времени — пересчёт расписания»): ближайший будущий момент [now] или
 * позже, строго после now (совпадение ровно now считается уже наступившим → завтра).
 * Возвращает epoch-ms в зоне [zone].
 */
fun nextTriggerMs(time: LocalTime, now: LocalDateTime, zone: ZoneId): Long {
    val candidateToday = LocalDateTime.of(now.toLocalDate(), time)
    val candidate = if (candidateToday.isAfter(now)) candidateToday
    else LocalDateTime.of(now.toLocalDate().plusDays(1), time)
    return candidate.atZone(zone).toInstant().toEpochMilli()
}

/** То же, но строкой 'HH:MM' (чтение из mf_reminders.time_local; null/мусор → дефолт kind). */
fun nextTriggerMs(kind: ReminderKind, timeLocal: String?, nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): Long {
    val t = parseTimeLocal(timeLocal) ?: LocalTime.parse(kind.defaultTime)
    val now = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(nowMs), zone)
    return nextTriggerMs(t, now, zone)
}
