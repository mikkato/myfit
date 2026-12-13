package ru.myfit.nutrition

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Хост-тесты движка WorkoutAdvisor (ТЗ §7.3/§5.6.3): golden-сверка,
 * детерминизм, Tanaka-зоны, прогрессия/делод, лимиты зон, разбор CSV-входов.
 */
class WorkoutAdvisorTest {

    private fun input(
        exp: TrainExperience = TrainExperience.INTERMEDIATE,
        goal: TrainGoal = TrainGoal.FAT_LOSS,
        eq: Set<Equipment> = setOf(Equipment.BODYWEIGHT, Equipment.DUMBBELLS, Equipment.GYM_FULL),
        days: Int = 4,
        zones: List<ZonePriority> = emptyList(),
        age: Int = 30,
    ) = PlanInput(exp, goal, eq, days, zones, age)

    private fun goldenFromDisk(): String {
        val cp = javaClass.classLoader?.getResourceAsStream("golden/workout_plan.json")
        val text = cp?.reader(Charsets.UTF_8).use { it?.readText() }
            ?: java.io.File("C:/Users/mikkato/myfit/tests/golden/workout_plan.json")
                .readText(Charsets.UTF_8) // fallback — та же фикстура с диска (§15)
        return text.trimEnd('\n', '\r')
    }

    // ── golden + детерминизм ──────────────────────────────────────────────────

    @Test
    fun `golden fixture matches`() {
        val plan = WorkoutAdvisor.plan(
            input(
                days = 4,
                zones = PlanInput.parseProblemZones("glutes:medium,abdomen:low"),
                age = 30,
            ),
        )
        assertEquals(goldenFromDisk(), plan.toJson())
    }

    @Test
    fun `same input produces identical plan`() {
        val a = WorkoutAdvisor.plan(input(days = 5, zones = listOf(ZonePriority(BodyZone.ARMS, ZoneSeverity.MEDIUM))))
        val b = WorkoutAdvisor.plan(input(days = 5, zones = listOf(ZonePriority(BodyZone.ARMS, ZoneSeverity.MEDIUM))))
        assertEquals(a.toJson(), b.toJson())
    }

    // ── Tanaka (208 − 0.7×возраст, ТЗ §7.3) ───────────────────────────────────

    @Test
    fun `tanaka hr max and zones`() {
        // Возраст 30: 208 − 21 = 187. Z1 floor(93.5)=93..floor(112.2)=112,
        // Z2 112..floor(130.9)=130, Z3 130..round(149.6)=150.
        val z = WorkoutAdvisor.cardioZones(30)
        assertEquals(187, z.hrMax)
        assertEquals(93, z.z1Low); assertEquals(112, z.z1High)
        assertEquals(112, z.z2Low); assertEquals(130, z.z2High)
        assertEquals(130, z.z3Low); assertEquals(150, z.z3High)
        // Возраст 35: 208 − 24.5 = 183.5 → roundToInt (half-up) = 184.
        assertEquals(184, WorkoutAdvisor.cardioZones(35).hrMax)
    }

    // ── выбор сплита ──────────────────────────────────────────────────────────

    @Test
    fun `split selection by days`() {
        assertEquals("full_body", WorkoutAdvisor.plan(input(days = 1)).split)
        assertEquals(listOf("full_body"), WorkoutAdvisor.plan(input(days = 1)).days.map { it.block })
        assertEquals(listOf("full_body", "full_body"), WorkoutAdvisor.plan(input(days = 2)).days.map { it.block })
        assertEquals("ppl", WorkoutAdvisor.plan(input(days = 3)).split)
        assertEquals(listOf("push", "pull", "legs"), WorkoutAdvisor.plan(input(days = 3)).days.map { it.block })
        assertEquals(listOf("push", "pull", "legs", "push"), WorkoutAdvisor.plan(input(days = 4)).days.map { it.block })
        assertEquals(listOf("push", "pull", "legs", "push", "pull"), WorkoutAdvisor.plan(input(days = 5)).days.map { it.block })
        assertEquals(listOf("push", "pull", "legs", "push", "pull", "legs"), WorkoutAdvisor.plan(input(days = 6)).days.map { it.block })
    }

    @Test
    fun `day size by experience`() {
        // full-body — 4; PPL beginner — 4; PPL intermediate — 5.
        assertEquals(4, WorkoutAdvisor.plan(input(days = 2, exp = TrainExperience.ADVANCED)).days[0].exercises.size)
        assertEquals(4, WorkoutAdvisor.plan(input(days = 3, exp = TrainExperience.BEGINNER)).days[0].exercises.size)
        assertEquals(5, WorkoutAdvisor.plan(input(days = 3, exp = TrainExperience.INTERMEDIATE)).days[0].exercises.size)
    }

