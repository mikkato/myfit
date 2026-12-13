package ru.myfit.nutrition

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.myfit.model.Sex

/**
 * Пол таргета калоража (ТЗ §3.3/§5.5/§7.3 C-11): 1200 ккал Ж / 1500 М,
 * ровно на полу — не «ниже», флаг предупреждения отдельный.
 */
class KcalFloorTest {

    @Test
    fun `floor by sex`() {
        assertEquals(1200.0, KcalFloor.floorKcal(Sex.FEMALE), 1e-9)
        assertEquals(1500.0, KcalFloor.floorKcal(Sex.MALE), 1e-9)
    }

    @Test
    fun `below floor is strict`() {
        assertFalse(KcalFloor.isBelowFloor(1200.0, Sex.FEMALE))
        assertTrue(KcalFloor.isBelowFloor(1199.9, Sex.FEMALE))
        assertFalse(KcalFloor.isBelowFloor(1500.0, Sex.MALE))
        assertTrue(KcalFloor.isBelowFloor(1499.0, Sex.MALE))
        // 1300 женскому полу — выше пола, мужскому — ниже.
        assertFalse(KcalFloor.isBelowFloor(1300.0, Sex.FEMALE))
        assertTrue(KcalFloor.isBelowFloor(1300.0, Sex.MALE))
    }

    @Test
    fun `floor flags warning but never silently raises`() {
        val ok = KcalFloor.floor(1800.0, Sex.FEMALE)
        assertEquals(1800.0, ok.value, 1e-9)
        assertFalse(ok.warnRequired)
        val bad = KcalFloor.floor(1100.0, Sex.FEMALE)
        assertEquals(1100.0, bad.value, 1e-9) // значение не поднимается молча
        assertTrue(bad.warnRequired)          // «требуется предупреждение»
    }

    @Test
    fun `refusal message is the frozen russian string`() {
        // Текст заморожен ТЗ §7.3 (C-11) — менять нельзя.
        assertEquals(
            "Это ниже безопасного минимума; скорректируйте цель или таргет",
            KcalFloor.BELOW_FLOOR_MESSAGE_RU,
        )
    }
}
