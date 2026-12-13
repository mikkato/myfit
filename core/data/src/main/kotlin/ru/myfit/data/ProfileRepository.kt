package ru.myfit.data

import org.json.JSONArray
import org.json.JSONException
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

/**
 * Узкая абстракция исполнения SQL (паттерн `:core:nutrition.SqlGateway`,
 * продублирована сюда сознательно, как в :core:health: data не зависит от
 * nutrition, а общие файлы трогать нельзя). Production-адаптер —
 * AndroidSqlGateway поверх MyFitDb (есть в :core:nutrition/:core:health),
 * host-тесты — sqlite-jdbc.
 */
interface SqlGateway {
    fun exec(sql: String, args: List<Any?> = emptyList())

    /** Строки результата как списки колонок в порядке SELECT. */
    fun query(sql: String, args: List<Any?> = emptyList()): List<List<Any?>>
}

/**
 * Профиль-синглтон (profiles, id = 1) и нормы на день (norms_daily), ТЗ §4.8.
 * Колонок bf_source/goal_weight_kg/… в копии схемы V01 уже нет — профиль
 * пишется/читается по ВСЕМ колонкам таблицы `profiles` (включая bf_source,
 * goal_weight_kg, тренировочный блок), сверка колонок — ProfileRepositoryTest
 * на реальном MyFitSchemaV01.
 *
 * Тренировочные поля схемы (train_experience/train_goal/equipment/
 * train_days_pref/health_notes/problem_zones) в Profile-модель не мапятся
 * (модель M1 их не содержит) — репозиторий сохраняет их AS IS при save
 * (COALESCE по существующему значку), чтобы не затирать чужую территорию.
 */
class ProfileRepository(private val gateway: SqlGateway) {

    /** Профиль-синглтон; null — профиль не заполнен (UI-DOC §3.2 empty state). */
    fun load(): Profile? {
        val rows = gateway.query(
            """
            SELECT sex, birth_date, height_cm, body_fat_pct, bf_source, activity,
                   formula, goal, kcal_delta_pct, stride_cm, target_kcal_override,
                   activity_type, typical_meals, meal_freq, snack_habit, water_cups,
                   sleep_hours, alcohol, smoking, diet_style, food_dislikes,
                   cooking_style, updated_at, name
            FROM profiles WHERE id = 1
            """.trimIndent(),
        )
        val r = rows.firstOrNull() ?: return null
        // r: 0 sex,1 birth,2 height,3 bf,4 bf_source,5 activity,6 formula,
        //    7 goal,8 delta,9 stride,10 override,11 activity_type,12 typical_meals,
        //    13 meal_freq,14 snack_habit,15 water_cups,16 sleep_hours,17 alcohol,
        //    18 smoking,19 diet_style,20 food_dislikes,21 cooking_style,22 updated_at,
        //    23 name
        return Profile(
            name = (r[23] as String?)?.ifBlank { null },
            sex = Sex.fromKey(r[0] as String) ?: Sex.MALE,
            birthDate = r[1] as String,
            heightCm = (r[2] as Number).toDouble(),
            activity = ActivityLevel.fromKey(r[5] as String) ?: ActivityLevel.LIGHT,
            bodyFatPct = (r[3] as Number?)?.toDouble(),
            bfSource = (r[4] as String?)?.let { BfSource.fromKey(it) } ?: BfSource.MANUAL,
            formula = (r[6] as String?)?.let { Formula.fromKey(it) } ?: Formula.AUTO,
            goal = (r[7] as String?)?.let { Goal.fromKey(it) } ?: Goal.MAINTAIN,
            kcalDeltaPct = (r[8] as Number?)?.toInt() ?: 0,
            strideCm = (r[9] as Number?)?.toDouble(),
            targetKcalOverride = (r[10] as Number?)?.toInt(),
            activityType = (r[11] as String?)?.let { ActivityType.fromKey(it) },
            typicalMeals = (r[12] as String?)?.let { parseMealsJson(it) },
            mealFreq = (r[13] as Number?)?.toInt(),
            snackHabit = (r[14] as String?)?.let { SnackHabit.fromKey(it) },
            waterCups = (r[15] as Number?)?.toInt(),
            sleepHours = (r[16] as Number?)?.toInt(),
            alcohol = (r[17] as String?)?.let { Alcohol.fromKey(it) },
            smoking = (r[18] as String?)?.let { Smoking.fromKey(it) },
            dietStyle = (r[19] as String?)?.let { DietStyle.fromKey(it) },
            foodDislikes = (r[20] as String?)?.ifBlank { null },
            cookingStyle = (r[21] as String?)?.let { CookingStyle.fromKey(it) },
            updatedAt = (r[22] as Number).toLong(),
        )
    }

