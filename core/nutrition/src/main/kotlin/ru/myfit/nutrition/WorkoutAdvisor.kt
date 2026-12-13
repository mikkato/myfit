package ru.myfit.nutrition

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Детерминированный движок недельного плана тренировок (ТЗ §7.3
 * `myfit_workout_recommend`, перераспределение объёма по §5.6.3, кардио-зоны
 * по Tanaka `208 − 0.7×возраст` [MED: Tanaka]). Чистый Kotlin, без рандома и
 * без ввода-вывода: тот же вход → побайтово тот же план (golden-тест
 * `tests/golden/workout_plan.json`).
 *
 * Замороженные детерминизм-решения автора (детализируют ТЗ; зафиксированы и
 * в отчёте как уточнения формата):
 *  1. дни недели идут в естественном порядке цикла (push→pull→legs без перестановки);
 *  2. сплит: 1–2 дня → full-body; 3+ дня → ротация push/pull/legs по модулю
 *     цикла (дни нумеруются 0..; 3 дня → push,pull,legs; 4 → +push;
 *     5 → +push,pull; 6 → +push,pull,legs);
 *  3. размер дня: full-body — 4 упражнения; PPL — 4 (beginner/none) или
 *     5 (intermediate/advanced); шаблон = составные движения по приоритету
 *     оборудования, затем аксессуары до размера дня;
 *  4. базовые подходы: none/beginner — 2; intermediate/advanced — 3
 *     (endurance −1, минимум 2);
 *  5. перераспределение по зонам (§5.6.3): на приоритетную зону — ровно +1
 *     упражнение (целевой аксессуар) и +1–2 подхода, лимит +2 подхода/зону на
 *     неделю; слотов на день — не более размера дня +2 (суммарно по зонам);
 *     бонусные подходы прибавляются к шаблону ДО прогрессии и не масштабируются
 *     делодом (составные движения имеют приоритет — бонус садится на них);
 *     кардио-блок от зон не меняется;
 *  6. прогрессия объёма по календарной неделе цикла 1..5: +10 %/нед до плато
 *     на неделе 4 (коэффициенты 1.0/1.1/1.2/1.3), неделя 5 — делод ×0.6
 *     (сброс плато), цикл повторяется; пропущенные недели объём не откатывают
 *     (ТЗ v1.1, A-MINOR) — календарный номер недели передаёт вызывающий код;
 *  7. ЧСС-зоны: ЧССмакс = round(208 − 0.7×возраст); Z1 50–60 %, Z2 60–70 %,
 *     Z3 70–80 % (границы floor, верх Z3 — round);
 *  8. парсинг входов: equipment 'none'/пусто → bodyweight; неизвестные ключи
 *     оборудования игнорируются; битые/неизвестные/`high` записи problem_zones
 *     отбрасываются молча (С-7), порядок CSV сохраняет приоритет.
 */

/** Опыт тренировок (profiles.train_experience, ТЗ §4.8). */
enum class TrainExperience(val dbKey: String) {
    NONE("none"),
    BEGINNER("beginner"),
    INTERMEDIATE("intermediate"),
    ADVANCED("advanced"),
    ;

    companion object {
        fun fromKey(key: String?): TrainExperience =
            entries.firstOrNull { it.dbKey == key } ?: NONE
    }
}

/** Цель тренировок (profiles.train_goal, ТЗ §4.8). */
enum class TrainGoal(val dbKey: String) {
    HEALTH("health"),
    FAT_LOSS("fat_loss"),
    MUSCLE_GAIN("muscle_gain"),
    ENDURANCE("endurance"),
    MOBILITY("mobility"),
    ;

    companion object {
        fun fromKey(key: String?): TrainGoal =
            entries.firstOrNull { it.dbKey == key } ?: HEALTH
    }
}

/** Оборудование (элементы JSON-массива profiles.equipment, ТЗ §4.8). */
enum class Equipment(val dbKey: String) {
    BODYWEIGHT("bodyweight"),
    BANDS("bands"),
    DUMBBELLS("dumbbells"),
    GYM_FULL("gym_full"),
    ;

    companion object {
        fun fromKey(key: String): Equipment? = entries.firstOrNull { it.dbKey == key }
    }
}

