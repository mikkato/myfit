package ru.myfit.nutrition

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.myfit.model.MealType
import ru.myfit.model.Sex

/**
 * Валидация и salvage плана питания (ТЗ §7.3 C-9/C-11): рамки ≤4×≤4,
 * пол бюджета/итога, salvage до последнего полного item.
 */
class MealPlanBudgetTest {

    private val compact4x4 = """
        {"m":[
          [{"name":"Овсянка","grams":50,"kcal":180,"protein":6,"fat":3,"carb":32,"product_ref":"off:1"},
           {"name":"Банан","grams":120,"kcal":108,"protein":1.5,"fat":0.4,"carb":24}],
          [{"name":"Гречка","grams":200,"kcal":220,"protein":8,"fat":2,"carb":40},
           {"name":"Курица","grams":150,"kcal":165,"protein":34,"fat":3,"carb":0}],
          [{"name":"Творог","grams":180,"kcal":225,"protein":32,"fat":9,"carb":6}],
          [{"name":"Яблоко","grams":150,"kcal":70,"protein":0.5,"fat":0.3,"carb":17.5,"r":"usr:9"}]
        ]}
    """.trimIndent()

    private val fullFormat = """
        [{"meal_type":"breakfast","items":[{"name":"Овсянка","grams":50,"kcal":300,"protein":6,"fat":3,"carb":32}]},
         {"meal_type":"dinner","items":[{"name":"Рыба","grams":200,"kcal":400,"protein":40,"fat":12,"carb":0}]}]
    """.trimIndent()

    // ── разбор обоих форматов ─────────────────────────────────────────────────

    @Test
    fun `compact format parses meals by order`() {
        val p = MealPlanBudget.parse(compact4x4)
        assertEquals(4, p.meals.size)
        assertEquals(
            listOf(MealType.BREAKFAST, MealType.LUNCH, MealType.DINNER, MealType.SNACK),
            p.meals.map { it.mealType },
        )
        assertEquals("Овсянка", p.meals[0].items[0].name)
        assertEquals(2, p.meals[0].items.size)
        assertEquals(180.0, p.meals[0].items[0].kcal, 1e-9)
        assertEquals("off:1", p.meals[0].items[0].productRef)
        // короткий синоним r читается как product_ref
        assertEquals("usr:9", p.meals[3].items[0].productRef)
        assertEquals(50.0, p.meals[0].items[0].grams, 1e-9)
        assertEquals(1.5, p.meals[0].items[1].proteinG, 1e-9) // Банан
        assertTrue(!p.salvaged)
    }

    @Test
    fun `full tz format parses meal_type`() {
        val p = MealPlanBudget.parse(fullFormat)
        assertEquals(listOf(MealType.BREAKFAST, MealType.DINNER), p.meals.map { it.mealType })
        assertEquals(1, p.meals[1].items.size)
        assertEquals("Рыба", p.meals[1].items[0].name)
    }

    @Test
    fun `garbage input parses to empty`() {
        assertTrue(MealPlanBudget.parse("извините, я не модель").meals.isEmpty())
        assertTrue(MealPlanBudget.parse("").meals.isEmpty())
        assertTrue(MealPlanBudget.parse("{}").meals.isEmpty())
        assertTrue(MealPlanBudget.parse("""{"m":[]}""").meals.isEmpty())
    }

    // ── salvage до последнего полного item (ТЗ: плашка, не битый JSON) ────────

