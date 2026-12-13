package ru.myfit.nutrition

import ru.myfit.model.FoodEntry
import ru.myfit.model.MealType

/** Итог дня: ккал/Б/Ж/У (агрегат SQL, не денормализованный счётчик — ТЗ §4.5). */
data class DayTotals(
    val kcal: Double,
    val proteinG: Double,
    val fatG: Double,
    val carbG: Double,
) {
    companion object {
        val Zero = DayTotals(0.0, 0.0, 0.0, 0.0)
    }
}

/**
 * CRUD дневника (food_entries) + агрегаты дня (ТЗ §3.3/§4.5).
 * Удаление — только soft delete (deleted_at), история не переписывается.
 * Работает через [SqlGateway]: на устройстве — MyFitDb, в host-тестах — sqlite-jdbc.
 */
class DiaryRepository(private val gateway: SqlGateway) {

    fun add(entry: FoodEntry): Long {
        require(entry.grams > 0) { "grams должен быть > 0" }
        gateway.exec(
            """
            INSERT INTO food_entries(day, meal_type, product_ref, product_name, grams,
                kcal, protein_g, fat_g, carb_g, per_100g_snapshot, created_at, deleted_at)
            VALUES (?,?,?,?,?,?,?,?,?,?,?,?)
            """.trimIndent(),
            listOf(
                entry.day, entry.mealType.dbKey, entry.productRef, entry.productName,
                entry.grams, entry.kcal, entry.proteinG, entry.fatG, entry.carbG,
                entry.per100gSnapshot, entry.createdAt, entry.deletedAt,
            ),
        )
        return gateway.lastInsertRowId()
    }

    fun update(entry: FoodEntry) {
        require(entry.id != null) { "update требует id" }
        gateway.exec(
            """
            UPDATE food_entries SET day=?, meal_type=?, product_ref=?, product_name=?,
                grams=?, kcal=?, protein_g=?, fat_g=?, carb_g=?, per_100g_snapshot=?
            WHERE id=?
            """.trimIndent(),
            listOf(
                entry.day, entry.mealType.dbKey, entry.productRef, entry.productName,
                entry.grams, entry.kcal, entry.proteinG, entry.fatG, entry.carbG,
                entry.per100gSnapshot, entry.id,
            ),
        )
    }

    /** Soft delete: помечает deleted_at; повторный вызов идемпотентен. */
    fun softDelete(id: Long, nowMs: Long = System.currentTimeMillis()) {
        gateway.exec(
            "UPDATE food_entries SET deleted_at=? WHERE id=? AND deleted_at IS NULL",
            listOf(nowMs, id),
        )
    }

    fun entriesForDay(day: String): List<FoodEntry> =
        gateway.query(
            """
            SELECT id, day, meal_type, product_ref, product_name, grams, kcal,
                   protein_g, fat_g, carb_g, per_100g_snapshot, created_at, deleted_at
            FROM food_entries WHERE day=? AND deleted_at IS NULL
            ORDER BY created_at
            """.trimIndent(),
            listOf(day),
        ).map { row ->
            FoodEntry(
                id = (row[0] as Number).toLong(),
                day = row[1] as String,
                mealType = MealType.fromKey(row[2] as String) ?: MealType.SNACK,
                productRef = row[3] as String,
                productName = row[4] as String,
                grams = (row[5] as Number).toDouble(),
                kcal = (row[6] as Number).toDouble(),
                proteinG = (row[7] as Number).toDouble(),
                fatG = (row[8] as Number).toDouble(),
                carbG = (row[9] as Number).toDouble(),
                per100gSnapshot = (row[10] as Number).toDouble(),
                createdAt = (row[11] as Number).toLong(),
                deletedAt = (row[12] as Number?)?.toLong(),
            )
        }

    /** Итоги дня SUM(...) WHERE deleted_at IS NULL (ТЗ §4.5: мягко удалённые не считаются). */
    fun dayTotals(day: String): DayTotals {
        val row = gateway.query(
            """
            SELECT COALESCE(SUM(kcal),0), COALESCE(SUM(protein_g),0),
                   COALESCE(SUM(fat_g),0), COALESCE(SUM(carb_g),0)
            FROM food_entries WHERE day=? AND deleted_at IS NULL
            """.trimIndent(),
            listOf(day),
        ).first()
        return DayTotals(
            kcal = (row[0] as Number).toDouble(),
            proteinG = (row[1] as Number).toDouble(),
            fatG = (row[2] as Number).toDouble(),
            carbG = (row[3] as Number).toDouble(),
        )
    }

    /** Итоги по приёмам пищи за день (для секций экрана дневника). */
    fun mealTotals(day: String): Map<MealType, DayTotals> =
        gateway.query(
            """
            SELECT meal_type, COALESCE(SUM(kcal),0), COALESCE(SUM(protein_g),0),
                   COALESCE(SUM(fat_g),0), COALESCE(SUM(carb_g),0)
            FROM food_entries WHERE day=? AND deleted_at IS NULL
            GROUP BY meal_type
            """.trimIndent(),
            listOf(day),
        ).associate { row ->
            (MealType.fromKey(row[0] as String) ?: MealType.SNACK) to DayTotals(
                kcal = (row[1] as Number).toDouble(),
                proteinG = (row[2] as Number).toDouble(),
                fatG = (row[3] as Number).toDouble(),
                carbG = (row[4] as Number).toDouble(),
            )
        }

    /**
     * Ккал по типам приёмов пищи за день (сетка 2x2 шапки-дашборда, 13.12):
     * SUM(kcal) GROUP BY meal_type, канон soft-delete (deleted_at IS NULL).
     * Пустой тип в карте ОТСУТСТВУЕТ (не 0.0) — экран рисует «—» честно.
     */
    fun mealTotalsByType(day: String): Map<MealType, Double> =
        gateway.query(
            """
            SELECT meal_type, SUM(kcal)
            FROM food_entries WHERE day=? AND deleted_at IS NULL
            GROUP BY meal_type
            """.trimIndent(),
            listOf(day),
        ).mapNotNull { row ->
            (MealType.fromKey(row[0] as String) ?: return@mapNotNull null) to
                (row[1] as Number).toDouble()
        }.toMap()
}