    /**
     * Upsert профиля-синглтона (id=1). Тренировочные/целевые колонки вне
     * Profile-модели (goal_weight_kg, neck/waist/hip, train_*, health_notes,
     * problem_zones) в запросе не участвуют: ON CONFLICT DO UPDATE трогает
     * только известные модели колонки, остальные SQLite сохраняет как есть.
     * Колонки анкеты (v1.2) модель знает — пишутся как есть (null → NULL).
     */
    fun save(profile: Profile) {
        gateway.exec(
            """
            INSERT INTO profiles (
                id, sex, birth_date, height_cm, body_fat_pct, bf_source,
                activity, formula, goal, kcal_delta_pct, stride_cm,
                target_kcal_override,
                activity_type, typical_meals, meal_freq, snack_habit, water_cups,
                sleep_hours, alcohol, smoking, diet_style, food_dislikes,
                cooking_style, updated_at, name
            ) VALUES (1, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(id) DO UPDATE SET
                sex = excluded.sex,
                birth_date = excluded.birth_date,
                height_cm = excluded.height_cm,
                body_fat_pct = excluded.body_fat_pct,
                bf_source = excluded.bf_source,
                activity = excluded.activity,
                formula = excluded.formula,
                goal = excluded.goal,
                kcal_delta_pct = excluded.kcal_delta_pct,
                stride_cm = excluded.stride_cm,
                target_kcal_override = excluded.target_kcal_override,
                activity_type = excluded.activity_type,
                typical_meals = excluded.typical_meals,
                meal_freq = excluded.meal_freq,
                snack_habit = excluded.snack_habit,
                water_cups = excluded.water_cups,
                sleep_hours = excluded.sleep_hours,
                alcohol = excluded.alcohol,
                smoking = excluded.smoking,
                diet_style = excluded.diet_style,
                food_dislikes = excluded.food_dislikes,
                cooking_style = excluded.cooking_style,
                updated_at = excluded.updated_at,
                name = excluded.name
            """.trimIndent(),
            listOf(
                profile.sex.dbKey,
                profile.birthDate,
                profile.heightCm,
                profile.bodyFatPct,
                profile.bfSource.dbKey,
                profile.activity.dbKey,
                profile.formula.dbKey,
                profile.goal.dbKey,
                profile.kcalDeltaPct,
                profile.strideCm,
                profile.targetKcalOverride,
                profile.activityType?.dbKey,
                profile.typicalMeals?.let { mealsToJson(it) },
                profile.mealFreq,
                profile.snackHabit?.dbKey,
                profile.waterCups,
                profile.sleepHours,
                profile.alcohol?.dbKey,
                profile.smoking?.dbKey,
                profile.dietStyle?.dbKey,
                profile.foodDislikes,
                profile.cookingStyle?.dbKey,
                profile.updatedAt,
                profile.name,
            ),
        )
    }

    /**
     * Точечная запись целевого веса (profiles.goal_weight_kg, колонка есть в
     * V01; Поправки v1.3 §B-4): save() чужие колонки не трогает, поэтому цель
     * веса — отдельный UPDATE (контракт ProfileRepositoryTest
     * «save keeps out_of_model columns untouched» остаётся в силе).
     * null — цель снимается. false — профиль-синглтон ещё не создан
     * (UPDATE по id=1 не задевал ни одной строки; создавать row «на цели»
     * нельзя — NOT NULL-колонки профиля).
     */
    fun updateGoalWeight(weightKg: Double?): Boolean {
        if (!profileExists()) return false
        gateway.exec("UPDATE profiles SET goal_weight_kg = ? WHERE id = 1", listOf(weightKg))
        return true
    }

