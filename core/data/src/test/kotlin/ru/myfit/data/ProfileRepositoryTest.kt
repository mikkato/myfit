package ru.myfit.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.myfit.model.ActivityLevel
import ru.myfit.model.ActivityType
import ru.myfit.model.Alcohol
import ru.myfit.model.BfSource
import ru.myfit.model.CookingStyle
import ru.myfit.model.DietStyle
import ru.myfit.model.Formula
import ru.myfit.model.Goal
import ru.myfit.model.Norms
import ru.myfit.model.Profile
import ru.myfit.model.SnackHabit
import ru.myfit.model.Smoking
import ru.myfit.model.Sex
import java.sql.Connection
import java.sql.DriverManager

/**
 * ProfileRepository на реальном SQLite (sqlite-jdbc) поверх ОДНОГО И ТОГО ЖЕ
 * MyFitSchemaV01, что исполняет MyFitDb.onCreate (паттерн SchemaV01Test/донора):
 * round-trip профиля (все колонки модели, включая bf_source) и upsert норм.
 */
class ProfileRepositoryTest {

    /** JDBC-адаптер локального SqlGateway (без зависимости от :core:nutrition). */
    private class JdbcGateway(private val c: Connection) : SqlGateway {
        override fun exec(sql: String, args: List<Any?>) {
            c.prepareStatement(sql).use { ps ->
                args.forEachIndexed { i, v -> ps.setObject(i + 1, v) }
                ps.executeUpdate()
            }
        }

        override fun query(sql: String, args: List<Any?>): List<List<Any?>> =
            c.prepareStatement(sql).use { ps ->
                args.forEachIndexed { i, v -> ps.setObject(i + 1, v) }
                ps.executeQuery().let { rs ->
                    val n = rs.metaData.columnCount
                    buildList {
                        while (rs.next()) add(List(n) { i -> rs.getObject(i + 1) })
                    }
                }
            }
    }

    private class Fixture {
        val conn: Connection = run {
            Class.forName("org.sqlite.JDBC")
            val c = DriverManager.getConnection("jdbc:sqlite::memory:")
            c.autoCommit = true
            c.createStatement().use { s -> MyFitSchemaV01.statements.forEach { s.execute(it) } }
            c
        }
        val repo = ProfileRepository(JdbcGateway(conn))
    }

    private fun profile(
        sex: Sex = Sex.FEMALE,
        bf: Double? = null,
        bfSource: BfSource = BfSource.MANUAL,
        formula: Formula = Formula.AUTO,
        goal: Goal = Goal.LOSS,
        delta: Int = -15,
        override: Int? = null,
        stride: Double? = null,
    ) = Profile(
        sex = sex,
        birthDate = "1990-05-12",
        heightCm = 182.0,
        activity = ActivityLevel.LIGHT,
        bodyFatPct = bf,
        bfSource = bfSource,
        formula = formula,
        goal = goal,
        kcalDeltaPct = delta,
        strideCm = stride,
        targetKcalOverride = override,
        updatedAt = 1_735_000_000_000L,
    )

    @Test
    fun `empty db loads null profile`() {
        val f = Fixture()
        assertNull(f.repo.load())
    }

    @Test
    fun `profile round_trip preserves all model fields`() {
        val f = Fixture()
        val p = profile(
            sex = Sex.MALE,
            bf = 18.5,
            bfSource = BfSource.PHOTO,
            formula = Formula.HB,
            goal = Goal.GAIN,
            delta = 10,
            override = 2600,
            stride = 75.5,
        )
        f.repo.save(p)
        assertEquals(p, f.repo.load())
    }

    @Test
    fun `name round_trip and blank name loads null`() {
        val f = Fixture()
        val p = profile().copy(name = "Михаил")
        f.repo.save(p)
        assertEquals("Михаил", f.repo.load()?.name)
        f.repo.save(p.copy(name = "   "))
        assertNull(f.repo.load()?.name)
    }

