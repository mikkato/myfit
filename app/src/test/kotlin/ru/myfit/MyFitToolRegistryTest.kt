package ru.myfit

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.myfit.data.ProfileRepository
import ru.myfit.data.TrendRepository
import ru.myfit.nutrition.DiaryRepository

/**
 * Unit-тесты диспетчера инструментов ассистента (М5-2) на фейках SqlGateway
 * (паттерн McpChatToolsTest: без SQLite и без сети). Фейк матчит SQL по
 * ключевым фрагментам и отвечает каноническими строками репозиториев;
 * подтверждение записи (pending → commit), graceful-деградация рецептов,
 * graceful-ошибки. org.json на JVM — заглушки android.jar, разбор ответов
 * делает JsonLite (тот же парсер, что в диспетчере).
 */
class MyFitToolRegistryTest {

    /**
     * Фейк обоих SqlGateway-типов: query — по первому совпавшему ключу в SQL,
     * exec — журнал (для INSERT дневника), last_insert_rowid — счётчик.
     */
    private class FakeGateway(
        private val canned: List<Triple<String, List<List<Any?>>, (List<Any?>) -> Unit>> = emptyList(),
    ) : ru.myfit.nutrition.SqlGateway {

        val execs = mutableListOf<Pair<String, List<Any?>>>()
        private var nextId = 1L

        override fun exec(sql: String, args: List<Any?>) {
            execs += sql to args
            if (sql.contains("INSERT")) nextId++
            canned.firstOrNull { sql.contains(it.first) }?.third?.invoke(args)
        }

        override fun query(sql: String, args: List<Any?>): List<List<Any?>> {
            if (sql.contains("last_insert_rowid")) return listOf(listOf(nextId - 1))
            return canned.firstOrNull { sql.contains(it.first) }?.second ?: emptyList()
        }

        /**
         * Второй SqlGateway (модуля :core:data) — делегат: класс, наследующий
         * сразу оба прототипа, компилятор запрещает (у обоих default для args).
         */
        val asDataGateway = object : ru.myfit.data.SqlGateway {
            override fun exec(sql: String, args: List<Any?>) = this@FakeGateway.exec(sql, args)
            override fun query(sql: String, args: List<Any?>) = this@FakeGateway.query(sql, args)
        }
    }

    private val day = "2026-12-13"

    /** Дневник: одна запись «Творог 5%» (246 ккал) + норма 2200 на [day]. */
    private fun diaryCanned() = listOf(
        // DiaryRepository.dayTotals: SELECT COALESCE(SUM(kcal),0)… FROM food_entries WHERE day=?
        Triple(
            "COALESCE(SUM(kcal),0)",
            listOf(listOf(246.0, 33.0, 10.0, 7.2)),
            { _: List<Any?> -> },
        ),
        // DiaryRepository.entriesForDay — строка FoodEntry (13 колонок).
        Triple(
            "SELECT id, day, meal_type",
            listOf(
                listOf(
                    1L, day, "breakfast", "usr:1", "Творог 5%", 200.0, 246.0,
                    33.0, 10.0, 7.2, 100.0, 1L, null,
                ),
            ),
            { _: List<Any?> -> },
        ),
        // ProfileRepository.loadNorms
        Triple(
            "FROM norms_daily WHERE day = ?",
            listOf(listOf(1700.0, 1.4, 2200.0, 120.0, 70.0, 240.0)),
            { _: List<Any?> -> },
        ),
    )

    private inner class Fixture(today: String = day) {
        val gateway = FakeGateway(diaryCanned())
        val registry = MyFitToolRegistry(
            diary = DiaryRepository(gateway),
            profiles = ProfileRepository(gateway.asDataGateway),
            trends = TrendRepository(gateway.asDataGateway),
            gateway = gateway,
            today = { today },
        )
    }

    private fun json(text: String) = JsonLite.parseObject(text) ?: error("не json: $text")

    // ── маршрутизация и подтверждение ─────────────────────────────────────────

    @Test
    fun `только mf_diary_add требует подтверждения`() {
        val registry = Fixture().registry
        assertTrue(registry.requiresConfirmation(MyFitToolRegistry.TOOL_DIARY_ADD))
        MyFitToolRegistry.TOOL_NAMES.forEach { name ->
            assertEquals(name == MyFitToolRegistry.TOOL_DIARY_ADD, registry.requiresConfirmation(name))
        }
    }

