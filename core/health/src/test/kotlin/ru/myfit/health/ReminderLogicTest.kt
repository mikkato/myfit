package ru.myfit.health

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Хост-тесты чистой логики напоминаний (AMENDMENTS-V1.3 §C): дедуп lastFired,
 * дефолтные времена новых ritual-видов, канал по виду, ключ SettingsKv.
 */
class ReminderLogicTest {

    // ── Дедуп «не чаще раза в сутки» (C-2) ──────────────────────────────────

    private val water = LocalTime.of(15, 0)
    private val noon = LocalDateTime.of(2026, 12, 13, 14, 59)
    private val at = LocalDateTime.of(2026, 12, 13, 15, 0)
    private val after = LocalDateTime.of(2026, 12, 13, 15, 20)

    @Test
    fun `до времени не срабатывает даже без lastFired`() {
        assertEquals(false, ReminderLogic.shouldNotify(water, noon, lastFiredDay = null))
    }

    @Test
    fun `в время и после — срабатывает если сегодня ещё не было`() {
        assertEquals(true, ReminderLogic.shouldNotify(water, at, lastFiredDay = null))
        assertEquals(true, ReminderLogic.shouldNotify(water, after, lastFiredDay = "2026-12-12"))
    }

    @Test
    fun `alarm и periodic-резерв дважды за сутки — уведомление один раз`() {
        // первое пробуждение (alarm) — пускаем и помечаем сутки;
        assertEquals(true, ReminderLogic.shouldNotify(water, at, lastFiredDay = null))
        // второе пробуждение того же дня (periodic-резерв) — уже помечено → молчим.
        assertEquals(false, ReminderLogic.shouldNotify(water, after, lastFiredDay = "2026-12-13"))
    }

    @Test
    fun `следующие сутки — снова одно срабатывание`() {
        val tomorrow = at.plusDays(1)
        assertEquals(true, ReminderLogic.shouldNotify(water, tomorrow, lastFiredDay = "2026-12-13"))
    }

    // ── Дефолтные времена (C-3) ──────────────────────────────────────────────

    @Test
    fun `дефолтные времена всех видов`() {
        assertEquals(LocalTime.parse("21:30"), ReminderLogic.defaultTime(ReminderKind.DINNER_LOG))
        assertEquals(LocalTime.parse("08:00"), ReminderLogic.defaultTime(ReminderKind.WEIGH_IN))
        assertEquals(LocalTime.parse("15:00"), ReminderLogic.defaultTime(ReminderKind.WATER_LOG))
        assertEquals(LocalTime.parse("18:00"), ReminderLogic.defaultTime(ReminderKind.WORKOUT_LOG))
    }

    @Test
    fun `новый вид маппится из dbKey и обратно`() {
        assertEquals(ReminderKind.WATER_LOG, ReminderKind.fromKey("water_log"))
        assertEquals(ReminderKind.WORKOUT_LOG, ReminderKind.fromKey("workout_log"))
        assertEquals(null, ReminderKind.fromKey("smoke_log"))
    }

    // ── Канал по виду (C-4) ───────────────────────────────────────────────────

    @Test
    fun `ужин и взвешивание — обычный канал, вода и движение — мягкий`() {
        assertEquals("mf_reminders", ReminderLogic.channelFor(ReminderKind.DINNER_LOG))
        assertEquals("mf_reminders", ReminderLogic.channelFor(ReminderKind.WEIGH_IN))
        assertEquals("mf_reminders_soft", ReminderLogic.channelFor(ReminderKind.WATER_LOG))
        assertEquals("mf_reminders_soft", ReminderLogic.channelFor(ReminderKind.WORKOUT_LOG))
        assertEquals(true, ReminderLogic.isSoft(ReminderKind.WATER_LOG))
        assertEquals(false, ReminderLogic.isSoft(ReminderKind.DINNER_LOG))
    }

    // ── Ключ дедупа в SettingsKv (C-2) ───────────────────────────────────────

    @Test
    fun `ключ lastFired — префикс плюс dbKey вида`() {
        assertEquals(
            "reminder_last_fired_water_log",
            ReminderLogic.lastFiredKey(ReminderKind.WATER_LOG),
        )
        assertEquals(
            "reminder_last_fired_weigh_in",
            ReminderLogic.lastFiredKey(ReminderKind.WEIGH_IN),
        )
    }

    // ── nextTriggerMs для новых видов (связка с существующей функцией) ──────

    @Test
    fun `exact-точка воды — сегодня 15_00 если ещё не прошло`() {
        val zone = java.time.ZoneId.of("Europe/Moscow")
        val nowMs = LocalDateTime.of(2026, 12, 13, 10, 0).atZone(zone).toInstant().toEpochMilli()
        val next = nextTriggerMs(ReminderKind.WATER_LOG, null, nowMs, zone)
        val nextLdt = java.time.LocalDateTime.ofInstant(
            java.time.Instant.ofEpochMilli(next),
            zone,
        )
        assertEquals(LocalDateTime.of(LocalDate.of(2026, 12, 13), LocalTime.of(15, 0)), nextLdt)
    }
}