/** Мышечные группы (внутренняя классификация движка; зоны §5.6 мапятся на них). */
enum class MuscleGroup { CHEST, SHOULDERS, TRICEPS, BICEPS, BACK, CORE, QUADS, HAMSTRINGS, GLUTES, CALVES }

/** Приоритетная зона (фиксированный список 10 зон, §5.6.1). */
enum class BodyZone(val dbKey: String) {
    ABDOMEN("abdomen"),
    OBLIQUE("oblique"),
    CHEST("chest"),
    ARMS("arms"),
    BACK("back"),
    GLUTES("glutes"),
    THIGH_FRONT("thigh_front"),
    THIGH_BACK("thigh_back"),
    INNER_THIGH("inner_thigh"),
    CALVES("calves"),
    ;

    companion object {
        fun fromKey(key: String): BodyZone? = entries.firstOrNull { it.dbKey == key }
    }
}

/** Level приоритета зоны (severity low|medium; 'high' вырезан, C-7). */
enum class ZoneSeverity(val dbKey: String) {
    LOW("low"),
    MEDIUM("medium"),
    ;

    companion object {
        fun fromKey(key: String): ZoneSeverity? = entries.firstOrNull { it.dbKey == key }
    }
}

/** Приоритетная зона с уровнем (запись CSV problem_zones). */
data class ZonePriority(val zone: BodyZone, val severity: ZoneSeverity)

/** Входы движка — из полей profiles (ТЗ §4.8). */
data class PlanInput(
    val experience: TrainExperience,
    val goal: TrainGoal,
    val equipment: Set<Equipment>,
    val days: Int, // 1..6 (train_days_pref)
    val zones: List<ZonePriority>,
    val ageYears: Int,
) {
    companion object {
        /**
         * Разбор CSV problem_zones «zone:severity,…» (ТЗ §4.8/§5.6): пустая
         * строка/null → пусто; битые сегменты, неизвестные зоны/уровни и
         * severity 'high' отбрасываются (С-7); порядок CSV = приоритет;
         * повторная зона — первая запись (первый severity побеждает).
         */
        fun parseProblemZones(csv: String?): List<ZonePriority> {
            if (csv.isNullOrBlank()) return emptyList()
            return csv.split(',').mapNotNull { raw ->
                val parts = raw.trim().split(':')
                if (parts.size != 2) return@mapNotNull null
                val z = BodyZone.fromKey(parts[0]) ?: return@mapNotNull null
                val s = ZoneSeverity.fromKey(parts[1]) ?: return@mapNotNull null
                ZonePriority(z, s)
            }.distinctBy { it.zone }
        }

        /**
         * Разбор входов из «сырых» полей profiles. equipment — JSON-массив
         * строк ('none','bodyweight','dumbbells','bands','gym_full'); 'none'
         * и пустой список → bodyweight; неизвестные ключи игнорируются.
         * days вне 1..6 сжимается в диапазон (перестраховка, CHECK на уровне UI).
         */
        fun fromProfile(
            trainExperience: String?,
            trainGoal: String?,
            equipmentJson: String?,
            trainDaysPref: Int?,
            problemZonesCsv: String?,
            ageYears: Int,
        ): PlanInput {
            val keys = equipmentKeys(equipmentJson)
                .filter { it != "none" }
                .mapNotNull { Equipment.fromKey(it) }
                .toSet()
            val equipment = if (keys.isEmpty()) setOf(Equipment.BODYWEIGHT) else keys
            return PlanInput(
                experience = TrainExperience.fromKey(trainExperience),
                goal = TrainGoal.fromKey(trainGoal),
                equipment = equipment,
                days = (trainDaysPref ?: 3).coerceIn(1, 6),
                zones = parseProblemZones(problemZonesCsv),
                ageYears = ageYears,
            )
        }

        /**
         * Ключи equipment: валидный JSON-массив строк → его элементы; иначе
         * fallback CSV (терпимость к ручному вводу). Пустой/null → пусто.
         */
        fun equipmentKeys(equipmentJson: String?): List<String> {
            val s = equipmentJson?.trim().orEmpty()
            if (s.isEmpty()) return emptyList()
            if (s.startsWith("[")) {
                return runCatching {
                    val arr = JSONArray(s)
                    (0 until arr.length()).mapNotNull { i -> arr.optString(i, null) }
                }.getOrDefault(emptyList())
            }
            return s.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        }
    }
}