    @Test
    fun `null optionals round_trip as nulls`() {
        val f = Fixture()
        val p = profile(bf = null, stride = null, override = null)
        f.repo.save(p)
        val loaded = f.repo.load()!!
        assertNull(loaded.bodyFatPct)
        assertNull(loaded.strideCm)
        assertNull(loaded.targetKcalOverride)
        assertEquals(BfSource.MANUAL, loaded.bfSource) // NOT NULL DEFAULT manual
    }

    @Test
    fun `save is upsert on singleton row`() {
        val f = Fixture()
        f.repo.save(profile(sex = Sex.FEMALE))
        f.repo.save(profile(sex = Sex.MALE, bfSource = BfSource.PHOTO))
        val rows = f.conn.createStatement().use { s ->
            s.executeQuery("SELECT COUNT(*) FROM profiles").let { it.next(); it.getInt(1) }
        }
        assertEquals("профиль — синглтон id=1", 1, rows)
        assertEquals(Sex.MALE, f.repo.load()!!.sex)
        assertEquals(BfSource.PHOTO, f.repo.load()!!.bfSource)
    }

    @Test
    fun `save keeps out_of_model columns untouched on update`() {
        val f = Fixture()
        f.repo.save(profile())
        // Колонки вне Profile-модели: их не должно затаирать повторным save.
        f.conn.createStatement().use { s ->
            s.execute("UPDATE profiles SET goal_weight_kg=78.0, problem_zones='abdomen:low' WHERE id=1")
        }
        f.repo.save(profile(delta = 0))
        val (g, z) = f.conn.createStatement().use { s ->
            s.executeQuery("SELECT goal_weight_kg, problem_zones FROM profiles WHERE id=1")
                .let { it.next(); it.getDouble(1) to it.getString(2) }
        }
        assertEquals(78.0, g, 1e-9)
        assertEquals("abdomen:low", z)
    }

    @Test
    fun `norms upsert round_trip and overwrite`() {
        val f = Fixture()
        val n1 = Norms(bmr = 1654.0, kfa = 1.55, targetKcal = 2179.0, proteinG = 163.4, fatG = 72.6, carbG = 217.9)
        assertNull(f.repo.loadNorms("2026-12-13"))
        f.repo.upsertNorms("2026-12-13", n1)
        assertEquals(n1, f.repo.loadNorms("2026-12-13"))
        // Повторный upsert того же дня — замена, не дубль и не краш.
        val n2 = n1.copy(targetKcal = 2000.0, proteinG = 150.0, fatG = 66.7, carbG = 200.0)
        f.repo.upsertNorms("2026-12-13", n2)
        assertEquals(n2, f.repo.loadNorms("2026-12-13"))
        val rows = f.conn.createStatement().use { s ->
            s.executeQuery("SELECT COUNT(*) FROM norms_daily").let { it.next(); it.getInt(1) }
        }
        assertEquals(1, rows)
    }

    @Test
    fun `all norms lists days`() {
        val f = Fixture()
        val n = Norms(1600.0, 1.4, 2240.0, 168.0, 74.7, 224.0)
        f.repo.upsertNorms("2026-12-12", n)
        f.repo.upsertNorms("2026-12-13", n.copy(targetKcal = 2300.0))
        val all = f.repo.allNorms()
        assertEquals(setOf("2026-12-12", "2026-12-13"), all.keys)
        assertEquals(2240.0, all.getValue("2026-12-12").targetKcal, 1e-9)
        assertTrue(all.getValue("2026-12-13").targetKcal > all.getValue("2026-12-12").targetKcal)
    }

    // ── Анкета владельца (ТЗ §4.8 v1.2, 13.12) ───────────────────────────────