    /** Целевой вес из profiles (только чтение; дублирует WeightRepository.goalWeightKg). */
    fun loadGoalWeightKg(): Double? =
        (gateway.query("SELECT goal_weight_kg FROM profiles WHERE id = 1")
            .firstOrNull()?.firstOrNull() as? Number)?.toDouble()

    private fun profileExists(): Boolean =
        gateway.query("SELECT 1 FROM profiles WHERE id = 1").isNotEmpty()

    /**
     * Норма на день (norms_daily, ТЗ §4.8). Пересчёт при правках профиля —
     * только с сегодня, прошедшие дни не переписываются (ТЗ §3.3 v1.1 A-MINOR),
     * но вызывающий решает, за какой день писать upsert.
     */
    fun loadNorms(day: String): Norms? {
        val r = gateway.query(
            "SELECT bmr, kfa, target_kcal, protein_g, fat_g, carb_g " +
                "FROM norms_daily WHERE day = ?",
            listOf(day),
        ).firstOrNull() ?: return null
        return Norms(
            bmr = (r[0] as Number).toDouble(),
            kfa = (r[1] as Number).toDouble(),
            targetKcal = (r[2] as Number).toDouble(),
            proteinG = (r[3] as Number?)?.toDouble() ?: 0.0,
            fatG = (r[4] as Number?)?.toDouble() ?: 0.0,
            carbG = (r[5] as Number?)?.toDouble() ?: 0.0,
        )
    }

    /** Upsert нормы на день (PK day). needsFloorWarning — производный флаг
     *  модели, в norms_daily не хранится (схема §4.8 его не имеет). */
    fun upsertNorms(day: String, norms: Norms) {
        gateway.exec(
            """
            INSERT INTO norms_daily (day, bmr, kfa, target_kcal, protein_g, fat_g, carb_g)
            VALUES (?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(day) DO UPDATE SET
                bmr = excluded.bmr,
                kfa = excluded.kfa,
                target_kcal = excluded.target_kcal,
                protein_g = excluded.protein_g,
                fat_g = excluded.fat_g,
                carb_g = excluded.carb_g
            """.trimIndent(),
            listOf(
                day, norms.bmr, norms.kfa, norms.targetKcal,
                norms.proteinG, norms.fatG, norms.carbG,
            ),
        )
    }

    /** Все нормы (day → Norms) — для ленты/недели (v1.1); порядок не гарантирован. */
    fun allNorms(): Map<String, Norms> =
        gateway.query("SELECT day, bmr, kfa, target_kcal, protein_g, fat_g, carb_g FROM norms_daily")
            .associate { r ->
                r[0] as String to Norms(
                    bmr = (r[1] as Number).toDouble(),
                    kfa = (r[2] as Number).toDouble(),
                    targetKcal = (r[3] as Number).toDouble(),
                    proteinG = (r[4] as Number?)?.toDouble() ?: 0.0,
                    fatG = (r[5] as Number?)?.toDouble() ?: 0.0,
                    carbG = (r[6] as Number?)?.toDouble() ?: 0.0,
                )
            }

    companion object {
        /** Список типичных блюд → JSON-массив (profiles.typical_meals, §4.8 v1.2). */
        fun mealsToJson(meals: List<String>): String {
            val arr = JSONArray()
            meals.forEach { arr.put(it) }
            return arr.toString()
        }

        /** JSON-массив → список блюд; битый JSON/не массив → null (анкета не блокит профиль). */
        fun parseMealsJson(json: String): List<String>? = runCatching {
            val arr = JSONArray(json)
            buildList {
                for (i in 0 until arr.length()) {
                    arr.optString(i).trim().let { if (it.isNotEmpty()) add(it) }
                }
            }
        }.getOrElse {
            if (it is JSONException) null else throw it
        }
    }
}