    @Test
    fun `salvage keeps complete items up to cutoff`() {
        // Обрыв посреди третьего item второго приёма.
        val truncated = compact4x4.substringBefore("""{"name":"Курица"""") +
            """{"name":"Кур"""
        val p = MealPlanBudget.parse(truncated)
        assertTrue("ожидали salvaged-флаг", p.salvaged)
        // Первый приём целком, из второго — только «Гречка».
        assertEquals(listOf(2, 1), p.meals.map { it.items.size })
        assertEquals(listOf("Овсянка", "Банан", "Гречка"), p.meals.flatMap { m -> m.items.map { it.name } })
        assertEquals(MealType.BREAKFAST, p.meals[0].mealType)
        assertEquals(MealType.LUNCH, p.meals[1].mealType)
    }

    @Test
    fun `salvage respects strings with braces and quotes`() {
        val raw = """{"m":[[{"name":"Крем \"брюле\" {торт}","grams":90,"kcal":300,"protein":4,"fat":18,"carb":38}"""
        val p = MealPlanBudget.parse(raw)
        assertEquals(1, p.meals.size)
        assertEquals("Крем \"брюле\" {торт}", p.meals[0].items[0].name)
    }

    @Test
    fun `salvage handles truncated full format too`() {
        val truncated = fullFormat.substringBefore("""{"name":"Рыба"""") + """{"name":"Ры"""
        val p = MealPlanBudget.parse(truncated)
        assertEquals(1, p.meals.size)
        assertEquals("Овсянка", p.meals[0].items[0].name)
        // Полный формат salvage мапит meal-индекс по порядку (индекс 0 → breakfast).
        assertEquals(MealType.BREAKFAST, p.meals[0].mealType)
    }

    // ── рамки C-9 и пол C-11 ──────────────────────────────────────────────────

    @Test
    fun `budget below floor rejected with frozen message`() {
        val d = MealPlanBudget.validate(compact4x4, kcalBudget = 1100.0, sex = Sex.FEMALE)
        assertTrue(d is BudgetDecision.Rejected)
        assertEquals(MealPlanBudget.BELOW_FLOOR_MESSAGE_RU, (d as BudgetDecision.Rejected).reasonRu)
        // 1400 мужчине — ниже 1500 → тот же отказ.
        val dm = MealPlanBudget.validate(compact4x4, 1400.0, Sex.MALE)
        assertTrue(dm is BudgetDecision.Rejected)
        // 1400 женщине — бюджет ок; итог плана 968 ккал ниже 1200 → отказ записи.
        val dt = MealPlanBudget.validate(compact4x4, 1400.0, Sex.FEMALE)
        assertTrue(dt is BudgetDecision.Rejected)
        assertEquals(MealPlanBudget.BELOW_FLOOR_MESSAGE_RU, (dt as BudgetDecision.Rejected).reasonRu)
    }

    @Test
    fun `plan total below floor rejected even when budget passes`() {
        // Итог compact4x4 = 180+108+220+165+225+70 = 968 ккал — ниже обоих полов.
        val d = MealPlanBudget.validate(compact4x4, 1500.0, Sex.FEMALE)
        assertTrue(d is BudgetDecision.Rejected)
        assertEquals(MealPlanBudget.BELOW_FLOOR_MESSAGE_RU, (d as BudgetDecision.Rejected).reasonRu)
    }

    @Test
    fun `plan total at or above floor accepted`() {
        val big = """{"m":[[{"name":"Обед","grams":400,"kcal":970,"protein":50,"fat":30,"carb":90},
            {"name":"Ужин","grams":400,"kcal":970,"protein":50,"fat":30,"carb":90}]]}"""
        val d2 = MealPlanBudget.validate(big, 2000.0, Sex.FEMALE)
        assertTrue(d2 is BudgetDecision.Accepted)
        assertEquals(1940.0, (d2 as BudgetDecision.Accepted).totalKcal, 1e-9)
        // Итог ровно на полу (1200 Ж) — принимается (пол строгий: «ниже»).
        val onFloor = """{"m":[[{"name":"A","grams":100,"kcal":600,"protein":30,"fat":15,"carb":50},
            {"name":"B","grams":100,"kcal":600,"protein":30,"fat":15,"carb":50}]]}"""
        assertTrue(MealPlanBudget.validate(onFloor, 1200.0, Sex.FEMALE) is BudgetDecision.Accepted)
    }

    @Test
    fun `frame violations rejected`() {
        // 5 приёмов.
        val five = (1..5).joinToString(",", prefix = """{"m":[""", postfix = "]}") {
            """[{"name":"П$it","grams":100,"kcal":600,"protein":30,"fat":10,"carb":50}]"""
        }
        val d = MealPlanBudget.validate(five, 3000.0, Sex.MALE)
        assertTrue(d is BudgetDecision.Rejected)
        assertEquals(MealPlanBudget.FRAME_MESSAGE_RU, (d as BudgetDecision.Rejected).reasonRu)
        // 5 позиций в приёме.
        val fiveItems = (1..5).joinToString(",", prefix = """{"m":[[""", postfix = "]]}") {
            """{"name":"П$it","grams":100,"kcal":700,"protein":30,"fat":10,"carb":50}"""
        }
        assertTrue(MealPlanBudget.validate(fiveItems, 3500.0, Sex.MALE) is BudgetDecision.Rejected)
    }

    @Test
    fun `4 by 4 frame accepted exactly at limits`() {
        // Рамка ровно 4×4 при валидном итоге:
        val exact = (1..4).joinToString(",", prefix = """{"m":[""", postfix = "]}") { m ->
            (1..4).joinToString(",", prefix = "[", postfix = "]") { i ->
                """{"name":"П$m-$i","grams":100,"kcal":500,"protein":25,"fat":10,"carb":40}"""
            }
        }
        val e = MealPlanBudget.validate(exact, 8000.0, Sex.FEMALE)
        assertTrue(e is BudgetDecision.Accepted)
        assertEquals(8000.0, (e as BudgetDecision.Accepted).totalKcal, 1e-9)
        assertEquals(4, e.meals.size)
        assertTrue(!e.truncated)
    }

    @Test
    fun `truncated accepted plan carries plate flag`() {
        val truncated = compact4x4.substringBefore("""{"name":"Курица"""") + """{"name":"Кур"""
        val d = MealPlanBudget.validate(truncated, 1500.0, Sex.MALE)
        // Итог salvage-плана 180+108+220=508 < 1500 → отказ по полу, не обрезка.
        assertTrue(d is BudgetDecision.Rejected)
        // Тот же обрезанный скелет, но с калорийными позициями → принят с флагом.
        val rich = """{"m":[[{"name":"A","grams":100,"kcal":900,"protein":40,"fat":30,"carb":60},""" +
            """{"name":"B","grams":100,"kcal":700,"protein":30,"fat":20,"carb":50}"""
        val r = MealPlanBudget.validate(rich, 1700.0, Sex.FEMALE)
        assertTrue(r is BudgetDecision.Accepted)
        assertTrue((r as BudgetDecision.Accepted).truncated)
        assertEquals(listOf("A", "B"), r.meals.flatMap { m -> m.items.map { it.name } })
    }

    @Test
    fun `unparsable plan rejected with russian message`() {
        val d = MealPlanBudget.validate("не json вовсе", 2000.0, Sex.FEMALE)
        assertTrue(d is BudgetDecision.Rejected)
        assertEquals(MealPlanBudget.PARSE_MESSAGE_RU, (d as BudgetDecision.Rejected).reasonRu)
    }

    @Test
    fun `budget check precedes structure check`() {
        // Битый JSON + бюджет ниже пола → сначала бюджет (дешёвая проверка).
        val d = MealPlanBudget.validate("мусор{", 900.0, Sex.FEMALE)
        assertTrue(d is BudgetDecision.Rejected)
        assertEquals(MealPlanBudget.BELOW_FLOOR_MESSAGE_RU, (d as BudgetDecision.Rejected).reasonRu)
    }

    @Test
    fun `broken item fields drop only that item`() {
        val raw = """{"m":[[{"name":"Без kcal","grams":100},{"name":"Норм","grams":100,"kcal":700,"protein":30,"fat":20,"carb":50}]]}"""
        val p = MealPlanBudget.parse(raw)
        assertEquals(1, p.meals[0].items.size)
        assertEquals("Норм", p.meals[0].items[0].name)
    }
}