/** Упражнение в шаблоне дня. ИТОГО = baseSets + bonusSets до прогрессии. */
data class Exercise(
    val name: String,
    val muscles: Set<MuscleGroup>,
    val compound: Boolean,
    val baseSets: Int,
    /** Бонус приоритетной зоны (§5.6.3): +1–2 подхода, делодом не масштабируется. */
    val bonusSets: Int = 0,
)

/** Тренировочный день (block — 'push'|'pull'|'legs'|'full_body'). */
data class DayPlan(val block: String, val exercises: List<Exercise>)

/** Кардио-зоны по Tanaka: ЧССмакс = 208 − 0.7×возраст (ТЗ §7.3 [MED: Tanaka]). */
data class CardioZones(val hrMax: Int, val z1Low: Int, val z1High: Int, val z2Low: Int, val z2High: Int, val z3Low: Int, val z3High: Int)

/** Готовый каркас недели (неделя 1 = шаблон без прогрессии). */
data class WeekPlan(
    val split: String, // 'full_body' | 'ppl'
    val days: List<DayPlan>,
    val zones: CardioZones,
    val zonesApplied: List<ZonePriority>,
) {

    /**
     * Коэффициент объёма календарной недели цикла 1..5 (ТЗ §7.3):
     * +10 %/нед до плато на неделе 4 (1.0/1.1/1.2/1.3), неделя 5 — делод ×0.6,
     * дальше цикл повторяется. Прогрессия по календарю, не по adherence (A-MINOR).
     */
    fun progressionFactor(cycleWeek: Int): Double {
        require(cycleWeek >= 1) { "cycleWeek >= 1" }
        return when (val w = ((cycleWeek - 1) % 5) + 1) {
            in 1..4 -> 1.0 + 0.1 * (w - 1)
            else -> DELOAD_FACTOR
        }
    }

    /** Подходы упражнения на календарной неделе: base масштабируется, бонус зон — нет. */
    fun setsAtWeek(e: Exercise, cycleWeek: Int): Int =
        (e.baseSets * progressionFactor(cycleWeek)).roundToInt() + e.bonusSets

    /** Детерминированная сериализация каркаса (порядок полей заморожен — golden). */
    fun toJson(): String {
        val nl = StringBuilder()
        nl.append("{\n")
        nl.append("  \"split\": ").append(jsonStr(split)).append(",\n")
        nl.append("  \"days\": [\n")
        days.forEachIndexed { i, d ->
            nl.append("    {\"block\": ").append(jsonStr(d.block)).append(", \"exercises\": [")
            d.exercises.forEachIndexed { j, e ->
                if (j > 0) nl.append(", ")
                nl.append("{\"name\": ").append(jsonStr(e.name))
                    .append(", \"muscles\": [")
                    .append(e.muscles.joinToString(", ") { jsonStr(it.name.lowercase()) })
                    .append("], \"compound\": ").append(e.compound)
                    .append(", \"baseSets\": ").append(e.baseSets)
                    .append(", \"bonusSets\": ").append(e.bonusSets)
                    .append("}")
            }
            nl.append("]}")
            if (i < days.lastIndex) nl.append(",")
            nl.append("\n")
        }
        nl.append("  ],\n")
        nl.append("  \"cardio\": {\"hrMax\": ").append(zones.hrMax)
            .append(", \"z1\": [").append(zones.z1Low).append(", ").append(zones.z1High).append("]")
            .append(", \"z2\": [").append(zones.z2Low).append(", ").append(zones.z2High).append("]")
            .append(", \"z3\": [").append(zones.z3Low).append(", ").append(zones.z3High).append("]},\n")
        nl.append("  \"zonesApplied\": [")
            .append(zonesApplied.joinToString(", ") { jsonStr(it.zone.dbKey + ":" + it.severity.dbKey) })
            .append("]\n")
        nl.append("}")
        return nl.toString()
    }

    private fun jsonStr(s: String): String {
        val sb = StringBuilder("\"")
        for (c in s) {
            when (c) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (c < ' ') sb.append("\\u%04x".format(c.code)) else sb.append(c)
            }
        }
        return sb.append('"').toString()
    }

    companion object {
        const val DELOAD_FACTOR = 0.6
    }
}

object WorkoutAdvisor {