    @Test
    fun `неизвестный инструмент — русская ошибка без исключения`() = runBlocking {
        val out = json(Fixture().registry.execute("mf_hack", "{}"))
        assertEquals("error", out["status"])
        assertTrue((out["note"] as String).contains("неизвестен"))
    }

    @Test
    fun `битые аргументы — русская ошибка`() = runBlocking {
        val out = json(Fixture().registry.execute("mf_norms", "{сломанно"))
        assertEquals("error", out["status"])
    }

    @Test
    fun `mf_diary_add — черновик pending, в БД не пишет`() = runBlocking {
        val f = Fixture()
        val out = json(
            f.registry.execute(
                "mf_diary_add",
                """{"product_name":"Кефир 1%","grams":250,"kcal_100g":40,
                    "protein_100g":3,"fat_100g":1,"carb_100g":4,"meal":"snack"}""",
            ),
        )
        assertEquals("pending_confirmation", out["status"])
        assertEquals(MyFitToolRegistry.TOOL_DIARY_ADD, out["tool"])
        val draft = out["draft"] as Map<*, *>
        assertEquals(day, draft["day"])
        assertEquals("snack", draft["meal"])
        assertEquals(100.0, (draft["kcal"] as Number).toDouble(), 0.001)
        assertEquals(7.5, (draft["protein_g"] as Number).toDouble(), 0.001)
        // Записи не было: ни одного exec.
        assertTrue(f.gateway.execs.isEmpty())
    }

    @Test
    fun `mf_diary_add — отказ на нулевых граммах и без ккал`() = runBlocking {
        val registry = Fixture().registry
        assertEquals(
            "error",
            json(registry.execute("mf_diary_add", """{"product_name":"Х","grams":0,"kcal_100g":100}"""))["status"],
        )
        assertEquals(
            "error",
            json(registry.execute("mf_diary_add", """{"product_name":"Х","grams":100}"""))["status"],
        )
    }

    @Test
    fun `commit — пишетFoodEntry с каноническими полями и возвращает id`() = runBlocking {
        val f = Fixture()
        val pending = f.registry.execute(
            "mf_diary_add",
            """{"product_name":"Кефир 1%","grams":250,"kcal_100g":40,"meal":"dinner"}""",
        )
        val recorded = json(f.registry.commit(pending))
        assertEquals("recorded", recorded["status"])
        assertEquals(1L, (recorded["id"] as Number).toLong())
        // Запись ушла ровно одна — INSERT в food_entries.
        assertEquals(1, f.gateway.execs.size)
        val (sql, args) = f.gateway.execs.single()
        assertTrue(sql.contains("INSERT INTO food_entries"))
        assertEquals(day, args[0])
        assertEquals("dinner", args[1])
        assertEquals("Кефир 1%", args[3])
        assertEquals(250.0, args[4] as Double, 0.001)
        assertEquals(100.0, args[5] as Double, 0.001)
        assertTrue(recorded.containsKey("id"))
    }

    @Test
    fun `commit — мусор вместо черновика отклонён по-русски, БД не тронута`() {
        val f = Fixture()
        val out = json(f.registry.commit("""{"status":"recorded"}"""))
        assertEquals("error", out["status"])
        assertTrue((out["note"] as String).contains("Черновик"))
        assertEquals("error", json(f.registry.commit("не json вообще"))["status"])
        assertTrue(f.gateway.execs.isEmpty())
    }

    // ── чтение ────────────────────────────────────────────────────────────────

    @Test
    fun `mf_diary_day — итоги, остаток до нормы и список приёмов`() = runBlocking {
        val out = json(Fixture().registry.execute("mf_diary_day", "{}"))
        assertEquals(day, out["day"])
        assertEquals(246.0, (out["kcal"] as Number).toDouble(), 0.001)
        assertEquals(2200.0, (out["target_kcal"] as Number).toDouble(), 0.001)
        assertEquals(1954.0, (out["remaining_kcal"] as Number).toDouble(), 0.001)
        val entries = out["entries"] as List<*>
        assertEquals(1, entries.size)
        assertTrue((out["note"] as String).contains("остаётся"))
    }

    @Test
    fun `mf_diary_day — явная битая дата отклоняется`() = runBlocking {
        val out = json(Fixture().registry.execute("mf_diary_day", """{"day":"13.12.2026"}"""))
        assertEquals("error", out["status"])
    }

