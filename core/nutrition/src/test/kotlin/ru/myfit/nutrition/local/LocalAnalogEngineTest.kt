package ru.myfit.nutrition.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Хост-тест чистого движка «аналог по КБЖУ» на локальных данных: эвристика
 * класса продукта, два режима цели, канон метки (копия styleDelta), топ-5,
 * детерминированный tie-break по имени, пустые входы.
 */
class LocalAnalogEngineTest {

    private fun cand(
        name: String,
        kcal: Double,
        protein: Double,
        id: String = name,
    ) = LocalCandidate(id = id, name = name, kcal100g = kcal, protein100g = protein)

    private val tvorog = AnalogReference(
        name = "Творог 5%",
        kcal100g = 117.0,
        protein100g = 15.0,
    )

    @Test
    fun `kcal_lower — только строго меньше ккал, порядок по выигрышу`() {
        val candidates = listOf(
            cand("Творог 2%", kcal = 81.0, protein = 16.5),   // дельта 36 — топ
            cand("Творог обезжиренный", kcal = 71.0, protein = 16.5), // дельта 46 — топ-1
            cand("Творог 7%", kcal = 153.0, protein = 16.0),  // больше ккал — вылет
            cand("Творог 5%", kcal = 100.0, protein = 15.0),  // это он сам — вылет
            cand("Сметана 15%", kcal = 60.0, protein = 3.0),  // другой класс — вылет
        )
        val res = LocalAnalogEngine.find(tvorog, candidates, AnalogGoal.KCAL_LOWER)
        assertEquals(
            listOf("Творог обезжиренный", "Творог 2%"),
            res.map { it.candidate.name },
        )
        assertEquals(46.0, res[0].deltaKcal, 1e-9)
        assertEquals(36.0, res[1].deltaKcal, 1e-9)
    }

    @Test
    fun `protein_higher — только строго больше белка, порядок по дельте`() {
        val candidates = listOf(
            cand("Творог 9% зернёный", kcal = 117.0, protein = 16.7), // +1.7
            cand("Творог обезжиренный", kcal = 117.0, protein = 22.0), // +7 — топ
            cand("Творог 5% мягкий", kcal = 121.0, protein = 15.0),   // тот же белок — вылет
        )
        val res = LocalAnalogEngine.find(tvorog, candidates, AnalogGoal.PROTEIN_HIGHER)
        assertEquals(
            listOf("Творог обезжиренный", "Творог 9% зернёный"),
            res.map { it.candidate.name },
        )
        assertEquals(7.0, res[0].deltaProtein, 1e-9)
    }

    @Test
    fun `метка — канон styleDelta, больше белка приоритетнее`() {
        // Белок строго больше и ккал не больше → MoreProtein.
        val moreProtein = LocalAnalogEngine.badgeOf(tvorog, cand("Т", 117.0, 17.3))
        assertEquals(AnalogBadge.MoreProtein, moreProtein)
        // Ккал строго меньше и белок не меньше → FewerKcal.
        assertEquals(AnalogBadge.FewerKcal, LocalAnalogEngine.badgeOf(tvorog, cand("Т", 90.0, 15.0)))
        // Меньше ккал, но и меньше белка → Neutral.
        assertEquals(AnalogBadge.Neutral, LocalAnalogEngine.badgeOf(tvorog, cand("Т", 90.0, 12.0)))
        // Одинаковые числа → Neutral.
        assertEquals(AnalogBadge.Neutral, LocalAnalogEngine.badgeOf(tvorog, cand("Т", 117.0, 15.0)))
    }

    @Test
    fun `метки стабильны и только русские`() {
        assertEquals("больше белка", AnalogBadge.MoreProtein.labelRu())
        assertEquals("меньше ккал", AnalogBadge.FewerKcal.labelRu())
        assertEquals("", AnalogBadge.Neutral.labelRu())
    }

    @Test
    fun `класс продукта — префиксное совпадение слов без ML`() {
        assertTrue(LocalAnalogEngine.sameProductClass("Творог 5%", "Творожок 0%"))
        assertTrue(LocalAnalogEngine.sameProductClass("Огурцы грунтовые", "Огурчик свежий"))
        assertTrue(LocalAnalogEngine.sameProductClass("Грудка куриная", "Филе грудки"))
        // Общий префикс меньше 4 букв — не тот же класс.
        assertTrue(!LocalAnalogEngine.sameProductClass("Сыр российский", "Скумбрия"))
        // Совсем разные слова — не тот же класс.
        assertTrue(!LocalAnalogEngine.sameProductClass("Кефир", "Молоко топлёное"))
        // Пустое имя — нечего сравнивать.
        assertTrue(!LocalAnalogEngine.sameProductClass("", "Хлеб"))
    }

    @Test
    fun `top-5 и детерминированный tie-break по имени`() {
        val candidates = listOf(
            cand("Творог В", 100.0, 15.0),
            cand("Творог А", 100.0, 15.0),
            cand("Творог Б", 100.0, 15.0),
            cand("Творог Г", 100.0, 15.0),
            cand("Творог Д", 100.0, 15.0),
            cand("Творог Е", 100.0, 15.0),
            cand("Творог Ж", 100.0, 15.0),
        )
        val res = LocalAnalogEngine.find(tvorog, candidates, AnalogGoal.KCAL_LOWER)
        assertEquals(5, res.size)
        // Ничья по дельте → имена по алфавиту (кириллица А→Я).
        assertEquals(
            listOf("Творог А", "Творог Б", "Творог В", "Творог Г", "Творог Д"),
            res.map { it.candidate.name },
        )
        // Перестановка входа не меняет результат (детерминизм).
        val shuffled = LocalAnalogEngine.find(
            tvorog, candidates.reversed(), AnalogGoal.KCAL_LOWER,
        )
        assertEquals(res.map { it.candidate.name }, shuffled.map { it.candidate.name })
    }

    @Test
    fun `пустые входы — пустой результат, без исключений`() {
        assertEquals(
            emptyList<LocalAnalog>(),
            LocalAnalogEngine.find(tvorog, emptyList(), AnalogGoal.KCAL_LOWER),
        )
        assertEquals(
            emptyList<LocalAnalog>(),
            LocalAnalogEngine.find(
                AnalogReference("", 100.0, 10.0),
                listOf(cand("Творог 2%", 81.0, 16.5)),
                AnalogGoal.PROTEIN_HIGHER,
            ),
        )
    }
}