    /** Кардио-зоны по возрасту (Tanaka 208−0.7×age; границы floor, верх Z3 round). */
    fun cardioZones(ageYears: Int): CardioZones {
        require(ageYears in 10..100) { "ageYears in 10..100" }
        val hrMax = (208 - 0.7 * ageYears).roundToInt()
        return CardioZones(
            hrMax = hrMax,
            z1Low = floor(0.5 * hrMax).toInt(), z1High = floor(0.6 * hrMax).toInt(),
            z2Low = floor(0.6 * hrMax).toInt(), z2High = floor(0.7 * hrMax).toInt(),
            z3Low = floor(0.7 * hrMax).toInt(), z3High = (0.8 * hrMax).roundToInt(),
        )
    }

    /**
     * Каркас недели (неделя 1). Прогрессия/делод применяются через
     * [WeekPlan.progressionFactor] / [WeekPlan.setsAtWeek] по календарному
     * номеру недели цикла.
     */
    fun plan(input: PlanInput): WeekPlan {
        require(input.days in 1..6) { "days in 1..6" }
        val fullBody = input.days <= 2
        val split = if (fullBody) "full_body" else "ppl"
        val dayBlocks = if (fullBody) {
            List(input.days) { "full_body" }
        } else {
            (0 until input.days).map { PPL_CYCLE[it % 3] }
        }
        val perDay = if (fullBody) FULL_BODY_SIZE else if (input.experience == TrainExperience.NONE || input.experience == TrainExperience.BEGINNER) 4 else 5
        val baseSets = baseSets(input.experience, input.goal)

        val exercises = dayBlocks.map { buildTemplate(block = it, input.equipment, perDay, baseSets) }
            .toMutableList()
        val muscles = exercises.map { day -> day.flatMap { it.muscles }.toSet() }.toMutableList()
        val zoneSlots = exercises.map { perDay + MAX_EXTRA_SLOTS_PER_DAY }

        val applied = applyZoneBoosts(exercises, muscles, zoneSlots, input.equipment, input.zones)

        val days = dayBlocks.mapIndexed { i, block -> DayPlan(block = block, exercises = exercises[i]) }
        return WeekPlan(split, days, cardioZones(input.ageYears), applied)
    }

    // ── внутренняя механика ───────────────────────────────────────────────────

    private const val FULL_BODY_SIZE = 4
    private const val MAX_EXTRA_SLOTS_PER_DAY = 2
    private const val MAX_ZONE_SETS = 2
    private val PPL_CYCLE = listOf("push", "pull", "legs")

    private fun baseSets(exp: TrainExperience, goal: TrainGoal): Int {
        val base = if (exp == TrainExperience.INTERMEDIATE || exp == TrainExperience.ADVANCED) 3 else 2
        return if (goal == TrainGoal.ENDURANCE) max(2, base - 1) else base
    }

    /** Шаблон дня: сначала составные по приоритету оборудования, затем аксессуары. */
    private fun buildTemplate(block: String, eq: Set<Equipment>, size: Int, baseSets: Int): MutableList<Exercise> {
        val compounds = COMPOUNDS[block] ?: emptyList()
        val accessories = ACCESSORIES[block] ?: emptyList()
        val picked = ArrayList<Exercise>(size)
        val used = HashSet<String>()
        for ((cands, isCompound) in listOf(compounds to true, accessories to false)) {
            for (cand in cands) {
                if (picked.size == size) break
                if (cand.name in used) continue
                if (!eq.containsAll(cand.equipment)) continue
                picked += Exercise(cand.name, cand.muscles, isCompound, baseSets)
                used += cand.name
            }
        }
        return picked
    }