    @Test
    fun `mf_norms — норма дня из norms_daily`() = runBlocking {
        val out = json(Fixture().registry.execute("mf_norms", """{"day":"$day"}"""))
        assertEquals(2200.0, (out["target_kcal"] as Number).toDouble(), 0.001)
        assertEquals(120.0, (out["protein_g"] as Number).toDouble(), 0.001)
    }

    @Test
    fun `mf_norms — без нормы not_found по-русски`() = runBlocking {
        val gateway = FakeGateway() // пустой каталожный ответ
        val registry = MyFitToolRegistry(
            diary = DiaryRepository(gateway),
            profiles = ProfileRepository(gateway.asDataGateway),
            trends = TrendRepository(gateway.asDataGateway),
            gateway = gateway,
            today = { day },
        )
        val out = json(registry.execute("mf_norms", "{}"))
        assertEquals("not_found", out["status"])
        assertTrue((out["note"] as String).contains("Настройках"))
    }

    @Test
    fun `mf_steps — сумма и среднее по окну дней`() = runBlocking {
        val gateway = FakeGateway(
            listOf(
                Triple(
                    "FROM steps_daily",
                    listOf<List<Any?>>(
                        listOf("2026-12-12", 8000L, "hc", null, null),
                        listOf("2026-12-13", 4000L, "sensor", null, null),
                    ),
                    { _: List<Any?> -> },
                ),
            ),
        )
        val registry = MyFitToolRegistry(
            diary = DiaryRepository(gateway),
            profiles = ProfileRepository(gateway.asDataGateway),
            trends = TrendRepository(gateway.asDataGateway),
            gateway = gateway,
            today = { day },
        )
        val out = json(registry.execute("mf_steps", """{"days":7}"""))
        assertEquals(12000, (out["total_steps"] as Number).toInt())
        assertEquals(6000, (out["average_steps"] as Number).toInt())
        assertEquals("2026-12-07", out["from"])
        assertEquals(2, (out["days"] as List<*>).size)
    }

    @Test
    fun `mf_product_search — свои товары в приоритете, ref usr id, срез OFF добивает`() = runBlocking {
        val gateway = FakeGateway(
            listOf(
                Triple(
                    "FROM user_products WHERE",
                    listOf<List<Any?>>(listOf(1L, "Творог 5%", "Домик", 123.0, 17.2, 0.2, 1.8)),
                    { _: List<Any?> -> },
                ),
                Triple(
                    "FROM products WHERE",
                    listOf<List<Any?>>(
                        listOf("off", "4600000000017", "Творог 9%", null, 160.0, 16.5, 9.0, 1.3),
                    ),
                    { _: List<Any?> -> },
                ),
            ),
        )
        val registry = MyFitToolRegistry(
            diary = DiaryRepository(gateway),
            profiles = ProfileRepository(gateway.asDataGateway),
            trends = TrendRepository(gateway.asDataGateway),
            gateway = gateway,
            today = { day },
        )
        val out = json(registry.execute("mf_product_search", """{"query":"творог"}"""))
        assertEquals(2, (out["found"] as Number).toInt())
        val products = out["products"] as List<*>
        assertEquals("usr:1", (products[0] as Map<*, *>)["product_ref"])
        assertEquals("off:4600000000017", (products[1] as Map<*, *>)["product_ref"])
    }

    @Test
    fun `mf_product_search — пусто не ошибка, а not_found`() = runBlocking {
        val out = json(Fixture().registry.execute("mf_product_search", """{"query":"драже"}"""))
        assertEquals("not_found", out["status"])
    }

    // ── рецепты ВкусВилла ─────────────────────────────────────────────────────

    @Test
    fun `mf_recipe — без моста graceful unavailable с русской подсказкой`() = runBlocking {
        val out = json(Fixture().registry.execute("mf_recipe_calories_remaining", "{}"))
        assertEquals("unavailable", out["status"])
        assertTrue(
            (out["note"] as String).contains("ВкусВилла") || (out["note"] as String).contains("ВкусВилл"),
        )
    }

    @Test
    fun `mf_recipe — остаток считается по дневнику и норме, мост получает число`() = runBlocking {
        var received = -1
        val gateway = FakeGateway(diaryCanned())
        val registry = MyFitToolRegistry(
            diary = DiaryRepository(gateway),
            profiles = ProfileRepository(gateway.asDataGateway),
            trends = TrendRepository(gateway.asDataGateway),
            gateway = gateway,
            recipes = { _, kcalRemaining ->
                received = kcalRemaining
                """{"recipes":[{"title":"Салат"}]}"""
            },
            today = { day },
        )
        val out = json(registry.execute("mf_recipe_calories_remaining", """{"query":"лёгкий"}"""))
        assertEquals(1954, received)
        assertTrue(out.containsKey("recipes"))
    }

