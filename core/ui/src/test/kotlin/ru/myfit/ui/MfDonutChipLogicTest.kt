package ru.myfit.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Host-тест чистой логики чипа-пончика (AMENDMENTS-V1.3 A-3).
 * Без Compose-окружения — только арифметика/строки ([MfDonutChipLogic]).
 */
class MfDonutChipLogicTest {

    @Test
    fun `ratio — факт к норме, нулевая норма даёт 0`() {
        assertEquals(0.5, MfDonutChipLogic.ratio(1000.0, 2000.0), 1e-9)
        assertEquals(0.0, MfDonutChipLogic.ratio(500.0, 0.0), 1e-9)
        assertEquals(0.0, MfDonutChipLogic.ratio(500.0, -10.0), 1e-9)
    }

    @Test
    fun `donutFraction — кламп от нуля до единицы и перерасход не вылезает за 1`() {
        assertEquals(0f, MfDonutChipLogic.donutFraction(0.0, 2000.0))
        assertEquals(0.25f, MfDonutChipLogic.donutFraction(500.0, 2000.0))
        assertEquals(1f, MfDonutChipLogic.donutFraction(2000.0, 2000.0))
        assertEquals(1f, MfDonutChipLogic.donutFraction(9999.0, 2000.0))
        // норма не загружена — дуга пустая (врать про прогресс нельзя)
        assertEquals(0f, MfDonutChipLogic.donutFraction(500.0, 0.0))
    }

    @Test
    fun `isOver — строго больше загруженной нормы`() {
        assertFalse(MfDonutChipLogic.isOver(2000.0, 2000.0))
        assertTrue(MfDonutChipLogic.isOver(2000.01, 2000.0))
        assertFalse(MfDonutChipLogic.isOver(1999.0, 2000.0))
        assertFalse(MfDonutChipLogic.isOver(100.0, 0.0)) // нормы нет — не перерасход
    }

    @Test
    fun `remainingLabel — остаток, перерасход «+N», без нормы — факт`() {
        assertEquals("1000", MfDonutChipLogic.remainingLabel(1000.0, 2000.0))
        assertEquals("0", MfDonutChipLogic.remainingLabel(2000.0, 2000.0))
        assertEquals("+37", MfDonutChipLogic.remainingLabel(2037.9, 2000.0))
        // усечение к целому (не округление) — как в KcalRing (toInt)
        assertEquals("999", MfDonutChipLogic.remainingLabel(1000.9, 2000.0))
        assertEquals("512", MfDonutChipLogic.remainingLabel(512.7, 0.0))
    }
}