    @Test
    fun `anketa round_trip preserves all questionnaire fields`() {
        val f = Fixture()
        val p = profile().copy(
            activityType = ActivityType.ON_FOOT,
            typicalMeals = listOf("Овсянка", "Курица-гриль", "Борщ"),
            mealFreq = 4,
            snackHabit = SnackHabit.SWEET,
            waterCups = 5,
            sleepHours = 7,
            alcohol = Alcohol.OCCASIONAL,
            smoking = Smoking.QUIT,
            dietStyle = DietStyle.HALAL,
            foodDislikes = "грибы, манка",
            cookingStyle = CookingStyle.MIXED,
        )
        f.repo.save(p)
        assertEquals(p, f.repo.load())
    }

    @Test
    fun `empty anketa round_trips as nulls`() {
        val f = Fixture()
        f.repo.save(profile())
        val loaded = f.repo.load()!!
        assertNull(loaded.activityType)
        assertNull(loaded.typicalMeals)
        assertNull(loaded.mealFreq)
        assertNull(loaded.snackHabit)
        assertNull(loaded.waterCups)
        assertNull(loaded.sleepHours)
        assertNull(loaded.alcohol)
        assertNull(loaded.smoking)
        assertNull(loaded.dietStyle)
        assertNull(loaded.foodDislikes)
        assertNull(loaded.cookingStyle)
    }

    @Test
    fun `meals json helper round trip and broken json tolerated`() {
        val json = ProfileRepository.mealsToJson(listOf("Овсянка", "Курица-гриль"))
        assertEquals(listOf("Овсянка", "Курица-гриль"), ProfileRepository.parseMealsJson(json))
        assertNull(ProfileRepository.parseMealsJson("{не json"))
        assertNull(ProfileRepository.parseMealsJson("{\"a\":1}"))
        // пустые/пробельные элементы вычищаются
        assertEquals(
            listOf("Каша"),
            ProfileRepository.parseMealsJson("""["Каша","  ",""]"""),
        )
    }

    @Test
    fun `update_goal_weight writes only goal column and round-trips`() {
        val f = Fixture()
        f.repo.save(profile())
        // save() до этого не трогал goal_weight_kg; точечный UPDATE — единственный путь.
        assertTrue(f.repo.updateGoalWeight(78.5))
        assertEquals(78.5, f.repo.loadGoalWeightKg()!!, 1e-9)
        // save() после записи цели её сохраняет AS IS (контракт не-затирания).
        f.repo.save(profile(delta = 0))
        assertEquals(78.5, f.repo.loadGoalWeightKg()!!, 1e-9)
        // null — цель снимается; load() профиля не меняется.
        assertTrue(f.repo.updateGoalWeight(null))
        assertNull(f.repo.loadGoalWeightKg())
        assertNotNull(f.repo.load())
    }

    @Test
    fun `update_goal_weight without profile row returns false and creates nothing`() {
        val f = Fixture()
        // Профиль-синглтон ещё не создан — создавать row «на цели» нельзя.
        assertFalse(f.repo.updateGoalWeight(70.0))
        assertNull(f.repo.load())
        val rows = f.conn.createStatement().use { s ->
            s.executeQuery("SELECT COUNT(*) FROM profiles").let { it.next(); it.getInt(1) }
        }
        assertEquals(0, rows)
    }

    @Test
    fun `check constraints reject bad anketa values`() {
        val f = Fixture()
        f.repo.save(profile())
        for (bad in listOf(
            "UPDATE profiles SET meal_freq=7 WHERE id=1",
            "UPDATE profiles SET water_cups=16 WHERE id=1",
            "UPDATE profiles SET sleep_hours=15 WHERE id=1",
            "UPDATE profiles SET smoking='sometimes' WHERE id=1",
            "UPDATE profiles SET diet_style='carnivore' WHERE id=1",
        )) {
            runCatching {
                f.conn.createStatement().use { s -> s.execute(bad) }
            }.onSuccess { error("CHECK не сработал: $bad") }
        }
        // smoking NULL допустим
        f.conn.createStatement().use { s -> s.execute("UPDATE profiles SET smoking=NULL WHERE id=1") }
        assertNull(f.repo.load()!!.smoking)
    }
}