    /**
     * Перераспределение объёма по приоритетным зонам (§5.6.3): на каждую зону —
     * ровно +1 упражнение (целевой аксессуар, если доступен) и +1–2 подхода,
     * лимиты +1 упражнение/зону и +2 подхода/зону на неделю (лимит подходов
     * считается по фактическим bonusSets дня — «без нарушения восстановления»).
     * Упражнение добавляется в «самый лёгкий по числу упражнений» подходящий
     * день (до слота), бонусные подходы — в «самый лёгкий по сумме подходов»,
     * составные движения приоритетнее при равенстве. Кардио-блок от зон не
     * меняется (зоны его не касаются). Возвращает применённые зоны.
     */
    private fun applyZoneBoosts(
        exercises: MutableList<MutableList<Exercise>>,
        muscles: MutableList<Set<MuscleGroup>>,
        zoneSlots: List<Int>,
        eq: Set<Equipment>,
        zones: List<ZonePriority>,
    ): List<ZonePriority> {
        val applied = ArrayList<ZonePriority>()
        for (zp in zones) {
            var changed = false
            // 1) +1 упражнение — целевой аксессуар зоны (составные уже в шаблоне).
            val usedNames = exercises.flatMap { day -> day.map { it.name } }.toSet()
            val candidate = (TARGET_ACCESSORIES[zp.zone] ?: emptyList())
                .firstOrNull { eq.containsAll(it.equipment) && it.name !in usedNames }
            if (candidate != null) {
                val dayIdx = pickZoneDay(exercises, muscles, zp.zone, zoneSlots)
                if (dayIdx >= 0) {
                    exercises[dayIdx] = (exercises[dayIdx] +
                        Exercise(candidate.name, candidate.muscles, false,
                            exercises[dayIdx].minOf { it.baseSets })).toMutableList()
                    muscles[dayIdx] = muscles[dayIdx] + candidate.muscles
                    changed = true
                }
            }
            // 2) +1–2 подхода: суммарно на зону за неделю не более MAX_ZONE_SETS.
            var weekSets = 0
            while (weekSets < MAX_ZONE_SETS) {
                val dayIdx = pickBonusDay(exercises, muscles, zp.zone)
                if (dayIdx < 0) break
                val day = exercises[dayIdx]
                val ei = day.indices.first { i -> day[i].muscles.any { it in zp.zone.groups } }
                day[ei] = day[ei].copy(bonusSets = day[ei].bonusSets + 1)
                weekSets++
                changed = true
            }
            if (changed) applied += zp
        }
        return applied
    }

    /**
     * Выбор дня для бонусного подхода: дни, где есть упражнение целевых групп
     * зоны; порядок — минимальная суммарная нагрузка дня («без нарушения
     * восстановления»), при равенстве — день с составным движением целевой
     * группы; при равенстве — меньший индекс. -1 — подходящих дней нет.
     */
    private fun pickBonusDay(
        exercises: List<List<Exercise>>,
        muscles: List<Set<MuscleGroup>>,
        zone: BodyZone,
    ): Int {
        var best = -1
        var bestSets = 0
        var bestTie = 0
        for (i in exercises.indices) {
            if (!muscles[i].any { it in zone.groups }) continue
            val day = exercises[i]
            val count = day.sumOf { it.baseSets + it.bonusSets }
            val tie = if (day.any { e -> e.compound && e.muscles.any { m -> m in zone.groups } }) 0 else 1
            if (best < 0 || count < bestSets || (count == bestSets && tie < bestTie)) {
                best = i
                bestSets = count
                bestTie = tie
            }
        }
        return best
    }

    /**
     * Выбор дня для +1 упражнения зоны: сначала дни, где зона уже покрыта
     * (есть целевая группа), внутри — минимальное число упражнений; если
     * покрытых свободных нет — любой день со свободным слотом по минимальному
     * числу упражнений; при равенстве — меньший индекс дня. -1 — свободных
     * слотов нет ни в одном дне.
     */
    private fun pickZoneDay(
        exercises: List<List<Exercise>>,
        muscles: List<Set<MuscleGroup>>,
        zone: BodyZone,
        zoneSlots: List<Int>,
    ): Int {
        var best = -1
        var bestTie = 0
        var bestCount = 0
        for (i in exercises.indices) {
            val day = exercises[i]
            if (day.size >= zoneSlots[i]) continue
            val tie = if (zone.groups.any { it in muscles[i] }) 0 else 1
            val count = day.size
            if (best < 0 || tie < bestTie || (tie == bestTie && count < bestCount)) {
                best = i
                bestTie = tie
                bestCount = count
            }
        }
        return best
    }

    // ── библиотека упражнений (замороженные константы движка) ────────────────

    internal data class Candidate(val name: String, val muscles: Set<MuscleGroup>, val equipment: Set<Equipment>)