    @Test
    fun `mf_recipe — явный kcal_remaining приоритетнее расчёта`() = runBlocking {
        var received = -1
        val registry = MyFitToolRegistry(
            diary = DiaryRepository(FakeGateway(diaryCanned())),
            profiles = ProfileRepository(FakeGateway(diaryCanned()).asDataGateway),
            trends = TrendRepository(FakeGateway(diaryCanned()).asDataGateway),
            gateway = FakeGateway(diaryCanned()),
            recipes = { _, kcalRemaining ->
                received = kcalRemaining
                "{}"
            },
            today = { day },
        )
        registry.execute("mf_recipe_calories_remaining", """{"kcal_remaining":500}""")
        assertEquals(500, received)
    }

    @Test
    fun `mf_recipe — мост упал — error по-русски, без исключения`() = runBlocking {
        val gateway = FakeGateway(diaryCanned())
        val registry = MyFitToolRegistry(
            diary = DiaryRepository(gateway),
            profiles = ProfileRepository(gateway.asDataGateway),
            trends = TrendRepository(gateway.asDataGateway),
            gateway = gateway,
            recipes = { _, _ -> error("Сервер ВкусВилл выключен или не настроен") },
            today = { day },
        )
        val out = json(registry.execute("mf_recipe_calories_remaining", """{"kcal_remaining":500}"""))
        assertEquals("error", out["status"])
        assertTrue((out["note"] as String).contains("Рецепты"))
    }

    @Test
    fun `mf_recipe — без нормы и без kcal_remaining — понятная ошибка`() = runBlocking {
        val gateway = FakeGateway()
        val registry = MyFitToolRegistry(
            diary = DiaryRepository(gateway),
            profiles = ProfileRepository(gateway.asDataGateway),
            trends = TrendRepository(gateway.asDataGateway),
            gateway = gateway,
            recipes = { _, _ -> "{}" },
            today = { day },
        )
        val out = json(registry.execute("mf_recipe_calories_remaining", "{}"))
        assertEquals("error", out["status"])
        assertTrue((out["note"] as String).contains("остаток"))
    }

    // ── JsonLite ──────────────────────────────────────────────────────────────

    @Test
    fun `jsonLite — вложенность, экран-символы, числа, отказ на мусоре`() {
        val parsed = JsonLite.parseObject(
            "{\"a\":\"тег" + '\\' + "n" + '\\' + "u0433\"," +
                "\"b\":[1,2.5,true,null,{\"c\":\"d\"}],\"e\":{\"f\":-3.25},\"g\":false}",
        )!!
        // "\n"-escape → перевод строки, "\u0433" → «г».
        assertEquals("тег\nг", parsed["a"])
        val list = parsed["b"] as List<*>
        assertEquals(1.0, list[0] as Double, 0.0)
        assertEquals(2.5, list[1] as Double, 0.0)
        assertEquals(true, list[2])
        assertNull(list[3])
        assertEquals("d", (list[4] as Map<*, *>)["c"])
        assertEquals(-3.25, (parsed["e"] as Map<*, *>)["f"] as Double, 0.0)
        assertEquals(false, parsed["g"])
        assertNull(JsonLite.parseObject("{a:1}"))
        assertNull(JsonLite.parseObject("{\"a\":1} trailing"))
        assertNull(JsonLite.parseObject("[1,2]"))
    }

    @Test
    fun `jsonOf — экранирование ключей и строк, null-фрагменты`() {
        val text = jsonOf(
            "ке\"й" to JsonLite.str("строка\\со"),
            "n" to 42,
            "z" to JsonLite.raw("null"),
        )
        val parsed = JsonLite.parseObject(text)!!
        assertEquals("строка\\со", parsed["ке\"й"])
        assertEquals(42.0, parsed["n"] as Double, 0.0)
        assertNull(parsed["z"])
        assertFalse(text.contains("\n"))
    }

    // ── Правка владельца 19.12: read-инструменты данных здоровья ────────────

