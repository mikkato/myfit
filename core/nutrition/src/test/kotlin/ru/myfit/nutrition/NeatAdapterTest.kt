package ru.myfit.nutrition

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.myfit.model.Norms
import ru.myfit.model.Sex

/**
 * ТЗ §6.3 VK-5 / §12 M5: границы NEAT-адаптации нормы от шагов дня —
 * нейтральная полоса, весовой масштаб, кап ±10 %, пол РПП C-11, null-дыра.
 */
class NeatAdapterTest {

    private fun norms(target: Double) = Norms(
        bmr = 1600.0,
        kfa = 1.55,
        targetKcal = target,
        proteinG = MacroSplit.proteinG(target),
        fatG = MacroSplit.fatG(target),
        carbG = MacroSplit.carbG(target),
    )

    @Test
    fun `neutral band and missing steps leave norm untouched`() {
        val n = norms(2000.0)
        assertSame("null-дыра шагов — норма как есть", n, NeatAdapter.adjust(n, null, 80.0, Sex.MALE))
        assertSame("нижняя граница полосы", n, NeatAdapter.adjust(n, 5000, 80.0, Sex.MALE))
        assertSame("верхняя граница полосы", n, NeatAdapter.adjust(n, 10000, 80.0, Sex.MALE))
        assertEquals(0.0, NeatAdapter.deltaKcal(7500, 80.0), 1e-9)
    }

    @Test
    fun `active day adds kcal scaled by weight`() {
        // 15000 шагов, вес 70 → +5×40 = +200; кап 10 % от 2000 = 200 → ровно кап.
        val n = norms(2000.0)
        assertEquals(200.0, NeatAdapter.deltaKcal(15000, 70.0), 1e-9)
        val adj = NeatAdapter.adjust(n, 15000, 70.0, Sex.MALE)
        assertEquals(2200.0, adj.targetKcal, 1e-9)
        // Белок пересчитан из новой ккал тем же сплитом 30 %.
        assertEquals(165.0, adj.proteinG, 1e-9)
    }

    @Test
    fun `cap limits big step swings to ten percent`() {
        // 30000 шагов: дельта 800 ккал, но кап 10 % от 2000 = 200.
        val adj = NeatAdapter.adjust(norms(2000.0), 30000, 70.0, Sex.MALE)
        assertEquals(2200.0, adj.targetKcal, 1e-9)
    }

    @Test
    fun `sedentary day trims norm but never below sex floor C-11`() {
        // Малоподвижно 0 шагов, вес 70 → −5×40 = −200 ккал от 2000 → 1800.
        assertEquals(-200.0, NeatAdapter.deltaKcal(0, 70.0), 1e-9)
        val adj = NeatAdapter.adjust(norms(2000.0), 0, 70.0, Sex.MALE)
        assertEquals(1800.0, adj.targetKcal, 1e-9)
        // Норма уже у мужского пола 1500: урезание останавливается у пола.
        val floorAdj = NeatAdapter.adjust(norms(1600.0), 0, 70.0, Sex.MALE)
        assertEquals(1500.0, floorAdj.targetKcal, 1e-9)
        // Женский пол — свой пол 1200.
        assertEquals(1200.0, NeatAdapter.adjust(norms(1300.0), 0, 70.0, Sex.FEMALE).targetKcal, 1e-9)
        assertEquals(1200.0, NeatAdapter.adjust(norms(1250.0), 0, 70.0, Sex.FEMALE).targetKcal, 1e-9)
    }

    @Test
    fun `weight scales the per-thousand-steps factor`() {
        // 100 кг: 40 + 0,5×(100−70) = 55 ккал/1000 шагов; 12000 → +2×55 = 110.
        assertEquals(110.0, NeatAdapter.deltaKcal(12000, 100.0), 1e-9)
        // Вес вне правдоподобия клампится к границам (не делим на чушь).
        assertEquals(
            NeatAdapter.deltaKcal(12000, 200.0),
            NeatAdapter.deltaKcal(12000, 999.0),
            1e-9,
        )
    }

    @Test
    fun `adjust label shows signed ru caption with nbsp`() {
        val nbsp = "\u00A0"
        val n = norms(2000.0)
        val up = NeatAdapter.adjust(n, 15000, 70.0, Sex.MALE)
        assertEquals(
            "Активность дня: +200${nbsp}ккал к норме по шагам",
            NeatAdapter.adjustLabelRu(n, up),
        )
        val down = NeatAdapter.adjust(n, 0, 70.0, Sex.MALE)
        assertEquals(
            "Активность дня: −200${nbsp}ккал к норме по шагам",
            NeatAdapter.adjustLabelRu(n, down),
        )
        // Без адаптации подписи нет.
        assertTrue(NeatAdapter.adjustLabelRu(n, n) == null)
    }
}
