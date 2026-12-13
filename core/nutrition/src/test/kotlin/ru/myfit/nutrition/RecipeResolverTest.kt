package ru.myfit.nutrition

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Хост-тест рецепто-потока (ТЗ §7.3 VK-4) на реальной фикстуре выдачи
 * vkusvill_recipes (tests/golden/vv_recipes.json, снимок 2026-12-13):
 * маппинг фикстуры в RecipeDraft играет роль родителя (VvRecipe→Draft),
 * дальше — чистые матчинг и гейт «остаток ккал дня».
 */
class RecipeResolverTest {

    private val fixtureJson: JSONObject by lazy {
        JSONObject(
            javaClass.classLoader!!.getResourceAsStream("golden/vv_recipes.json")!!
                .reader().readText(),
        )
    }

    /** Роль родителя: fields из живой выдачи → RecipeDraft. */
    private fun draftFromFixture(index: Int = 0): RecipeDraft {
        val item = fixtureJson.getJSONObject("data").getJSONArray("items").getJSONObject(index)
        val nutrition = item.optJSONObject("nutritional")
        val ingredients = item.getJSONArray("ingredients").let { array ->
            (0 until array.length()).map { i ->
                val raw = array.getJSONObject(i)
                val quantity = raw.optString("quantity")
                val grams = Regex("^([\\d.,]+)\\s*г(?!радус)")
                    .find(quantity)?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull()
                RecipeIngredientDraft(raw.getString("name"), grams)
            }
        }
        return RecipeDraft(
            id = item.getLong("id"),
            name = item.getString("name"),
            ingredients = ingredients,
            kcal100g = if (nutrition != null && nutrition.has("calories")) {
                nutrition.getDouble("calories")
            } else {
                null
            },
            portions = item.optInt("portions", 1),
        )
    }

    private val catalogProducts = listOf(
        MatchableProduct("vv:1710", "Печень трески натуральная", 311.0),
        MatchableProduct("vv:15544", "Яйцо куриное отборное", 157.0),
        MatchableProduct("vv:16516", "Огурцы солёные бочковые", 13.0),
        MatchableProduct("vv:605", "Лук репчатый мытый", 40.0),
        MatchableProduct("vv:43157", "Майонез провансаль", 630.0),
    )

    @Test
    fun `fixture recipe — матчинг двусторонним вхождением`() {
        val draft = draftFromFixture()
        val resolved = RecipeResolver.matchProducts(draft.ingredients, catalogProducts)
        assertEquals(draft.ingredients.size, resolved.size)
        val trout = resolved.first { it.name == "Печень трески" }
        assertEquals("vv:1710", trout.matched?.ref)
        assertEquals(230.0, trout.grams!!, 1e-9)
        // «Яйцо куриное» ⊆ «Яйцо куриное отборное» — обратное вхождение работает.
        assertEquals("vv:15544", resolved.first { it.name == "Яйцо куриное" }.matched?.ref)
        // «4 шт.» — не граммы.
        assertNull(resolved.first { it.name == "Яйцо куриное" }.grams)
        // Нет кандидата — matched null («уточнить»), не выдумка.
        val unknown = RecipeResolver.matchProducts(
            listOf(RecipeIngredientDraft("Каперсы маринованные", 30.0)),
            catalogProducts,
        )
        assertNull(unknown.single().matched)
    }

    @Test
    fun `короткие ингредиенты-шум не матчатся`() {
        val resolved = RecipeResolver.matchProducts(
            listOf(RecipeIngredientDraft("Соль", 5.0)),
            listOf(MatchableProduct("x", "Соль морская пищевая", 0.0)),
        )
        assertNull(resolved.single().matched)
    }

    @Test
    fun `гейт — порция в остаток проходит`() {
        val draft = draftFromFixture()
        // nutritional 263 ккал/100 г; граммы 230+160+120+50 (яйцо не в граммах)
        // = 560 г общая масса → 263*560/100/4 порции = 368.2 ккал/порция.
        val verdict = RecipeResolver.gate(draft, catalogProducts, kcalRemainingOfDay = 500.0)
        assertTrue(verdict is RecipeVerdict.Allowed)
        val allowed = verdict as RecipeVerdict.Allowed
        assertEquals(368.2, allowed.portionKcal!!, 0.05)
    }

    @Test
    fun `гейт — сверх остатка русский отказ`() {
        val draft = draftFromFixture()
        val verdict = RecipeResolver.gate(draft, catalogProducts, kcalRemainingOfDay = 120.0)
        assertTrue(verdict is RecipeVerdict.Denied)
        val reason = (verdict as RecipeVerdict.Denied).reasonRu
        assertTrue(reason, reason.contains("остатка дня"))
        assertTrue(reason, reason.contains("120"))
    }

    @Test
    fun `без ккал на 100 г — сумма сматченных ингредиентов на порцию`() {
        val draft = RecipeDraft(
            id = 1,
            name = "Омлет",
            ingredients = listOf(
                RecipeIngredientDraft("Яйцо куриное", 100.0),  // 157 ккал
                RecipeIngredientDraft("Молоко", 50.0),         // нет в каталоге
            ),
            kcal100g = null,
            portions = 1,
        )
        val verdict = RecipeResolver.gate(
            draft,
            listOf(MatchableProduct("vv:1", "Яйцо куриное", 157.0)),
            kcalRemainingOfDay = 200.0,
        )
        assertTrue(verdict is RecipeVerdict.Allowed)
        assertEquals(157.0, (verdict as RecipeVerdict.Allowed).portionKcal!!, 1e-9)
    }

    @Test
    fun `нет ни ккал ни граммов — честный отказ без выдумки`() {
        val draft = RecipeDraft(
            id = 2,
            name = "Что-то",
            ingredients = listOf(RecipeIngredientDraft("Звёздная пыль", null)),
            kcal100g = null,
        )
        val verdict = RecipeResolver.gate(draft, emptyList(), kcalRemainingOfDay = 1000.0)
        assertTrue(verdict is RecipeVerdict.Denied)
        assertTrue((verdict as RecipeVerdict.Denied).reasonRu.contains("Не хватает данных"))
    }
}
