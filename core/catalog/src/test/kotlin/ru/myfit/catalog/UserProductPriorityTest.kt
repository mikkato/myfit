package ru.myfit.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.myfit.model.Nutriments
import ru.myfit.model.Product

/**
 * Правило override §8.2 (v1.1 A-M5) — табличные проверки чистой функции
 * pickPriority: пользовательский товар с непустым gtin побеждает справочный,
 * бейдж «переопределён» — только когда под ним реально есть справочный.
 */
class UserProductPriorityTest {

    private fun product(
        gtin: String?,
        source: String,
        name: String = "Т",
    ) = Product(
        id = 1L,
        gtin = gtin,
        source = source,
        externalId = "x",
        name = name,
        nutriments = Nutriments(kcal100g = 100.0),
        fetchedAt = 0L,
    )

    private val off = product("4600000000008", "off", "Молоко из OFF")
    private val usr = product("4600000000008", "usr", "Моё молоко")
    private val usrNoGtin = product(null, "usr", "Моё без кода")

    @Test
    fun `user product with gtin overrides reference`() {
        val picked = pickPriority(off, usr)
        assertEquals("Моё молоко", picked.product?.name)
        assertTrue("есть справочный под override — бейдж нужен", picked.overridden)
    }

    @Test
    fun `user product alone wins without override badge`() {
        val picked = pickPriority(null, usr)
        assertEquals("Моё молоко", picked.product?.name)
        assertFalse(picked.overridden)
        assertTrue(picked.found)
    }

    @Test
    fun `user product without gtin does not override`() {
        // Пустой gtin — не «та же полка», справочный остаётся (§8.2: «с непустым gtin»).
        val picked = pickPriority(off, usrNoGtin)
        assertEquals("Молоко из OFF", picked.product?.name)
        assertFalse(picked.overridden)
    }

    @Test
    fun `null user row keeps reference`() {
        val picked = pickPriority(off, null)
        assertEquals("Молоко из OFF", picked.product?.name)
        assertFalse(picked.overridden)
    }

    @Test
    fun `both null is a miss`() {
        val picked = pickPriority(null, null)
        assertNull(picked.product)
        assertFalse(picked.found)
        assertFalse(picked.overridden)
    }

    @Test
    fun `non usr source in user slot falls back to reference`() {
        // Защита от ошибки call site: в «пользовательский» слот попали не usr —
        // берём справочный, не падаем.
        val weird = product("4600000000008", "off", "не usr")
        val picked = pickPriority(off, weird)
        assertEquals("Молоко из OFF", picked.product?.name)
        assertFalse(picked.overridden)
    }

    @Test
    fun `deleting override returns reference data`() {
        // Сценарий §8.2 «удаление override возвращает справочные данные»:
        // та же точка чтения, пользовательская строка исчезла → выигрывает off.
        val before = pickPriority(off, usr)
        val after = pickPriority(off, userProductOrNull = null)
        assertEquals("Моё молоко", before.product?.name)
        assertEquals("Молоко из OFF", after.product?.name)
        assertFalse(after.overridden)
    }
}