    internal val COMPOUNDS: Map<String, List<Candidate>> = mapOf(
        "push" to listOf(
            Candidate("Жим штанги лёжа", setOf(MuscleGroup.CHEST, MuscleGroup.TRICEPS, MuscleGroup.SHOULDERS), setOf(Equipment.GYM_FULL)),
            Candidate("Жим гантелей сидя", setOf(MuscleGroup.SHOULDERS, MuscleGroup.TRICEPS), setOf(Equipment.DUMBBELLS)),
            Candidate("Отжимания", setOf(MuscleGroup.CHEST, MuscleGroup.TRICEPS), setOf(Equipment.BODYWEIGHT)),
            Candidate("Отжимания от петель", setOf(MuscleGroup.CHEST, MuscleGroup.TRICEPS), setOf(Equipment.BANDS)),
        ),
        "pull" to listOf(
            Candidate("Становая тяга", setOf(MuscleGroup.BACK, MuscleGroup.HAMSTRINGS), setOf(Equipment.GYM_FULL)),
            Candidate("Тяга гантели в наклоне", setOf(MuscleGroup.BACK), setOf(Equipment.DUMBBELLS)),
            Candidate("Тяга нижнего блока", setOf(MuscleGroup.BACK, MuscleGroup.BICEPS), setOf(Equipment.BANDS)),
            Candidate("Подтягивания", setOf(MuscleGroup.BACK, MuscleGroup.BICEPS), setOf(Equipment.BODYWEIGHT)),
        ),
        "legs" to listOf(
            Candidate("Приседания со штангой", setOf(MuscleGroup.QUADS, MuscleGroup.GLUTES), setOf(Equipment.GYM_FULL)),
            Candidate("Выпады с гантелями", setOf(MuscleGroup.QUADS, MuscleGroup.GLUTES), setOf(Equipment.DUMBBELLS)),
            Candidate("Румынская тяга с гантелями", setOf(MuscleGroup.HAMSTRINGS, MuscleGroup.GLUTES), setOf(Equipment.DUMBBELLS)),
            Candidate("Ягодичный мост", setOf(MuscleGroup.GLUTES), setOf(Equipment.BODYWEIGHT)),
            Candidate("Приседания", setOf(MuscleGroup.QUADS, MuscleGroup.GLUTES), setOf(Equipment.BODYWEIGHT)),
        ),
        "full_body" to listOf(
            Candidate("Приседания", setOf(MuscleGroup.QUADS, MuscleGroup.GLUTES), setOf(Equipment.BODYWEIGHT)),
            Candidate("Отжимания", setOf(MuscleGroup.CHEST, MuscleGroup.TRICEPS), setOf(Equipment.BODYWEIGHT)),
            Candidate("Подтягивания", setOf(MuscleGroup.BACK, MuscleGroup.BICEPS), setOf(Equipment.BODYWEIGHT)),
            Candidate("Приседания с гантелями", setOf(MuscleGroup.QUADS, MuscleGroup.GLUTES), setOf(Equipment.DUMBBELLS)),
            Candidate("Жим гантелей сидя", setOf(MuscleGroup.SHOULDERS, MuscleGroup.TRICEPS), setOf(Equipment.DUMBBELLS)),
            Candidate("Тяга гантели в наклоне", setOf(MuscleGroup.BACK), setOf(Equipment.DUMBBELLS)),
            Candidate("Приседания с петлями", setOf(MuscleGroup.QUADS, MuscleGroup.GLUTES), setOf(Equipment.BANDS)),
            Candidate("Тяга петлей в наклоне", setOf(MuscleGroup.BACK), setOf(Equipment.BANDS)),
            Candidate("Приседания со штангой", setOf(MuscleGroup.QUADS, MuscleGroup.GLUTES), setOf(Equipment.GYM_FULL)),
            Candidate("Жим штанги лёжа", setOf(MuscleGroup.CHEST, MuscleGroup.TRICEPS, MuscleGroup.SHOULDERS), setOf(Equipment.GYM_FULL)),
            Candidate("Становая тяга", setOf(MuscleGroup.BACK, MuscleGroup.HAMSTRINGS), setOf(Equipment.GYM_FULL)),
        ),
    )