    @Test
    fun `bodyweight only plan uses bodyweight moves`() {
        val plan = WorkoutAdvisor.plan(input(days = 3, exp = TrainExperience.BEGINNER, eq = setOf(Equipment.BODYWEIGHT)))
        val names = plan.days[0].exercises.map { it.name }
        assertTrue("Отжимания" in names)
        assertTrue(names.none { "гантел" in it.lowercase() || "штанг" in it.lowercase() })
    }

    // ── подходы: опыт × цель ──────────────────────────────────────────────────

    @Test
    fun `base sets by experience and endurance`() {
        assertEquals(2, WorkoutAdvisor.plan(input(days = 3, exp = TrainExperience.BEGINNER)).days[0].exercises.first().baseSets)
        assertEquals(3, WorkoutAdvisor.plan(input(days = 3, exp = TrainExperience.INTERMEDIATE)).days[0].exercises.first().baseSets)
        // endurance: −1, минимум 2 → intermediate 3−1=2; beginner остаётся 2.
        assertEquals(2, WorkoutAdvisor.plan(input(days = 3, exp = TrainExperience.INTERMEDIATE, goal = TrainGoal.ENDURANCE)).days[0].exercises.first().baseSets)
        assertEquals(2, WorkoutAdvisor.plan(input(days = 3, exp = TrainExperience.BEGINNER, goal = TrainGoal.ENDURANCE)).days[0].exercises.first().baseSets)
    }

    // ── прогрессия +10 %/нед → плато нед.4 → делод нед.5 (ТЗ §7.3) ────────────

    @Test
    fun `progression cycle factors`() {
        val plan = WorkoutAdvisor.plan(input(days = 3))
        assertEquals(1.0, plan.progressionFactor(1), 1e-9)
        assertEquals(1.1, plan.progressionFactor(2), 1e-9)
        assertEquals(1.2, plan.progressionFactor(3), 1e-9)
        assertEquals(1.3, plan.progressionFactor(4), 1e-9) // плато
        assertEquals(0.6, plan.progressionFactor(5), 1e-9) // делод
        assertEquals(1.0, plan.progressionFactor(6), 1e-9) // цикл сначала
        assertEquals(0.6, plan.progressionFactor(10), 1e-9)
    }

    @Test
    fun `sets at week scale base but not zone bonus`() {
        val e = Exercise("Тест", setOf(MuscleGroup.CHEST), true, baseSets = 3, bonusSets = 2)
        val plan = WorkoutAdvisor.plan(input(days = 3))
        // w1: 3×1.0+2 = 5; w3: round(3×1.2=3.6)=4 → 6; w4: round(3.9)=4 → 6;
        // w5 (делод): round(1.8)=2 → 4 (бонус зоны не масштабируется).
        assertEquals(5, plan.setsAtWeek(e, 1))
        assertEquals(6, plan.setsAtWeek(e, 3))
        assertEquals(6, plan.setsAtWeek(e, 4))
        assertEquals(4, plan.setsAtWeek(e, 5))
    }

    // ── перераспределение объёма по зонам (§5.6.3) ────────────────────────────

    @Test
    fun `priority zone adds one exercise and up to two sets`() {
        val plan = WorkoutAdvisor.plan(
            input(days = 3, eq = setOf(Equipment.BODYWEIGHT), zones = listOf(ZonePriority(BodyZone.GLUTES, ZoneSeverity.MEDIUM))),
        )
        val legs = plan.days.first { it.block == "legs" }
        // +1 целевое упражнение (не было в шаблоне bodyweight-дней).
        assertTrue("Махи ногой в сторону" in legs.exercises.map { it.name })
        // Суммарный бонус зоны ≤ +2 подхода на неделю, и не меньше +1.
        val bonus = plan.days.sumOf { d ->
            d.exercises.filter { MuscleGroup.GLUTES in it.muscles }.sumOf { it.bonusSets }
        }
        assertTrue("бонус-подходы $bonus не в 1..2", bonus in 1..2)
    }

    @Test
    fun `zone bonus never exceeds plus two sets per zone per week`() {
        val plan = WorkoutAdvisor.plan(
            input(days = 6, zones = listOf(ZonePriority(BodyZone.CHEST, ZoneSeverity.MEDIUM))),
        )
        val bonus = plan.days.sumOf { d ->
            d.exercises.filter { MuscleGroup.CHEST in it.muscles }.sumOf { it.bonusSets }
        }
        assertTrue("бонус-подходы $bonus > 2", bonus <= 2)
    }

