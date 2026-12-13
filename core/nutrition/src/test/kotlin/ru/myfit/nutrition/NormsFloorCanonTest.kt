package ru.myfit.nutrition

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.myfit.model.Sex

/**
 * Канон пола ккал (M3-замыкание аудита): [NormsFloor] — делегат на [KcalFloor],
 * единственный источник 1200/1500 (ТЗ §3.3/§5.5 C-11/§7.3). Тест фиксирует,
 * что значения не разъехались.
 */
class NormsFloorCanonTest {

    @Test
    fun `NormsFloor delegates to KcalFloor for both sexes`() {
        assertEquals(KcalFloor.floorKcal(Sex.FEMALE), NormsFloor.floorKcal(Sex.FEMALE), 0.0)
        assertEquals(KcalFloor.floorKcal(Sex.MALE), NormsFloor.floorKcal(Sex.MALE), 0.0)
        assertEquals(1200.0, NormsFloor.floorKcal(Sex.FEMALE), 0.0)
        assertEquals(1500.0, NormsFloor.floorKcal(Sex.MALE), 0.0)
    }
}