    internal val ACCESSORIES: Map<String, List<Candidate>> = mapOf(
        "push" to listOf(
            Candidate("Разведение гантелей лёжа", setOf(MuscleGroup.CHEST), setOf(Equipment.DUMBBELLS)),
            Candidate("Жим гантелей узким хватом", setOf(MuscleGroup.TRICEPS), setOf(Equipment.DUMBBELLS)),
            Candidate("Отжимания узким хватом", setOf(MuscleGroup.TRICEPS), setOf(Equipment.BODYWEIGHT)),
            Candidate("Планка", setOf(MuscleGroup.CORE), setOf(Equipment.BODYWEIGHT)),
            Candidate("Разведение петель стоя", setOf(MuscleGroup.SHOULDERS), setOf(Equipment.BANDS)),
            Candidate("Разгибание рук на блоке", setOf(MuscleGroup.TRICEPS), setOf(Equipment.GYM_FULL)),
        ),
        "pull" to listOf(
            Candidate("Сгибание рук с гантелями", setOf(MuscleGroup.BICEPS), setOf(Equipment.DUMBBELLS)),
            Candidate("Тяга верхнего блока", setOf(MuscleGroup.BACK), setOf(Equipment.GYM_FULL)),
            Candidate("Подъём на бицепс", setOf(MuscleGroup.BICEPS), setOf(Equipment.BODYWEIGHT)),
            Candidate("Сгибание рук с петлями", setOf(MuscleGroup.BICEPS), setOf(Equipment.BANDS)),
            Candidate("Планка", setOf(MuscleGroup.CORE), setOf(Equipment.BODYWEIGHT)),
        ),
        "legs" to listOf(
            Candidate("Разгибание ног на тренажёре", setOf(MuscleGroup.QUADS), setOf(Equipment.GYM_FULL)),
            Candidate("Сгибание ног на тренажёре", setOf(MuscleGroup.HAMSTRINGS), setOf(Equipment.GYM_FULL)),
            Candidate("Подъёмы на носки", setOf(MuscleGroup.CALVES), setOf(Equipment.BODYWEIGHT)),
            Candidate("Приседания-плие", setOf(MuscleGroup.QUADS), setOf(Equipment.BODYWEIGHT)),
            Candidate("Махи ногой в сторону", setOf(MuscleGroup.GLUTES), setOf(Equipment.BODYWEIGHT)),
            Candidate("Разведение ноги в кроссовере", setOf(MuscleGroup.GLUTES), setOf(Equipment.GYM_FULL)),
            Candidate("Отведение ноги с петлёй", setOf(MuscleGroup.GLUTES), setOf(Equipment.BANDS)),
        ),
        "full_body" to listOf(
            Candidate("Планка", setOf(MuscleGroup.CORE), setOf(Equipment.BODYWEIGHT)),
            Candidate("Подъёмы на носки", setOf(MuscleGroup.CALVES), setOf(Equipment.BODYWEIGHT)),
            Candidate("Ягодичный мост", setOf(MuscleGroup.GLUTES), setOf(Equipment.BODYWEIGHT)),
            Candidate("Боковая планка", setOf(MuscleGroup.CORE), setOf(Equipment.BODYWEIGHT)),
            Candidate("Разведение гантелей лёжа", setOf(MuscleGroup.CHEST), setOf(Equipment.DUMBBELLS)),
            Candidate("Сгибание рук с гантелями", setOf(MuscleGroup.BICEPS), setOf(Equipment.DUMBBELLS)),
            Candidate("Разгибание рук на блоке", setOf(MuscleGroup.TRICEPS), setOf(Equipment.GYM_FULL)),
            Candidate("Разведение петли стоя", setOf(MuscleGroup.SHOULDERS), setOf(Equipment.BANDS)),
        ),
    )