    @Test
    fun `cardio zones independent of priority zones`() {
        val noZones = WorkoutAdvisor.plan(input(days = 3, age = 40))
        val withZones = WorkoutAdvisor.plan(
            input(days = 3, age = 40, zones = PlanInput.parseProblemZones("calves:medium,chest:low")),
        )
        assertEquals(noZones.zones, withZones.zones)
    }

    @Test
    fun `zones applied report in csv order`() {
        val plan = WorkoutAdvisor.plan(
            input(days = 3, zones = PlanInput.parseProblemZones("glutes:medium,abdomen:low,calves:medium")),
        )
        val applied = plan.zonesApplied.map { it.zone.dbKey }
        // Все три применимы: glutes/calves покрывают legs, abdomen берёт свободный слот.
        assertEquals(listOf("glutes", "abdomen", "calves"), applied)
    }

    // ── разбор входов (profiles-сырьё, ТЗ §4.8) ───────────────────────────────

    @Test
    fun `problem zones csv parsing rejects broken and high`() {
        assertEquals(
            listOf(ZonePriority(BodyZone.ABDOMEN, ZoneSeverity.LOW)),
            PlanInput.parseProblemZones("abdomen:low"),
        )
        // 'high' вырезан (C-7), битый severity/зона/формат — в корзину.
        assertTrue(PlanInput.parseProblemZones("chest:high").isEmpty())
        assertTrue(PlanInput.parseProblemZones("waist:low").isEmpty())
        assertTrue(PlanInput.parseProblemZones("chest:").isEmpty())
        assertTrue(PlanInput.parseProblemZones("").isEmpty())
        assertTrue(PlanInput.parseProblemZones(null).isEmpty())
        assertEquals(
            listOf(ZonePriority(BodyZone.BACK, ZoneSeverity.MEDIUM), ZonePriority(BodyZone.CALVES, ZoneSeverity.LOW)),
            PlanInput.parseProblemZones("back:medium, junk, calves:low, chest:high"),
        )
        // Повтор зоны — первая запись побеждает.
        assertEquals(
            listOf(ZonePriority(BodyZone.BACK, ZoneSeverity.MEDIUM)),
            PlanInput.parseProblemZones("back:medium,back:low"),
        )
    }

    @Test
    fun `from profile maps raw profile fields`() {
        val p = PlanInput.fromProfile(
            trainExperience = "advanced",
            trainGoal = "muscle_gain",
            equipmentJson = """["none","dumbbells","kettlebell"]""",
            trainDaysPref = 9,
            problemZonesCsv = "arms:low",
            ageYears = 25,
        )
        assertEquals(TrainExperience.ADVANCED, p.experience)
        assertEquals(TrainGoal.MUSCLE_GAIN, p.goal)
        assertEquals(setOf(Equipment.DUMBBELLS), p.equipment) // 'none' и неизвестный ключ отброшены
        assertEquals(6, p.days) // clamp 1..6
        assertEquals(listOf(ZonePriority(BodyZone.ARMS, ZoneSeverity.LOW)), p.zones)
    }

    @Test
    fun `equipment none or empty falls back to bodyweight`() {
        val p1 = PlanInput.fromProfile(null, null, """["none"]""", 3, null, 30)
        assertEquals(setOf(Equipment.BODYWEIGHT), p1.equipment)
        val p2 = PlanInput.fromProfile(null, null, null, 3, null, 30)
        assertEquals(setOf(Equipment.BODYWEIGHT), p2.equipment)
        // CSV-fallback для ручного ввода.
        val p3 = PlanInput.fromProfile(null, null, "gym_full", 3, null, 30)
        assertEquals(setOf(Equipment.GYM_FULL), p3.equipment)
    }

    @Test
    fun `unknown enum keys degrade to defaults`() {
        assertEquals(TrainExperience.NONE, TrainExperience.fromKey("wizard"))
        assertEquals(TrainGoal.HEALTH, TrainGoal.fromKey(null))
        assertNull(BodyZone.fromKey("soul"))
        assertNull(ZoneSeverity.fromKey("high"))
    }

    @Test
    fun `days out of range rejected by plan`() {
        assertFalse(runCatching { WorkoutAdvisor.plan(input(days = 0)).split.isEmpty() }.isSuccess)
        assertFalse(runCatching { WorkoutAdvisor.plan(input(days = 7)).split.isEmpty() }.isSuccess)
    }
}
