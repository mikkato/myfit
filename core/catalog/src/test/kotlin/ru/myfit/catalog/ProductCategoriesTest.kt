package ru.myfit.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ru.myfit.model.MfPopArtPalette

/** Эвристика категорий (12 кейсов RU-названий, ТЗ §5.3.x) и имена тайлов. */
class ProductCategoriesTest {

    @Test
    fun `res names match owner tile list`() {
        // Тайлы владельца: cat_bakery ... cat_medicine — 24, сверяем канон.
        val ownerTiles = setOf(
            "bakery", "dessert", "dairy", "meat", "fish", "vegetables", "fruits",
            "nuts", "snacks", "beverages", "sauces", "frozen", "grocery", "baby",
            "household", "sport", "water", "eggs", "oils", "cheese", "breakfast",
            "fastfood", "alcohol", "medicine",
        )
        assertEquals(24, ProductCategories.KEYS.size)
        assertEquals(ownerTiles, ProductCategories.KEYS.toSet())
        assertEquals("cat_dairy", ProductCategories.resName("dairy"))
    }

    @Test
    fun `name heuristic covers typical ru products`() {
        val cases = listOf(
            "Творог 5% «Домик»" to "dairy",
            "Молоко 2,5% Простоквашино" to "dairy",
            "Сыр российский" to "cheese",
            "Колбаса докторская" to "meat",
            "Филе куриное охлаждённое" to "meat",
            "Сёмуга слабосолёная" to "fish",
            "Хлеб дарницкий" to "bakery",
            "Гречка ядрица Увелка" to "grocery",
            "Масло сливочное 82,5%" to "oils",
            "Кетчуп томатный Махеевъ" to "sauces",
            "Яйцо куриное С1" to "eggs",
            "Вода минеральная газированная" to "water",
            "Конфеты «Коровка»" to "dessert",
            "Апельсины свежие" to "fruits",
            "Помидоры черри" to "vegetables",
            "Фундук жареный" to "nuts",
            "Пельмени замороженные «Сибирская коллекция»" to "frozen",
            "Протеин сывороточный" to "sport",
            "Детское пюре яблоко-банан" to "baby",
            "Пицца Пепперони" to "fastfood",
        )
        for ((name, expected) in cases) {
            assertEquals("кейс: $name", expected, ProductCategories.guess(name))
        }
    }

    @Test
    fun `unknown name yields null and off tags win`() {
        assertNull(ProductCategories.guess("Widget-X 9000"))
        assertEquals("dairy", ProductCategories.guess(
            "Что-то странное", offCategoriesTags = listOf("en:dairies"),
        ))
        // Тег важнее названия.
        assertEquals("fish", ProductCategories.guess(
            "Палочки «морские»", offCategoriesTags = listOf("en:fish-and-their-products"),
        ))
    }

    @Test
    fun `seed is stable and name fallback normalized`() {
        // Один вход → один сид всегда.
        assertEquals(PopArtIcon.seedFor("4606779608209", "Творог"), PopArtIcon.seedFor("4606779608209", "Другое имя"))
        // Без gtin — имя (регистр/пробелы не влияют).
        assertEquals(PopArtIcon.seedFor(null, "  Творог 5% "), PopArtIcon.seedFor(null, "творог 5%"))
        // Разные входы → разные седы (коллапса нет на типичных кодах).
        assertNotEquals(PopArtIcon.seedFor("4606779608209", "а"), PopArtIcon.seedFor("4606779608216", "а"))
    }

    @Test
    fun `palette picks are deterministic`() {
        assertEquals(MfPopArtPalette.pick(12345, 3), MfPopArtPalette.pick(12345, 3))
        assertEquals(3, MfPopArtPalette.pick(999, 3).size)
        assertNotEquals(MfPopArtPalette.pick(1, 3), MfPopArtPalette.pick(2, 3))
    }
}