    /** Целевые аксессуары зон (§5.6.3 «целевые аксессуары»); элементы — по приоритету. */
    internal val TARGET_ACCESSORIES: Map<BodyZone, List<Candidate>> = mapOf(
        BodyZone.ABDOMEN to listOf(
            Candidate("Скручивания на пресс", setOf(MuscleGroup.CORE), setOf(Equipment.BODYWEIGHT)),
            Candidate("Подъём ног в висе", setOf(MuscleGroup.CORE), setOf(Equipment.BODYWEIGHT)),
        ),
        BodyZone.OBLIQUE to listOf(
            Candidate("Боковая планка", setOf(MuscleGroup.CORE), setOf(Equipment.BODYWEIGHT)),
            Candidate("Дровосек на петлях", setOf(MuscleGroup.CORE), setOf(Equipment.BANDS)),
        ),
        BodyZone.CHEST to listOf(
            Candidate("Разведение гантелей лёжа", setOf(MuscleGroup.CHEST), setOf(Equipment.DUMBBELLS)),
            Candidate("Отжимания", setOf(MuscleGroup.CHEST, MuscleGroup.TRICEPS), setOf(Equipment.BODYWEIGHT)),
        ),
        BodyZone.ARMS to listOf(
            Candidate("Сгибание рук с гантелями", setOf(MuscleGroup.BICEPS), setOf(Equipment.DUMBBELLS)),
            Candidate("Жим гантелей узким хватом", setOf(MuscleGroup.TRICEPS), setOf(Equipment.DUMBBELLS)),
            Candidate("Подъём на бицепс", setOf(MuscleGroup.BICEPS), setOf(Equipment.BODYWEIGHT)),
            Candidate("Отжимания узким хватом", setOf(MuscleGroup.TRICEPS), setOf(Equipment.BODYWEIGHT)),
        ),
        BodyZone.BACK to listOf(
            Candidate("Тяга верхнего блока", setOf(MuscleGroup.BACK), setOf(Equipment.GYM_FULL)),
            Candidate("Тяга гантели в наклоне", setOf(MuscleGroup.BACK), setOf(Equipment.DUMBBELLS)),
            Candidate("Подтягивания", setOf(MuscleGroup.BACK, MuscleGroup.BICEPS), setOf(Equipment.BODYWEIGHT)),
        ),
        BodyZone.GLUTES to listOf(
            Candidate("Ягодичный мост", setOf(MuscleGroup.GLUTES), setOf(Equipment.BODYWEIGHT)),
            Candidate("Махи ногой в сторону", setOf(MuscleGroup.GLUTES), setOf(Equipment.BODYWEIGHT)),
        ),
        BodyZone.THIGH_FRONT to listOf(
            Candidate("Выпады", setOf(MuscleGroup.QUADS), setOf(Equipment.BODYWEIGHT)),
            Candidate("Разгибание ног на тренажёре", setOf(MuscleGroup.QUADS), setOf(Equipment.GYM_FULL)),
        ),
        BodyZone.THIGH_BACK to listOf(
            Candidate("Румынская тяга с гантелями", setOf(MuscleGroup.HAMSTRINGS), setOf(Equipment.DUMBBELLS)),
            Candidate("Сгибание ног на тренажёре", setOf(MuscleGroup.HAMSTRINGS), setOf(Equipment.GYM_FULL)),
            Candidate("Ягодичный мост", setOf(MuscleGroup.GLUTES), setOf(Equipment.BODYWEIGHT)),
        ),
        BodyZone.INNER_THIGH to listOf(
            Candidate("Приседания-плие", setOf(MuscleGroup.QUADS), setOf(Equipment.BODYWEIGHT)),
            Candidate("Сведение ног в кроссовере", setOf(MuscleGroup.QUADS), setOf(Equipment.GYM_FULL)),
        ),
        BodyZone.CALVES to listOf(
            Candidate("Подъёмы на носки", setOf(MuscleGroup.CALVES), setOf(Equipment.BODYWEIGHT)),
        ),
    )

    /** Зона → мышечные группы (§5.6.1). arms = бицепс+трицепс (конвенция движка). */
    internal val BodyZone.groups: Set<MuscleGroup> get() = when (this) {
        BodyZone.ABDOMEN -> setOf(MuscleGroup.CORE)
        BodyZone.OBLIQUE -> setOf(MuscleGroup.CORE)
        BodyZone.CHEST -> setOf(MuscleGroup.CHEST)
        BodyZone.ARMS -> setOf(MuscleGroup.BICEPS, MuscleGroup.TRICEPS)
        BodyZone.BACK -> setOf(MuscleGroup.BACK)
        BodyZone.GLUTES -> setOf(MuscleGroup.GLUTES)
        BodyZone.THIGH_FRONT -> setOf(MuscleGroup.QUADS)
        BodyZone.THIGH_BACK -> setOf(MuscleGroup.HAMSTRINGS)
        BodyZone.INNER_THIGH -> setOf(MuscleGroup.QUADS)
        BodyZone.CALVES -> setOf(MuscleGroup.CALVES)
    }
}