    /** Реестр со всеми репозиториями здоровья на одном фейк-гейте. */
    private inner class HealthFixture(today: String = day) {
        val gateway = FakeGateway(
            listOf(
                Triple("FROM sleep_daily", listOf(
                    listOf("2026-12-12", 420L, 90L, 250L, 80L, 15L, "23:30", "07:00", "zip"),
                    listOf("2026-12-13", 380L, 70L, 220L, 70L, 20L, "00:10", "07:00", "hc"),
                ), {}),
                Triple("FROM weight_log ORDER BY created_at ASC", listOf(
                    listOf(1L, "2026-12-01", 82.4, "zip", 1_000L),
                    listOf(2L, "2026-12-13", 81.8, "manual", 2_000L),
                ), {}),
                Triple("FROM weight_log ORDER BY day DESC", listOf(
                    listOf(2L, "2026-12-13", 81.8, "manual", 2_000L),
                ), {}),
                Triple("SELECT goal_weight_kg", listOf(listOf(78.0)), {}),
                Triple("FROM vitals_daily", listOf(
                    listOf("2026-12-13", 58, 62.0, 97.0, 21.5, 44.0, 178.0, "zip"),
                ), {}),
                Triple("FROM food_entries", listOf(
                    listOf("2026-12-12", 2450.0, 130.0, 90.0, 260.0),
                    listOf("2026-12-13", 1980.0, 110.0, 60.0, 220.0),
                ), {}),
                Triple("FROM norms_daily", listOf(
                    listOf("2026-12-12", 2200.0),
                    listOf("2026-12-13", 2200.0),
                ), {}),
            ),
        )
        val registry = MyFitToolRegistry(
            diary = DiaryRepository(gateway),
            profiles = ProfileRepository(gateway.asDataGateway),
            trends = TrendRepository(gateway.asDataGateway),
            gateway = gateway,
            today = { today },
            sleep = ru.myfit.data.SleepRepository(gateway.asDataGateway),
            weight = ru.myfit.data.WeightRepository(gateway.asDataGateway),
            vitals = ru.myfit.data.VitalsRepository(gateway.asDataGateway),
        )
    }

    @Test
    fun `mf_sleep отдаёт фазы и среднее`() = runBlocking {
        val f = HealthFixture()
        val out = json(f.registry.execute("mf_sleep", """{"days": 7}"""))
        assertEquals(400L, (out["average_duration_min"] as Number).toLong())
        @Suppress("UNCHECKED_CAST")
        val days = out["days"] as List<*>
        assertEquals(2, days.size)
    }

    @Test
    fun `mf_weight отдаёт последний замер, цель и дельту`() = runBlocking {
        val f = HealthFixture()
        val out = json(f.registry.execute("mf_weight", "{}"))
        assertEquals(81.8, (out["latest_kg"] as Number).toDouble(), 0.001)
        assertEquals(78.0, (out["goal_kg"] as Number).toDouble(), 0.001)
        assertEquals(-0.6, (out["period_delta_kg"] as Number).toDouble(), 0.001)
    }

    @Test
    fun `mf_vitals отдаёт метрики дня`() = runBlocking {
        val f = HealthFixture()
        val out = json(f.registry.execute("mf_vitals", """{"days": 14}"""))
        @Suppress("UNCHECKED_CAST")
        val days = out["days"] as List<*>
        assertEquals(1, days.size)
    }

    @Test
    fun `mf_diary_range считает суммы и превышения нормы`() = runBlocking {
        val f = HealthFixture()
        val out = json(f.registry.execute(
            "mf_diary_range", """{"from_day": "2026-12-12", "to_day": "2026-12-13"}""",
        ))
        assertEquals(4430.0, (out["total_kcal"] as Number).toDouble(), 0.001)
        assertEquals(1, (out["days_over_norm"] as Number).toInt())
        assertEquals(2, (out["days_with_entries"] as Number).toInt())
    }

    @Test
    fun `mf_diary_range отклоняет битую дату и переворот окна`() = runBlocking {
        val f = HealthFixture()
        assertTrue(f.registry.execute("mf_diary_range", """{"from_day": "12.12.2026"}""")
            .contains("YYYY-MM-DD"))
        assertTrue(f.registry.execute(
            "mf_diary_range", """{"from_day": "2026-12-13", "to_day": "2026-12-01"}""",
        ).contains("раньше"))
    }

    @Test
    fun `инструменты здоровья graceful без репозиториев`() = runBlocking {
        val plain = Fixture().registry
        for (tool in listOf("mf_sleep", "mf_weight", "mf_vitals")) {
            val out = json(plain.execute(tool, "{}"))
            assertEquals("unavailable", out["status"].toString())
        }
    }
}
